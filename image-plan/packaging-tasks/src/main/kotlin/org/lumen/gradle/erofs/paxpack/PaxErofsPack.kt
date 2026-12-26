// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxpack

import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import javax.inject.Inject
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
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.TaskState
import org.gradle.api.tasks.UntrackedTask
import org.gradle.workers.WorkerExecutor
import org.lumen.gradle.erofs.FSCK
import org.lumen.gradle.erofs.MKFS
import org.lumen.gradle.erofs.PRIVATE_DIR
import org.lumen.gradle.erofs.Scratch
import org.lumen.gradle.erofs.ToolFailure
import org.lumen.gradle.erofs.ToolPin
import org.lumen.gradle.erofs.ToolRun
import org.lumen.gradle.erofs.ToolStart
import org.lumen.gradle.erofs.ToolUse
import org.lumen.gradle.erofs.checkedRoot
import org.lumen.gradle.erofs.hash
import org.lumen.gradle.erofs.inStage
import org.lumen.gradle.erofs.launch
import org.lumen.gradle.erofs.packwire.PackWireTasks
import org.lumen.gradle.erofs.paxhandover.PaxHandover
import org.lumen.gradle.erofs.paxhandover.PaxHandoverInputs
import org.lumen.gradle.erofs.paxhandover.bindPaxHandover
import org.lumen.gradle.erofs.paxprofile.PaxErofsConclusion
import org.lumen.gradle.erofs.paxprofile.PaxErofsProcess
import org.lumen.gradle.erofs.paxprofile.PaxErofsProfile
import org.lumen.gradle.erofs.paxprofile.PaxErofsRun
import org.lumen.gradle.erofs.paxprofile.PaxErofsRuns
import org.lumen.gradle.erofs.paxprofile.conclude
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptContract
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptVerify
import org.lumen.gradle.erofs.stageLock
import org.lumen.gradle.erofs.verifyImage
import org.lumen.gradle.suite.handOver

/** The programs of one task. The defaults are the only ones outside the checks of this package. Null leaves the time to the profile. */
internal class PaxErofsPrograms(val mkfs: ToolPin = MKFS, val fsck: ToolPin = FSCK, val limit: Duration? = null) {
    /** Those of this computer in the place of the pinned ones, for a checking build. */
    fun installed(): PaxErofsPrograms = PaxErofsPrograms(mkfs.installed() ?: mkfs, fsck.installed() ?: fsck, limit)
}

/**
 * The image that a task published in this build, with the digest that it reports for it. [budget] is the most bytes that its
 * profile allows. [compressed] counts the files that the separate reader found compressed.
 * [movedLinks] counts the links that got a block of their own after mkfs.erofs, see moveLinks. [clearedPaddings] has for each of the
 * two runs the number of places that clearPadding cleared. Null stands for a number that nobody has counted, and then there is no image.
 */
class PaxErofsPublished internal constructor(
    val image: File, val sha256: String, val size: Long, val budget: Long, val archiveSha256: String, val nodes: Int, val files: Int, val compressed: Int?,
    val movedLinks: Int? = null, val clearedPaddings: List<Int>? = null, /** Programs that are not the pinned ones. */ val others: List<String> = emptyList(),
)

/**
 * Packs the verified PAX archive of one model into an EROFS image. Two runs of the pinned mkfs.erofs have to
 * write the same bytes, fsck.erofs has to accept them, and a separate reader in its own JVM has to find every node of
 * the archive in them. PaxErofsProfile concludes from those runs whether everything was kept. The image and its report
 * then appear by one atomic move. Nothing here is an approval: the image is local and unsigned.
 *
 * The declared profile decides about the command, the target and every limit, see PaxErofsBounds.
 */
@UntrackedTask(because = "Pack and compare in every build. Gradle must not create, restore or reuse the image")
abstract class PaxErofsPack : DefaultTask() {
    /** The only way to the archive: without a confirmed receipt there is none. [bindPaxErofs] sets it. */
    @get:Nested abstract val handover: PaxHandoverInputs

    /** Classes with PaxReaderMain and what it needs. It shares no code with this module. */
    @get:Classpath abstract val reader: ConfigurableFileCollection

    /** The most bytes that an image of this model may have. Without it the bound of the profile holds. */
    @get:Input @get:Optional abstract val budget: Property<Long>

    /** Whether other versions of the programs than the pinned ones will do, as for a checking build. The answer names them. */
    @get:Input abstract val anyVersion: Property<Boolean>

    /** Holds nothing but the image and its report. Not declared as an output, see above. */
    @get:Internal abstract val destination: DirectoryProperty

    /** Replaced only by the checks of this package, for faults that the pinned programs do not have. */
    @get:Internal internal var programs = PaxErofsPrograms()

    /** The programs that the last run started, with their limits. Read only by the checks of this package. */
    @get:Internal internal var started: List<ToolStart> = emptyList()
        private set

    private var result: PaxErofsPublished? = null

    /** For the next task of the same build. The files of an earlier build are never returned. */
    fun published(): PaxErofsPublished {
        check(ended(state)) { "$path did not pack an image in this build" }
        return packed()
    }

    /** For the last action of this task itself, which has no state yet. Every run forgets the result of the one before. */
    internal fun packed() = checkNotNull(result) { "$path has no result" }

    /** Of the public type: DefaultTask returns an internal one, and the JAR with JavaExec makes the compiler believe that its failure is never null. */
    private fun ended(state: TaskState) = state.executed && state.failure == null && !state.skipped

    /** The old image and report go first, so that no failure can leave them behind as an answer about the current archive. */
    internal fun forget() {
        result = null
        val target = destination.get().asFile.toPath()
        if (Files.notExists(target, NOFOLLOW_LINKS)) return
        // Only what this task writes. A link in its place goes too, without a look at where it leads.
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
        val bounds = requireNotNull(PaxErofsBounds.of(handover.profile.get())) { "$path does not implement ${handover.profile.get()}" }.forModel(budget.orNull)
        val stages = (workshop.orNull?.asFile?.also { it.mkdirs() } ?: temporaryDir).toPath().toRealPath().resolve("stages")
        if (Files.notExists(stages, NOFOLLOW_LINKS)) Files.createDirectory(stages, PRIVATE_DIR)
        val root = checkedRoot(stages)
        try {
            inStage(root) { scratch ->
                try {
                    packIn(scratch, bounds)
                } catch (failure: ToolFailure) {
                    // The transcript goes with the stage.
                    val said = failure.said().trimEnd().lines().takeLast(20).joinToString("\n") { it.take(400) }
                    logger.error("$path: ${failure.message}\n$said")
                    throw failure
                } finally {
                    started = scratch.started.toList()
                }
            }
        } catch (busy: FileAlreadyExistsException) {
            if (busy.file != "${stageLock(root)}") throw busy
            throw IllegalStateException("The stage is occupied by another run, or one was killed. Delete $root only if none is running", busy)
        }
    }

    private fun packIn(scratch: Scratch, bounds: PaxErofsBounds) {
        val identity = handover.identity.get()
        val (mkfsSha256, fsckSha256) = handover.mkfsSha256.get() to handover.fsckSha256.get()
        val programs = if (anyVersion.getOrElse(false)) programs.installed() else programs
        val limit = programs.limit ?: bounds.program
        val maker = ToolUse(programs.mkfs, identity.mkfsVersion, mkfsSha256, limit)
        val checker = ToolUse(programs.fsck, identity.fsckVersion, fsckSha256, limit)
        // Empty for the pinned programs. A result that was made by another one says so itself.
        val standIns = listOf(Triple("mkfs", mkfsSha256, maker.verifyIdentity()), Triple("fsck", fsckSha256, checker.verifyIdentity()))
            .filter { (_, declared, ran) -> ran != declared }.associate { (name, _, ran) -> name to ran }
        for (tool in listOf(maker, checker)) tool.verifyVersion(scratch)

        val source = handover.archiveDirectory.get().asFile.toPath().resolve(PaxReceiptContract.ARCHIVE)
        // Before it is copied. Whatever else is wrong with the file is refused by the handover.
        if (Files.isRegularFile(source, NOFOLLOW_LINKS)) Files.size(source).let {
            require(it <= bounds.archive) { "Archive of $it bytes, at most ${bounds.archive} in a ${bounds.note}" }
        }
        val input = handover.open(scratch.dir)
        // What the runs really use, taken from the declaration. Whether that is the proven profile is concluded at the end.
        val declared = checkNotNull(PaxErofsProfile.of(handover.profile.get(), identity))
        val used = declared.copy(epochSeconds = identity.epochSeconds, uuid = identity.uuid,
            mkfsVersion = identity.mkfsVersion, mkfsSha256 = mkfsSha256, fsckVersion = identity.fsckVersion, fsckSha256 = fsckSha256)
        val arguments = used.mkfsArguments(STAGED_IMAGE, STAGED_ARCHIVE)

        val built = listOf("a", "b").map { name -> build(scratch.nested("run-$name"), name, input, used, arguments, maker, checker, bounds) }
        val (first, second) = built
        check(Files.mismatch(first.image, second.image) == -1L) {
            "Two runs wrote different images: ${first.note.imageSha256} and ${second.note.imageSha256}"
        }
        // The archive that the report names is still the one in its place.
        check(hash(source) == input.archiveSha256) { "The archive was changed while it was packed" }

        val seen = read(scratch.nested("reader"), first.image, bounds)
        val conclusion = declared.conclude(input, identity, mkfsSha256, fsckSha256,
            PaxErofsRuns.of(built.map { it.note }).control(seen.readSha256, seen.header, seen.nodes))
        conclusion.requireKept()
        val files = seen.requireContents(input)
        val compressed = seen.requireCompressed(used.blockSize)

        val ready = Files.createDirectory(scratch.dir.resolve("ready"))
        val image = Files.move(first.image, ready.resolve(PUBLISHED_IMAGE), ATOMIC_MOVE)
        val cleared = built.map { it.cleared }
        Files.writeString(ready.resolve(PUBLISHED_REPORT), report(input, used, standIns, arguments, files, compressed, Files.size(image), bounds, conclusion, first.moved, cleared))
        val sha256 = hash(image)
        conclusion.requireSameImage(sha256)
        val target = destination.get().asFile.toPath()
        Files.createDirectories(target.parent)
        check(Files.notExists(target, NOFOLLOW_LINKS)) { "Another result appeared while this one was made" }
        // Last. On one file system only: without that there is no atomic move, and no other way is tried.
        Files.move(ready, target, ATOMIC_MOVE)
        result = target.resolve(PUBLISHED_IMAGE).let {
            PaxErofsPublished(it.toFile(), sha256, Files.size(it), bounds.image, input.archiveSha256, conclusion.entries, files, compressed, first.moved, cleared, listOfNotNull(programs.mkfs, programs.fsck, programs.mkfs.library).mapNotNull { it.other() })
        }
        logger.lifecycle("PAXEROFS model=${conclusion.modelId} archive=${input.archiveSha256} image=$sha256 nodes=${conclusion.entries} files=$files " +
            "compressed=$compressed local unsigned " + standIns.keys.joinToString("") { "stand-in=$it " } + "approval=none")
    }

    /** [moved] and [cleared] count what was changed after mkfs.erofs, see ErofsLinks.kt. */
    private class Built(val image: Path, val note: PaxErofsRun, val moved: Int, val cleared: Int)

    /**
     * One complete run in a directory of its own. The archive is there under a second name and not as a copy: it is the private one of this task already, it is read before and behind each run, and two more
     * copies were a third of everything that an image wrote to the disk, for which all images of a computer wait.
     */
    private fun build(run: Scratch, name: String, input: PaxHandover, used: PaxErofsProfile, arguments: List<String>, maker: ToolUse, checker: ToolUse, bounds: PaxErofsBounds): Built {
        Files.setPosixFilePermissions(input.archive, PosixFilePermissions.fromString("r--------"))
        val archive = Files.createLink(run.dir.resolve(STAGED_ARCHIVE), input.archive)
        fun requireArchive() = check(hash(archive) == input.archiveSha256) { "The archive of run $name was changed while it was packed" }
        requireArchive()
        val made = maker.run(run, *arguments.toTypedArray())
        requireArchive()
        val image = run.dir.resolve(STAGED_IMAGE)
        check(Files.isRegularFile(image, NOFOLLOW_LINKS)) { "Run $name wrote no image" }
        // Before the checks, so that fsck.erofs, the reader and the digests are all about the image that is published.
        val cleared = clearPadding(image, bounds.image)
        val moved = moveLinks(image, bounds.image)
        val checked = verifyImage(checker, run, image, bounds.image)
        return Built(image, PaxErofsRun(name, input.archiveSha256, used, checked.sha256, made.process(), checked.fsck.process()), moved, cleared)
    }

    private fun ToolRun.process() = PaxErofsProcess(pid, startNs, endNs)

    private fun read(own: Scratch, image: Path, bounds: PaxErofsBounds): PaxErofsSeen {
        val table = own.dir.resolve("nodes.tsv")
        val java = Path.of(System.getProperty("java.home"), "bin", "java")
        val command = listOf("$java", "-Xmx${bounds.readerHeap}", "-XX:ActiveProcessorCount=2", "-XX:-UsePerfData", "-cp", reader.asPath, READER, "$image", "$table", bounds.packed)
        try {
            launch(own, "The separate reader", command, bounds.reader, "C.UTF-8")
        } catch (failure: ToolFailure) {
            val reason = failure.said().lines().firstOrNull { it.startsWith("REFUSED ") } ?: throw failure
            throw ToolFailure("The separate reader refused the image: ${reason.removePrefix("REFUSED ")}", failure.transcript)
        }
        return PaxErofsSeen.of(Files.readString(table), bounds.packed)
    }

    /**
     * The same text for the same archive and programs, except for clearedPaddings: mkfs.erofs leaves bytes of its own memory there,
     * and nobody promises that every run leaves as many. The image has none of them. Times and processes are only in the log.
     */
    private fun report(
        input: PaxHandover, used: PaxErofsProfile, standIns: Map<String, String>, arguments: List<String>, files: Int, compressed: Int, bytes: Long,
        bounds: PaxErofsBounds, conclusion: PaxErofsConclusion, moved: Int, cleared: List<Int>,
    ): String = buildString {
        appendLine("schema=pax-erofs-pack-v1\npurpose=${bounds.note.replace(' ', '-')}-not-an-approval")
        appendLine("archiveSha256=${input.archiveSha256}\narchiveBytes=${input.archiveSize}")
        appendLine("imageSha256=${conclusion.imageSha256}\nimageBytes=$bytes")
        appendLine("mkfsVersion=${used.mkfsVersion}\nmkfsSha256=${used.mkfsSha256}\nfsckVersion=${used.fsckVersion}\nfsckSha256=${used.fsckSha256}")
        // Those above are the declared ones. This is what ran in the place of one of them.
        for ((name, sha256) in standIns) appendLine("standIn.${name}Sha256=$sha256")
        appendLine("profile=${handover.profile.get()}")
        appendLine("arguments=${arguments.joinToString(" ")}")
        appendLine("equalRuns=2\nequalContents=$files")
        // Zero is an answer too: no file of the tree was longer than a block.
        appendLine("compressedFiles=$compressed\nimageBudget=${bounds.image}")
        // The only things in the image that mkfs.erofs did not write. The paddings are counted in each of the two runs.
        appendLine("linksInOwnBlock=$moved")
        appendLine("clearedPaddings=${cleared.joinToString(",")}")
        for (line in conclusion.render().trimEnd().lines()) appendLine("conclusion.$line")
    }

    private companion object {
        const val READER = "org.lumen.imageplan.paxreader.PaxReaderMainKt"
        const val STAGED_ARCHIVE = "in.tar"
        const val STAGED_IMAGE = "out.erofs"
    }
}

/**
 * Binds the archive behind all of its gates, see bindPaxHandover. The first action of the task deletes the result of an
 * earlier build, before the receipt or anything else can refuse. A gate that fails as a task of its own still comes
 * before that. PaxErofsPack.published never returns what such a build left in its place.
 */
fun PaxErofsPack.bindPaxErofs(wire: PackWireTasks, receipt: TaskProvider<PaxReceiptVerify>, audit: TaskProvider<out Task>) {
    bindPaxHandover(handover, wire, receipt, audit)
    // Added last, so it runs first. Not a lambda: Gradle cannot track the implementation of a Java lambda.
    doFirst(object : Action<Task> {
        override fun execute(task: Task) = forget()
    })
}
