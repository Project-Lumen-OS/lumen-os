// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packchain

import java.io.BufferedInputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Declaration
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.packmanifest.PackManifest
import org.lumen.imageplan.packmanifest.PackManifestPacked
import org.lumen.imageplan.packread.PackReadCompare
import org.lumen.imageplan.packwire.PackContainer
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.packread.PackReadCompare.Found
import org.lumen.imageplan.packread.PackReadCompare.Seen
import org.lumen.imageplan.paxexport.PaxExport
import org.lumen.imageplan.paxexport.PaxExportContent
import org.lumen.imageplan.paxexport.PaxExportReceipt
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.tracks.largeio.LargeFile
import org.lumen.tracks.paxreader.PaxReaderEntry
import org.lumen.tracks.paxreader.PaxReaderImage
import org.lumen.tracks.paxreader.PaxReaderProfile
import org.lumen.tracks.paxreader.PaxReaderReason
import org.lumen.tracks.paxreader.PaxReaderRefusal
import org.lumen.tracks.paxreader.PaxReaderType
import org.lumen.tracks.paxreader.readPaxReaderImage
import paxstream.PaxStreamArchive
import paxstream.PaxStreamReader

/**
 * The two joints around the archive of one partition. Before it: an audited tree becomes the documents of
 * the archive task. After it: the finished archive becomes a readback for the reference of the same audit.
 * An exact archive is not an image, and neither function is permission to package or release.
 */
internal object PackHandoff {
    /** The documents of a tree with real producers. The parts were checked together, so they cannot be mixed here. */
    fun export(admitted: PackAdmitted, destination: Path, container: PackContainer = PackContainer.EROFS): PaxExportReceipt =
        export(admitted.layout, admitted.checked.tree, admitted.evidence, destination, container)

    /**
     * Writes the five documents. Attributes and content digests are the reviewed ones that the audit compared
     * with the stage. The stage is not read here, so a later change of it is refused by the archive task.
     */
    fun export(layout: AppLayout, receipt: TreeBindReceipt, evidence: VerifiedInventory, destination: Path, container: PackContainer = PackContainer.EROFS): PaxExportReceipt {
        val tree = requireNotNull(receipt.checked.tree) { "an audit without its tree" }
        val key = receipt.review.key
        require(key.model == layout.declaration.profile.id && key.stock == layout.declaration.stock) { "audit of another pair" }
        val binding = tree.binding.run { ImageMetadataWriter.Binding(layoutId, baseArtifactSha256, partition) }
        require(key.binding == tree.binding && evidence.binding == binding) { "evidence of another tree" }
        // The files were verified under the census of the audit. Capability evidence has to describe the same one.
        val kinds = tree.entries.associate { it.path to kind(it.node.payload) }
        require(evidence.nodes.size == kinds.size && evidence.nodes.associate { it.relativePath to it.kind } == kinds) {
            "evidence of another census"
        }
        val declarations = Declarations(binding, tree.entries.map { Declaration(it.path, it.node.attributes) })
        val digests = buildMap {
            for ((path, node) in tree.entries) (node.payload as? Payload.Regular)?.let { put(path, it.sha256) }
        }
        return PaxExport.export(layout, evidence, declarations,
            PaxExportContent(binding, PaxExport.censusId(evidence), digests), destination, receipt, container)
    }

    /** Compares every node of the finished archive with the audited tree. */
    fun check(layout: AppLayout, receipt: TreeBindReceipt, evidence: VerifiedInventory, archives: Path): PackReadCompare.Report {
        val key = receipt.review.key
        val packed = PackManifestPacked(key.model, key.stock, key.binding, recorded(archives.resolve(PaxStreamArchive.RECEIPT)))
        val reference = PackManifest.reference(layout, receipt, evidence, packed)
        return PackReadCompare.compare(reference, readback(archives.resolve(PaxStreamArchive.ARCHIVE), key.binding.partition))
    }

    /** What the writer says it finished. Null when the receipt has no such row, which the reference rejects. */
    private fun recorded(receipt: Path): String? {
        require(Files.isRegularFile(receipt, NOFOLLOW_LINKS)) { "archive without a receipt" }
        return Files.readAllLines(receipt).map { it.split('\t') }.singleOrNull { it.first() == PaxStreamArchive.ARCHIVE }?.getOrNull(2)
    }

    /**
     * An archive does not name its partition: [partition] is the one this archive was requested for.
     * The reader refuses every extended header other than the path, the link target, the label and the capability of a
     * file, so an entry that it returns without a capability has none.
     */
    fun readback(archive: Path, partition: String): PackReadCompare.Readback {
        require(Files.isRegularFile(archive, NOFOLLOW_LINKS)) { "archive is not a file" }
        val hash = MessageDigest.getInstance("SHA-256")
        // The reader consumes the file to its end, so the digest covers all of it.
        val entries = DigestInputStream(BufferedInputStream(Files.newInputStream(archive, NOFOLLOW_LINKS), 1 shl 16), hash)
            .use(PaxStreamReader::read)
        return PackReadCompare.Readback(HexFormat.of().formatHex(hash.digest()), partition, entries.size, entries.map {
            val payload = it.sha256?.let { sha -> Payload.Regular(it.size, sha) } ?: it.target?.let(Payload::Symlink) ?: Payload.Directory
            Seen(it.path, Found.Node(payload), ImageAttributes(it.mode, it.uid, it.gid, it.label), it.capability?.let(Capability::Raw) ?: Capability.Absent)
        })
    }

    /**
     * Compares every inode of an image that was built from that archive elsewhere. [recorded] is the digest its
     * builder reported, never one computed from [image] here.
     */
    fun checkImage(layout: AppLayout, receipt: TreeBindReceipt, evidence: VerifiedInventory, recorded: String?, image: ByteArray): PackReadCompare.Report =
        checkImage(layout, receipt, evidence, recorded) { readback(image, it) }

    /**
     * The same comparison for an image of any length, which stays in its file. [image] is absolute and has no link in any
     * component. Only a caller that names another [profile] accepts another kind of image than the neutral one. [seen] gets
     * all that was read, for what this comparison leaves out.
     */
    fun checkImage(
        layout: AppLayout, receipt: TreeBindReceipt, evidence: VerifiedInventory, recorded: String?, image: Path,
        profile: PaxReaderProfile = PaxReaderProfile.UNCOMPRESSED, seen: (PaxReaderImage) -> Unit = {},
    ): PackReadCompare.Report =
        checkImage(layout, receipt, evidence, recorded) { partition -> LargeFile.open(image).use { readback(it, partition, profile, seen) } }

    /** The pair, the tree and the recorded digest are accepted before [read] touches the image. */
    private fun checkImage(
        layout: AppLayout, receipt: TreeBindReceipt, evidence: VerifiedInventory, recorded: String?, read: (String) -> PackReadCompare.Readback,
    ): PackReadCompare.Report {
        val key = receipt.review.key
        val packed = PackManifestPacked(key.model, key.stock, key.binding, recorded)
        return PackReadCompare.compare(PackManifest.reference(layout, receipt, evidence, packed), read(key.binding.partition))
    }

    /**
     * Reads the image without the native tools. An image does not name its partition either.
     * What it says about a capability is decided in [capability] alone.
     */
    fun readback(image: ByteArray, partition: String): PackReadCompare.Readback {
        val parsed = readPaxReaderImage(image)
        return readback(parsed, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(image)), partition)
    }

    /**
     * The same reading of an open file. Its nodes and its digest come from two passes, and each of them refuses a file
     * that is no longer the one that was opened. So both describe the same bytes. A capability that [profile] lets
     * through is passed on byte by byte.
     *
     * An image is packed with one time for all of its nodes. Neither the audited tree nor this readback has a place for
     * another one, and their comparison would not see it. So a node with a time of its own is refused here as NODE_TIME.
     * [seen] has got the image with all times before that.
     */
    fun readback(image: LargeFile, partition: String, profile: PaxReaderProfile = PaxReaderProfile.UNCOMPRESSED, seen: (PaxReaderImage) -> Unit = {}): PackReadCompare.Readback {
        val parsed = readPaxReaderImage(image, profile).also(seen)
        return readback(parsed, image.sha256(), partition)
    }

    private fun readback(parsed: PaxReaderImage, digest: String, partition: String): PackReadCompare.Readback {
        val own = parsed.entries.filter(parsed::ownTime)
        if (own.isNotEmpty()) throw PaxReaderRefusal(PaxReaderReason.NODE_TIME, "${own.size} nodes have a time of their own, the first is ${own.first().path}")
        // Counted from the claimed inode areas: an entry lost on the way does not lower this count with it.
        val inodes = parsed.regions.count { it.owner.endsWith(" inode") }
        return PackReadCompare.Readback(digest, partition, inodes, parsed.entries.map {
            val payload = when (it.type) {
                PaxReaderType.DIRECTORY -> Payload.Directory
                PaxReaderType.FILE -> Payload.Regular(it.size, requireNotNull(it.sha256))
                PaxReaderType.SYMLINK -> Payload.Symlink(requireNotNull(it.link).text)
            }
            Seen(it.path.removePrefix("/"), Found.Node(payload),
                ImageAttributes(it.mode.toString(8).padStart(4, '0'), it.uid, it.gid, it.label), capability(it))
        })
    }

    /** The exact bytes that the image reader found. Without a value the inode has no attribute other than its label. */
    private fun capability(inode: PaxReaderEntry): Capability = inode.capability?.let { Capability.Raw(it.hex) } ?: Capability.Absent

    private fun kind(payload: Payload): Kind = when (payload) {
        Payload.Directory -> Kind.DIRECTORY
        is Payload.Regular -> Kind.REGULAR
        is Payload.Symlink -> Kind.SYMLINK
    }
}
