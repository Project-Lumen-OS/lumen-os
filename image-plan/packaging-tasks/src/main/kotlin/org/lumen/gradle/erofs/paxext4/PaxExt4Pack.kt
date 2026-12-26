// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import org.gradle.api.Action
import org.gradle.api.DefaultTask
import org.gradle.api.Task
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskState
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.UntrackedTask
import org.gradle.workers.WorkerExecutor
import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.PRIVATE_DIR
import org.lumen.gradle.erofs.Scratch
import org.lumen.gradle.erofs.ToolFailure
import org.lumen.gradle.erofs.checkedRoot
import org.lumen.gradle.erofs.hash
import org.lumen.gradle.erofs.inStage
import org.lumen.gradle.erofs.packwire.PackWireTasks
import org.lumen.gradle.erofs.paxhandover.PaxHandoverInputs
import org.lumen.gradle.erofs.paxhandover.bindPaxHandover
import org.lumen.gradle.erofs.paxprofile.LOCAL
import org.lumen.gradle.erofs.paxprofile.UNSIGNED
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptContract
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptVerify
import org.lumen.gradle.erofs.stageLock
import org.lumen.gradle.suite.handOver
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import javax.inject.Inject

/** The image that a task published in this build, with the digest that it reports for it. [budget] is the most bytes that were allowed, [reserve] the free ones that were ordered. */
class PaxExt4Published internal constructor(
    val image: File, val sha256: String, val size: Long, val budget: Long, val archiveSha256: String, val nodes: Int, val files: Int, val capabilities: Int, val reserve: Long, val freeBlocks: Long, /** Programs that are not the pinned ones. */ val others: List<String> = emptyList(),
)

/**
 * Packs the verified PAX archive of one model into an ext4 image, for a kernel that reads no EROFS. See Ext4Writer for the way. Two
 * runs have to write the same bytes, e2fsck has to find nothing, and a separate reader in its own JVM has to find every node of the
 * archive and nothing else. The image and its report then appear by one atomic move.
 *
 * The result is a file system alone, local and unsigned. The Android build put a hash tree and a signed footer behind it.
 */
@UntrackedTask(because = "Pack and compare in every build. Gradle must not create, restore or reuse the image")
abstract class PaxExt4Pack : DefaultTask() {
    /** The only way to the archive: without a confirmed receipt there is none. [bindPaxExt4] sets it. */
    @get:Nested abstract val handover: PaxHandoverInputs
    /** Start value of the directory hashes. The UUID comes from the declaration of the model. */
    @get:Input abstract val hashSeed: Property<String>
    /** Free bytes that the image keeps, see Ext4Order. */
    @get:Input abstract val reserve: Property<Long>
    /** The most bytes of the image. Without it the budget of every model that has none of its own. */
    @get:Optional @get:Input abstract val budget: Property<Long>
    /** Whether other versions of the programs than the pinned ones will do, as for a checking build. The answer names them. */
    @get:Input abstract val anyVersion: Property<Boolean>
    /** Classes with Ext4Seen and what it needs. It shares no code with this module. */
    @get:Classpath abstract val reader: ConfigurableFileCollection
    /** Holds nothing but the image and its report. */
    @get:Internal abstract val destination: DirectoryProperty
    /** Replaced only by the checks of this package, for faults that the pinned programs do not have. */
    @get:Internal internal var programs = Ext4Programs()

    private var result: PaxExt4Published? = null

    /** For the next task of the same build. The files of an earlier build are never returned. */
    fun published(): PaxExt4Published {
        check(ended(state)) { "$path did not pack an image in this build" }
        return packed()
    }

    /** For the last action of this task itself, which has no state yet. Every run forgets the result of the one before. */
    internal fun packed() = checkNotNull(result) { "$path has no result" }

    /** Of the public type, see PaxErofsPack.ended. */
    private fun ended(state: TaskState) = state.executed && state.failure == null && !state.skipped

    /** The old image and report go first, so that no failure can leave them behind as an answer about the current archive. */
    internal fun forget() {
        result = null
        val target = destination.get().asFile.toPath()
        if (Files.notExists(target, NOFOLLOW_LINKS)) return
        if (!Files.isSymbolicLink(target)) {
            check(Files.isDirectory(target, NOFOLLOW_LINKS)) { "Not a result of $path: ${target.fileName}" }
            for (name in listOf(PUBLISHED_REPORT, PUBLISHED_IMAGE)) Files.deleteIfExists(target.resolve(name))
            val foreign = Files.newDirectoryStream(target).use { it.map { path -> "${path.fileName}" }.sorted() }
            check(foreign.isEmpty()) { "Not a result of $path: ${target.fileName}/$foreign" }
        }
        Files.delete(target)
    }

    /** Where the runs of the programs lie until the image is ready, on the file system of [destination]. Without it that is the temporary directory of this task. */
    @get:Internal abstract val workshop: DirectoryProperty
    /** Whether other images are made at the same time. Then the work goes into a worker, see handOver. */
    @get:Internal abstract val among: Property<Boolean>
    @get:Inject protected abstract val workers: WorkerExecutor

    @TaskAction
    fun pack() = if (among.getOrElse(false)) workers.handOver(::packHere) else packHere()

    private fun packHere() {
        forget()
        require(handover.profile.get() == ErofsProfile.PAX_EXT4_V1) { "$path does not implement ${handover.profile.get()}" }
        val stages = (workshop.orNull?.asFile?.also { it.mkdirs() } ?: temporaryDir).toPath().toRealPath().resolve("stages")
        if (Files.notExists(stages, NOFOLLOW_LINKS)) Files.createDirectory(stages, PRIVATE_DIR)
        val root = checkedRoot(stages)
        try {
            inStage(root) { scratch ->
                try {
                    packIn(scratch)
                } catch (failure: ToolFailure) {
                    // The transcript goes with the stage.
                    logger.error("$path: ${failure.message}\n" + failure.said().trimEnd().lines().takeLast(20).joinToString("\n") { it.take(400) })
                    throw failure
                }
            }
        } catch (busy: FileAlreadyExistsException) {
            if (busy.file != "${stageLock(root)}") throw busy
            throw IllegalStateException("The stage is occupied by another run, or one was killed. Delete $root only if none is running", busy)
        }
    }

    private fun packIn(scratch: Scratch) {
        val identity = handover.identity.get()
        require(identity.target.versionId == LOCAL && identity.target.revisionId == UNSIGNED) { "The target of an ext4 image has to be local and unsigned" }
        require(identity.mkfsVersion == E2FS_VERSION && identity.fsckVersion == E2FS_VERSION && handover.mkfsSha256.get() == MKE2FS.sha && handover.fsckSha256.get() == E2FSCK.sha) {
            "Declared tools are not the ones of the profile"
        }
        val order = Ext4Order(identity.epochSeconds, identity.uuid, hashSeed.get(), reserve.get())
        val source = handover.archiveDirectory.get().asFile.toPath().resolve(PaxReceiptContract.ARCHIVE)
        if (Files.isRegularFile(source, NOFOLLOW_LINKS)) Files.size(source).let { require(it <= Ext4Writer.MOST_ARCHIVE) { "Archive of $it bytes, at most ${Ext4Writer.MOST_ARCHIVE}" } }
        val input = handover.open(scratch.dir)
        val allowed = budget.getOrElse(Ext4Writer.MOST_IMAGE)
        val programs = if (anyVersion.getOrElse(false)) programs.installed() else programs
        val written = Ext4Writer(order, programs, reader.asPath, allowed).write(scratch, input.archive, input.archiveSha256, ext4Items(input.inventory, input.declarations))

        val ready = Files.createDirectory(scratch.dir.resolve("ready"))
        val image = Files.move(written.image, ready.resolve(PUBLISHED_IMAGE), ATOMIC_MOVE)
        Files.writeString(ready.resolve(PUBLISHED_REPORT), "schema=pax-ext4-pack-v1\npurpose=local-unsigned-image-not-an-approval\nmodelId=${identity.target.modelId}\nlayoutId=${input.layoutId}\n" + written.report)
        check(hash(image) == written.sha256) { "The image was changed after it was read" }
        val target = destination.get().asFile.toPath()
        Files.createDirectories(target.parent)
        check(Files.notExists(target, NOFOLLOW_LINKS)) { "Another result appeared while this one was made" }
        Files.move(ready, target, ATOMIC_MOVE) // last, and on one file system only
        result = target.resolve(PUBLISHED_IMAGE).let {
            PaxExt4Published(it.toFile(), written.sha256, Files.size(it), allowed, input.archiveSha256, written.nodes, written.files, written.capabilities, order.reserve, written.freeBlocks, (programs.all + programs.library).mapNotNull { it.other() })
        }
        logger.lifecycle("PAXEXT4 model=${identity.target.modelId} archive=${input.archiveSha256} image=${written.sha256} nodes=${written.nodes} files=${written.files} " +
            "capabilities=${written.capabilities} local unsigned approval=none")
    }

    internal companion object {
        const val PUBLISHED_IMAGE = "image.ext4"
        const val PUBLISHED_REPORT = "report.txt"
    }
}

/** Binds the archive behind all of its gates, see bindPaxHandover. The first action deletes the result of an earlier build. */
fun PaxExt4Pack.bindPaxExt4(wire: PackWireTasks, receipt: TaskProvider<PaxReceiptVerify>, audit: TaskProvider<out Task>) {
    bindPaxHandover(handover, wire, receipt, audit)
    doFirst(object : Action<Task> {
        override fun execute(task: Task) = forget()
    })
}
