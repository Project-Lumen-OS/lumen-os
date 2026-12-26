// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxhandover

import org.gradle.api.Task
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.specs.Spec
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.declarePreparedErofsIdentity
import org.lumen.gradle.erofs.hash
import org.lumen.gradle.erofs.packwire.PackWireTasks
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptContract
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptInputs
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptVerify
import org.lumen.gradle.erofs.paxreceipt.requirePaxReceipt
import org.lumen.gradle.suite.Step
import org.lumen.gradle.suite.goesBy
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/**
 * Private copies of one archive and its documents that passed the receipt check after they were copied.
 * A statement about inputs, never an approval to package or release.
 */
class PaxHandover internal constructor(
    val archive: Path, val inventory: Path, val declarations: Path,
    val layoutId: String, val entries: Int, val archiveSize: Long, val archiveSha256: String,
)

/**
 * Inputs of a task that packages the PAX archive of one model, for a property with @get:Nested. [bindPaxHandover]
 * sets them, everything but [report] as the receipt check has it. The task takes the archive from [open], never from [archiveDirectory].
 */
abstract class PaxHandoverInputs {
    /** Destination of the /60 task. */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val archiveDirectory: DirectoryProperty

    // Everything the archive has to match: both documents, both metadata files, layout record, approved plan and packwire record.
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val inventory: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val declarations: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val fsConfig: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val fileContexts: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val layoutRecord: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val plan: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val packwireRecord: RegularFileProperty

    /** The report of the audit about this archive. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val report: RegularFileProperty

    @get:Input abstract val modelId: Property<String>
    @get:Input abstract val epochSeconds: Property<Long>
    /** The reference declared for /60, null when none was declared. */
    @get:Input @get:Optional abstract val archiveSha256: Property<String>
    @get:Input abstract val profile: Property<ErofsProfile>
    @get:Input abstract val mkfsSha256: Property<String>
    @get:Input abstract val fsckSha256: Property<String>

    /** Epoch, UUID and tool versions. The task has their values as inputs too. */
    @get:Internal abstract val identity: Property<PreparedErofsIdentity>

    /** The three gates before the packer: the profile keeps the metadata, the archive belongs to the documents, and the tree is laid out for the requested root. */
    private var gates: Gates? = null

    internal fun bind(task: Task, wire: PackWireTasks, receipt: TaskProvider<PaxReceiptVerify>, audit: TaskProvider<out Task>) {
        check(gates == null) { "PAX handover is already bound" }
        gates = Gates(task.goesBy(wire.requireMetadata), task.requirePaxReceipt(receipt), task.goesBy(audit))
        archiveDirectory.set(receipt.flatMap { it.archiveDirectory })
        inventory.set(receipt.flatMap { it.inventory })
        declarations.set(receipt.flatMap { it.declarations })
        fsConfig.set(receipt.flatMap { it.fsConfig })
        fileContexts.set(receipt.flatMap { it.fileContexts })
        layoutRecord.set(receipt.flatMap { it.layoutRecord })
        plan.set(receipt.flatMap { it.plan.record })
        packwireRecord.set(receipt.flatMap { it.packwireRecord })
        report.set(task.project.layout.file(audit.map { it.outputs.files.singleFile }))
        modelId.set(receipt.flatMap { it.modelId })
        epochSeconds.set(receipt.flatMap { it.epochSeconds })
        archiveSha256.set(receipt.flatMap { it.archiveSha256 })
        profile.set(wire.requireMetadata.flatMap { it.profile })
        mkfsSha256.set(wire.requireMetadata.flatMap { it.mkfsSha256 })
        fsckSha256.set(wire.requireMetadata.flatMap { it.fsckSha256 })
        identity.set(wire.identity)
        listOf(archiveDirectory, inventory, declarations, fsConfig, fileContexts, layoutRecord, plan, packwireRecord, report, modelId, epochSeconds, archiveSha256, profile, mkfsSha256, fsckSha256, identity)
            .forEach { it.disallowChanges() }
        // A reused result never reaches [open], be it up to date or from a cache. An excluded gate leaves all inputs as they were, so each of the three has to have run in this build.
        task.outputs.upToDateWhen(checkNotNull(gates))
    }

    /**
     * Copies the archive and its documents into the new directory [stage]/pax and checks the copies, so a later
     * change of the originals cannot reach the image. [stage] is a private directory that the task deletes after
     * every outcome, like the scratch directory of the packers. It needs room for one more archive.
     */
    fun open(stage: Path): PaxHandover {
        val (gate, receipt, audit) = checkNotNull(gates) { "Use bindPaxHandover" }
        gate.requireRan("The profile may lose Android metadata")
        receipt.requireRan()
        audit.requireRan("The tree may be laid out for another root")

        require(stage.isAbsolute && stage.toRealPath() == stage) { "Handover stage is missing or linked" }
        val root = Files.createDirectory(stage.resolve("pax"), PRIVATE)
        val archives = Files.createDirectory(root.resolve("archive"), PRIVATE)
        /** Each copy with its original. */
        val copies = linkedMapOf<Path, Path>()
        fun copy(from: Path, to: Path): Path {
            require(Files.isRegularFile(from, NOFOLLOW_LINKS)) { "${from.fileName} is missing or linked" }
            copies[to] = from
            return Files.copy(from, to, NOFOLLOW_LINKS)
        }
        val source = archiveDirectory.get().asFile.toPath()
        for (name in listOf(PaxReceiptContract.ARCHIVE, PaxReceiptContract.RECEIPT)) copy(source.resolve(name), archives.resolve(name))
        fun document(property: RegularFileProperty, name: String) = copy(property.get().asFile.toPath(), root.resolve(name))
        val (inventory, declarations) = document(inventory, "inventory.tsv") to document(declarations, "declarations.tsv")
        val packwire = document(packwireRecord, "packwire.txt")
        val checked = PaxReceiptContract.verify(archives, PaxReceiptInputs(
            inventory, declarations, document(fsConfig, "fs_config"), document(fileContexts, "file_contexts"),
            document(layoutRecord, "layout.txt"), document(plan, "plan.txt"), packwire,
            modelId.get(), epochSeconds.get(), archiveSha256.orNull))
        // The plan does not name the root of the system directory, so this model laid out for the other root passes all of
        // the above. Only the audit knows the requested root, and its report names the one archive that it accepted.
        val report = copy(report.get().asFile.toPath(), root.resolve("audit.tsv"))
        val accepted = listOf(modelId.get(), checked.archiveSha256, checked.archiveSha256, "${checked.entries}")
        require(EXACT.matchEntire(Files.readString(report))?.groupValues?.drop(1) == accepted) { "${audit.path} did not accept this archive for the requested root" }
        // All of this could be the complete delivery of another build, which agrees with itself. So every copy is what the gates of this build have seen: the receipt check each of the files that were compared above, the
        // gate the same packwire record, which is all that joins the two, and the audit its own report.
        for ((file, sha256) in checked.read) receipt.requireLeft(copies.getValue(file).toFile(), sha256)
        gate.requireLeft(packwireRecord.get().asFile, checked.read.getValue(packwire))
        audit.requireLeft(copies.getValue(report).toFile(), hash(report))
        return PaxHandover(archives.resolve(PaxReceiptContract.ARCHIVE), inventory, declarations,
            checked.layoutId, checked.entries, checked.archiveSize, checked.archiveSha256)
    }
}

/** What has to have run in this build before the archive goes on. */
private data class Gates(val metadata: Step, val receipt: Step, val audit: Step) : Spec<Task> {
    override fun isSatisfiedBy(task: Task) = metadata.ran && receipt.ran && audit.ran
}

/**
 * Feeds [handover] of this packaging task from the declaration of [wire] and the archive accepted by [receipt].
 * All gates run first: packwireRequireMetadata stops a profile that loses attributes, the receipt check stops an
 * archive that does not belong to the current documents, and [audit] stops a tree laid out for another root than the
 * requested one. [audit] is the task that audits this tree again and compares every node of this archive, as
 * the step imageVerify does. Its only output is the report of PackReadCompare, it runs in every build, and it is witnessed with that report.
 * The task still has to require the profile it implements.
 */
fun Task.bindPaxHandover(
    handover: PaxHandoverInputs, wire: PackWireTasks, receipt: TaskProvider<PaxReceiptVerify>, audit: TaskProvider<out Task>,
) {
    inputs.declarePreparedErofsIdentity(wire.identity)
    handover.bind(this, wire, receipt, audit)
}

private val PRIVATE = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))

/** PackReadCompare of image-plan writes this one line for an archive without a finding: model, both digests, nodes. */
private val EXACT = Regex(
    "PACKREAD EXACT model=(\\S+) partition=[a-z][a-z0-9_]* image=([0-9a-f]{64}) read=([0-9a-f]{64}) nodes=([0-9]+) inodes=NOT_TESTED -\n"
)
