// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packread

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.ProjectionMetadataAudit.ImageInodes
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.HexFormat

/** Compares two complete inventories of one partition AFTER packaging: the reference that was
 * approved for packing, and what a separate reader reported from the packed image. This opens no
 * image and cannot prove where a readback came from, see [Report.imageInodes]. The staging tree
 * before packaging belongs to PrepackTreeAudit and is not examined again.
 */
internal object PackReadCompare {
    /** [imageSha256] is the packer's record for this pair and partition, never the reader's claim. */
    data class Subject(
        val model: String, val stock: String, val binding: PrepackTreeAudit.Binding, val imageSha256: String,
    ) {
        init {
            require(word.matches(model) && word.matches(stock) && partitionName.matches(binding.partition) &&
                listOf(binding.layoutId, binding.baseArtifactSha256, imageSha256).all(sha::matches)) {
                "incomplete packread subject"
            }
        }
    }

    /** The audited final tree, with the capability evidence that was given to ImageMetadataWriter. */
    data class Reference(
        val subject: Subject, val entries: List<PrepackTreeAudit.Entry>,
        val metadata: ImageMetadataWriter.VerifiedInventory,
    )

    sealed interface Found {
        data class Node(val payload: Payload) : Found
        /** Device, FIFO or socket: a successful reading that no reference can match. */
        data object Special : Found
    }

    /** The security.capability xattr as stored in the image. */
    sealed interface Capability {
        /** The xattrs of this inode were listed and the name is not among them. */
        data object Absent : Capability
        /** The whole raw value in lowercase hex, so that no part of it is lost in decoding. */
        data class Raw(val hex: String) : Capability
    }

    /** One inode as read from the image. Null means "not read": it rejects the readback and is
     * never replaced by zero or by the reference value. The label is the security.selinux text
     * without its single terminating NUL, if the file system stores one.
     */
    data class Seen(val path: String, val found: Found?, val attributes: ImageAttributes?, val capability: Capability?)

    /** [imageSha256] covers the image bytes the reader used. [enumerated] is its own count of all
     * nodes, with the root and with those it failed to read, not the size of [nodes].
     */
    data class Readback(val imageSha256: String?, val partition: String?, val enumerated: Int?, val nodes: List<Seen>)

    enum class Side { REFERENCE, READBACK }
    enum class Issue { BINDING, IMAGE, COUNT, PATH, DUPLICATE, TREE, CONTENT, MODE, UID, GID, SELINUX, CAPABILITY }
    enum class Field { MISSING, EXTRA, TYPE, LENGTH, SHA256, LINK_TARGET, MODE, UID, GID, SELINUX, CAPABILITY }
    enum class Verdict { EXACT, DIFFERENT, REJECTED }

    /** Data that is absent or unusable. A path that is itself invalid is left out. */
    data class Gap(val side: Side, val issue: Issue, val path: String?)
    /** Null means that the node or the field does not exist on that side. */
    data class Difference(val path: String, val field: Field, val expected: String?, val actual: String?)

    data class Report(
        val subject: Subject, val readImageSha256: String?, val nodes: Int,
        val gaps: List<Gap>, val differences: List<Difference>,
    ) {
        /** Matching inventories are not an observation of image inodes. */
        val imageInodes = ImageInodes.NOT_TESTED
        val verdict = when {
            gaps.isNotEmpty() -> Verdict.REJECTED
            differences.isNotEmpty() -> Verdict.DIFFERENT
            else -> Verdict.EXACT
        }

        /** No paths or values from the tree. */
        fun summary(): String {
            val counts = gaps.groupingBy { "${it.side}.${it.issue}" }.eachCount() +
                differences.groupingBy { "${it.field}" }.eachCount()
            return "PACKREAD $verdict pair=${subject.model}-${subject.stock} partition=${subject.binding.partition} " +
                "image=${subject.imageSha256} read=${readImageSha256?.takeIf(sha::matches) ?: "-"} nodes=$nodes " +
                "inodes=$imageInodes ${counts.entries.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "-" }}"
        }

        /** Private evidence, one TSV line per finding: model, stock, partition, layout, base artifact,
         * image, GAP or DIFF, side, path from the partition root, issue or field, expected, actual.
         */
        fun rows(): List<String> {
            val key = with(subject) {
                listOf(model, stock, binding.partition, binding.layoutId, binding.baseArtifactSha256, imageSha256)
            }
            return (gaps.map { listOf("GAP", it.side.name, it.path?.let { p -> "/$p" }, it.issue.name, null, null) } +
                differences.map { listOf("DIFF", null, "/${it.path}", it.field.name, it.expected, it.actual) })
                .map { row -> (key + row.map(String?::orEmpty)).joinToString("\t") }
        }

        fun requireExact() = check(verdict == Verdict.EXACT) { summary() }
    }

    private val sha = Regex("[0-9a-f]{64}")
    private val word = Regex("[A-Za-z0-9._-]+")
    private val partitionName = Regex("[a-z][a-z0-9_]*")
    private val mode = Regex("[0-7]{4}")
    private val hex = Regex("(?:[0-9a-f]{2})+")
    private val context = Regex("[A-Za-z0-9_]+:[A-Za-z0-9_]+:[A-Za-z0-9_]+:[A-Za-z0-9_.,:-]+")
    private const val DIRECTORY = "directory"

    /** The pair and its layout identity come from one resolved layout and cannot be mixed up. */
    fun subject(layout: AppLayout, baseArtifactSha256: String, partition: String, imageSha256: String) = Subject(
        layout.declaration.profile.id, layout.declaration.stock,
        PrepackTreeAudit.Binding(layout.identity, baseArtifactSha256, partition), imageSha256,
    )

    fun compare(reference: Reference, readback: Readback): Report {
        val subject = reference.subject
        val gaps = mutableListOf<Gap>()
        val want = Intake(Side.REFERENCE, gaps)
        val packed = reference.metadata.binding
        if (PrepackTreeAudit.Binding(packed.layoutId, packed.baseArtifactSha256, packed.partition) != subject.binding) {
            want.gap(Issue.BINDING)
        }
        val evidence = mutableMapOf<String, ImageMetadataWriter.VerifiedNode>()
        for (node in reference.metadata.nodes) {
            if (evidence.put(node.relativePath, node) != null) want.gap(Issue.DUPLICATE, node.relativePath.takeIf(::pathKey))
        }
        for ((path, node) in reference.entries) {
            // Evidence recorded for another kind of node says nothing about this one.
            val mask = evidence.remove(path)?.takeIf { it.kind == kind(node.payload) }?.verifiedCapabilityMask
            want.add(path, Found.Node(node.payload), node.attributes, mask?.let(::stored))
        }
        for (path in evidence.keys) want.gap(Issue.CAPABILITY, path.takeIf(::pathKey))
        want.close()

        val got = Intake(Side.READBACK, gaps)
        if (readback.imageSha256 != subject.imageSha256) got.gap(Issue.IMAGE)
        if (readback.partition != subject.binding.partition) got.gap(Issue.BINDING)
        if (readback.enumerated != readback.nodes.size) got.gap(Issue.COUNT)
        for (node in readback.nodes) got.add(node.path, node.found, node.attributes, node.capability)
        got.close()

        val differences = if (gaps.isEmpty()) differences(want.rows, got.rows) else emptyList()
        return Report(subject, readback.imageSha256, want.rows.size, gaps, differences)
    }

    private fun differences(want: Map<String, Map<Field, String>>, got: Map<String, Map<Field, String>>) = buildList {
        for (path in (want.keys + got.keys).sorted()) {
            val expected = want[path]
            val actual = got[path]
            if (expected == null || actual == null) {
                add(Difference(path, if (actual == null) Field.MISSING else Field.EXTRA,
                    expected?.get(Field.TYPE), actual?.get(Field.TYPE)))
                continue
            }
            for (field in Field.entries) {
                if (expected[field] != actual[field]) add(Difference(path, field, expected[field], actual[field]))
            }
        }
    }

    /** Both sides pass the same completeness checks before any comparison. */
    private class Intake(private val side: Side, private val gaps: MutableList<Gap>) {
        private val seen = mutableSetOf<String>()
        val rows = mutableMapOf<String, Map<Field, String>>()

        fun gap(issue: Issue, path: String? = null) {
            gaps += Gap(side, issue, path)
        }

        fun add(path: String, found: Found?, attributes: ImageAttributes?, capability: Capability?) {
            if (!pathKey(path)) return gap(Issue.PATH)
            if (!seen.add(path)) return gap(Issue.DUPLICATE, path)
            val row = mutableMapOf<Field, String>()
            fun put(field: Field, issue: Issue, value: String?) {
                if (value == null) gap(issue, path) else row[field] = value
            }
            when (found) {
                null -> gap(Issue.CONTENT, path)
                Found.Special -> row[Field.TYPE] = "special"
                is Found.Node -> when (val payload = found.payload) {
                    Payload.Directory -> row[Field.TYPE] = DIRECTORY
                    is Payload.Regular -> {
                        row[Field.TYPE] = "regular"
                        put(Field.LENGTH, Issue.CONTENT, payload.length.takeIf { it >= 0 }?.toString())
                        put(Field.SHA256, Issue.CONTENT, payload.sha256.takeIf(sha::matches))
                    }
                    is Payload.Symlink -> {
                        row[Field.TYPE] = "symlink"
                        put(Field.LINK_TARGET, Issue.CONTENT, payload.target.takeIf(::text))
                    }
                }
            }
            put(Field.MODE, Issue.MODE, attributes?.mode?.takeIf(mode::matches))
            put(Field.UID, Issue.UID, attributes?.uid?.takeIf { it >= 0 }?.toString())
            put(Field.GID, Issue.GID, attributes?.gid?.takeIf { it >= 0 }?.toString())
            // An odd label in the image is a finding; an unresolved one in the reference is a gap.
            put(Field.SELINUX, Issue.SELINUX, attributes?.label?.takeIf {
                if (side == Side.REFERENCE) context.matches(it) else text(it)
            })
            put(Field.CAPABILITY, Issue.CAPABILITY, when (capability) {
                null -> null
                Capability.Absent -> "absent"
                is Capability.Raw -> capability.hex.takeIf(hex::matches)
            })
            rows[path] = row
        }

        // The empty key is the partition root. Directories, including empty ones, are explicit.
        fun close() {
            if (gaps.any { it.side == side }) return
            if (rows.size < 2 || rows[""]?.get(Field.TYPE) != DIRECTORY) return gap(Issue.TREE)
            for (path in rows.keys) {
                if (path.isNotEmpty() && rows[path.substringBeforeLast('/', "")]?.get(Field.TYPE) != DIRECTORY) {
                    gap(Issue.TREE, path)
                }
            }
        }
    }

    private fun text(value: String): Boolean = value.isNotEmpty() &&
        value.none { Character.isISOControl(it) || it == '\uFFFD' } && Charsets.UTF_8.newEncoder().canEncode(value)

    private fun pathKey(value: String): Boolean = value.isEmpty() ||
        (text(value) && value.split('/').none { it.isEmpty() || it == "." || it == ".." })

    private fun kind(payload: Payload): ImageMetadataWriter.Kind = when (payload) {
        Payload.Directory -> ImageMetadataWriter.Kind.DIRECTORY
        is Payload.Regular -> ImageMetadataWriter.Kind.REGULAR
        is Payload.Symlink -> ImageMetadataWriter.Kind.SYMLINK
    }

    // Linux vfs_cap_data revision 2 with the effective flag: magic, then permitted and inheritable
    // words for the low and the high half, little-endian. A zero mask is stored as no xattr at all.
    private fun stored(mask: ULong): Capability {
        if (mask == 0uL) return Capability.Absent
        val value = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x02000001).putInt(mask.toInt()).putInt(0).putInt((mask shr 32).toInt()).putInt(0)
        return Capability.Raw(HexFormat.of().formatHex(value.array()))
    }
}
