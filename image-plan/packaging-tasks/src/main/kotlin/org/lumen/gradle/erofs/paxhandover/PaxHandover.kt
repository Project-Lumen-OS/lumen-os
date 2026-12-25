// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxhandover

import org.gradle.api.Task
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.declarePreparedErofsIdentity
import org.lumen.gradle.erofs.packwire.PackWireTasks
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptContract
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptInputs
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptVerify
import org.lumen.gradle.erofs.paxreceipt.requirePaxReceipt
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
 * sets them. The task takes the archive from [open], never from [archiveDirectory].
 */
abstract class PaxHandoverInputs {
    /** Destination of the /60 task. */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val archiveDirectory: DirectoryProperty

    /** Everything the archive has to match: both documents, both metadata files, layout and packwire record, approved plan, audit report. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val documents: ConfigurableFileCollection

    @get:Input abstract val profile: Property<ErofsProfile>
    @get:Input abstract val mkfsSha256: Property<String>
    @get:Input abstract val fsckSha256: Property<String>

    /** Epoch, UUID and tool versions. The task has their values as inputs too. */
    @get:Internal abstract val identity: Property<PreparedErofsIdentity>

    private var wire: PackWireTasks? = null
    private var receipt: TaskProvider<PaxReceiptVerify>? = null
    private var audit: TaskProvider<out Task>? = null

    internal fun bind(wire: PackWireTasks, receipt: TaskProvider<PaxReceiptVerify>, audit: TaskProvider<out Task>) {
        check(this.wire == null) { "PAX handover is already bound" }
        this.wire = wire
        this.receipt = receipt
        this.audit = audit
        archiveDirectory.set(receipt.flatMap { it.archiveDirectory })
        documents.from(receipt.map {
            listOf(it.inventory, it.declarations, it.fsConfig, it.fileContexts, it.layoutRecord, it.plan.record, it.packwireRecord)
        }, audit.map { it.outputs.files.singleFile })
        profile.set(wire.requireMetadata.flatMap { it.profile })
        mkfsSha256.set(wire.requireMetadata.flatMap { it.mkfsSha256 })
        fsckSha256.set(wire.requireMetadata.flatMap { it.fsckSha256 })
        identity.set(wire.identity)
        listOf(archiveDirectory, documents, profile, mkfsSha256, fsckSha256, identity).forEach { it.disallowChanges() }
    }

    /**
     * Copies the archive and its documents into the new directory [stage]/pax and checks the copies, so a later
     * change of the originals cannot reach the image. [stage] is a private directory that the task deletes after
     * every outcome, like the scratch directory of the packers. It needs room for one more archive.
     */
    fun open(stage: Path): PaxHandover {
        val wire = checkNotNull(wire) { "Use bindPaxHandover" }
        val receipt = checkNotNull(receipt).get()
        val audit = checkNotNull(audit).get()
        val gate = wire.requireMetadata.get()
        check(gate.ranInThisBuild()) { "${gate.path} did not complete in this build, the profile may lose Android metadata" }
        check(audit.ranInThisBuild()) { "${audit.path} did not complete in this build, the tree may be laid out for another root" }
        // Each check passed for its own model. Only the record that both of them read joins the two.
        require(receipt.packwireRecord.get() == wire.prepare.get().record.get()) {
            "${gate.path} and ${receipt.path} checked different declarations"
        }

        require(stage.isAbsolute && stage.toRealPath() == stage) { "Handover stage is missing or linked" }
        val root = Files.createDirectory(stage.resolve("pax"), PRIVATE)
        val archives = Files.createDirectory(root.resolve("archive"), PRIVATE)
        val source = archiveDirectory.get().asFile.toPath()
        for (name in listOf(PaxReceiptContract.ARCHIVE, PaxReceiptContract.RECEIPT)) copy(source.resolve(name), archives.resolve(name))
        fun document(property: RegularFileProperty, name: String) = copy(property.get().asFile.toPath(), root.resolve(name))
        val inventory = document(receipt.inventory, "inventory.tsv")
        val declarations = document(receipt.declarations, "declarations.tsv")
        val checked = PaxReceiptContract.verify(archives, PaxReceiptInputs(
            inventory, declarations, document(receipt.fsConfig, "fs_config"), document(receipt.fileContexts, "file_contexts"),
            document(receipt.layoutRecord, "layout.txt"), document(receipt.plan.record, "plan.txt"),
            document(receipt.packwireRecord, "packwire.txt"),
            receipt.modelId.get(), receipt.epochSeconds.get(), receipt.archiveSha256.orNull))
        // The plan does not name the root of the system directory, so this model laid out for the other root passes all of
        // the above. Only the audit knows the requested root, and its report names the one archive that it accepted.
        val report = Files.readString(copy(audit.outputs.files.singleFile.toPath(), root.resolve("audit.tsv")))
        val accepted = listOf(receipt.modelId.get(), checked.archiveSha256, checked.archiveSha256, "${checked.entries}")
        require(EXACT.matchEntire(report)?.groupValues?.drop(1) == accepted) { "${audit.path} did not accept this archive for the requested root" }
        return PaxHandover(archives.resolve(PaxReceiptContract.ARCHIVE), inventory, declarations,
            checked.layoutId, checked.entries, checked.archiveSize, checked.archiveSha256)
    }
}

/**
 * Feeds [handover] of this packaging task from the declaration of [wire] and the archive accepted by [receipt].
 * All gates run first: packwireRequireMetadata stops a profile that loses attributes, the receipt check stops an
 * archive that does not belong to the current documents, and [audit] stops a tree laid out for another root than the
 * requested one. [audit] is the task that audits this tree again and compares every node of this archive, as
 * the step imageVerify does. Its only output is the report of PackReadCompare, and it runs in every build.
 * The task still has to require the profile it implements.
 */
fun Task.bindPaxHandover(
    handover: PaxHandoverInputs, wire: PackWireTasks, receipt: TaskProvider<PaxReceiptVerify>, audit: TaskProvider<out Task>,
) {
    dependsOn(wire.requireMetadata, audit)
    requirePaxReceipt(receipt)
    inputs.declarePreparedErofsIdentity(wire.identity)
    // A reused result never reaches [PaxHandoverInputs.open], be it up to date or from a cache. An excluded gate leaves all
    // inputs as they were, so each of the three has to have run in this build.
    outputs.upToDateWhen { listOf(audit, receipt, wire.requireMetadata).all { it.get().ranInThisBuild() } }
    handover.bind(wire, receipt, audit)
}

private val PRIVATE = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))

/** PackReadCompare of image-plan writes this one line for an archive without a finding: model, both digests, nodes. */
private val EXACT = Regex(
    "PACKREAD EXACT model=(\\S+) partition=[a-z][a-z0-9_]* image=([0-9a-f]{64}) read=([0-9a-f]{64}) nodes=([0-9]+) inodes=NOT_TESTED -\n"
)

/** For a gate that is never up to date: skipped means disabled, not executed means excluded. */
private fun Task.ranInThisBuild() = state.executed && state.failure == null && !state.skipped

private fun copy(from: Path, to: Path): Path {
    require(Files.isRegularFile(from, NOFOLLOW_LINKS)) { "${from.fileName} is missing or linked" }
    return Files.copy(from, to, NOFOLLOW_LINKS)
}
