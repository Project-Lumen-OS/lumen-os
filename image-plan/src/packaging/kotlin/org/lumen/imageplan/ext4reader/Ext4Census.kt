// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.ext4reader

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Arrays
import java.util.HexFormat
import java.util.UUID
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest
import org.lumen.imageplan.ext4reader.Ext4Reason.CENSUS
import org.lumen.imageplan.inputreceipt.InputSubject
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.inputreceipt.InventoryRecord
import org.lumen.imageplan.linkread.LinkTarget
import org.lumen.imageplan.packread.PackReadCompare.Capability

/**
 * One name as the image states it. [node] has the form of an inventory entry. Nodes with the same [inode] are names of
 * one file, and [names] is how many there are; a directory has one.
 */
internal data class Ext4Node(val path: String, val node: Node, val capability: Capability, val inode: Long, val names: Int)

/**
 * What one finished image contains. It repeats that image and says nothing about its source or about a permission,
 * so its [origin] is a constant and no parameter. [bytes] is the length of the file system, which may be shorter than
 * the image; what lies behind it is not read.
 */
internal data class Ext4Census(val imageSha256: String, val imageBytes: Long, val uuid: UUID, val bytes: Long, val nodes: List<Ext4Node>) {
    val origin get() = InventoryOrigin.READ_FROM_IMAGE

    init {
        demand(sha256.matches(imageSha256) && bytes in 1..imageBytes, CENSUS) { "image" }
        demand(nodes.isNotEmpty() && nodes.first().run { path.isEmpty() && node.payload == Payload.Directory }, CENSUS) { "root" }
        val directories = mutableSetOf("")
        for ((before, next) in nodes.zipWithNext()) {
            // Sorted, so every directory comes before its contents and no path comes twice.
            demand(before.path < next.path, CENSUS) { "order of ${next.path}" }
            val name = next.path.substringAfterLast('/')
            demand(next.path.all { it in ' '..'~' } && !next.path.startsWith('/') && name.isNotEmpty() && name != "." && name != "..", CENSUS) { "path ${next.path}" }
            demand(next.path.substringBeforeLast('/', "") in directories, CENSUS) { "${next.path} is below no directory" }
            if (next.node.payload == Payload.Directory) directories += next.path
        }
        // Nothing here that no image can say, whoever writes the document that it was read from.
        for ((path, node, capability, inode, names) in nodes) {
            fun form(ok: Boolean, what: String) = demand(ok, CENSUS) { "$what of ${path.ifEmpty { ROOT }}" }
            val (mode, uid, gid, label) = node.attributes
            form(modeShape.matches(mode), "mode")
            form(uid != null && uid >= 0 && gid != null && gid >= 0, "owner")
            form(label == null || labelShape.matches(label), "label")
            form(inode in 1..0xffffffffL, "inode")
            form(names == 1 || names > 1 && node.payload != Payload.Directory, "names")
            form(capability == Capability.Absent || node.payload is Payload.Regular && capability is Capability.Raw && capabilityHex.matches(capability.hex), "capability")
            when (val payload = node.payload) {
                Payload.Directory -> {}
                is Payload.Regular -> form(payload.length >= 0 && sha256.matches(payload.sha256), "content")
                is Payload.Symlink -> form(payload.target.toByteArray().let {
                    runCatching { LinkTarget.read(0xa000, it.size.toLong(), listOf(ByteBuffer.wrap(it))) }.isSuccess
                }, "link target")
            }
        }
    }

    /** For a comparison with a list from elsewhere. */
    fun entries(): List<Entry> = nodes.map { Entry(it.path, it.node) }

    /** InputReceipt refuses this record for any use, because it is not independent of the image. */
    fun record(subject: InputSubject, revisionId: String): InventoryRecord {
        demand(subject.imageSha256 == imageSha256, CENSUS) { "of another image" }
        return InventoryRecord(subject, revisionId, digest(encode()), origin)
    }

    /**
     * ASCII, tab separated, LF only and sorted by path, like the documents of paxstream, but with a name of its own, so
     * neither reader takes the other one. A label that is absent is "-", a capability that is absent is "none".
     */
    fun encode(): ByteArray = ByteArrayOutputStream().also { out -> for (row in rows()) out.writeBytes(row) }.toByteArray()

    /** One after the other: all of them at once would take several times the length of the document. */
    private fun rows(): Sequence<ByteArray> = (sequenceOf(listOf(NAME, VERSION), listOf("origin", origin.name), listOf("image", imageSha256, "$imageBytes"),
        listOf("filesystem", "ext4", "$uuid", "$bytes")) + nodes.asSequence().map { (path, node, capability, inode, names) ->
        val payload = node.payload
        val a = node.attributes
        listOf("node", path.ifEmpty { ROOT }, kind(payload), a.mode, "${a.uid}", "${a.gid}", a.label ?: ABSENT, text(capability), "$inode") +
            when (payload) {
                Payload.Directory -> listOf(ABSENT, ABSENT, ABSENT)
                is Payload.Regular -> listOf("$names", "${payload.length}", payload.sha256)
                is Payload.Symlink -> listOf("$names", "${payload.target.toByteArray().size}", LINK + payload.target)
            }
    } + sequenceOf(listOf("end", "${nodes.size}"))).map { it.joinToString("\t", postfix = "\n").toByteArray() }

    companion object {
        private const val NAME = "ext4-census"
        private const val VERSION = "1"
        private const val ROOT = "."
        private const val ABSENT = "-"
        private const val NONE = "none"
        private const val LINK = "->"
        private val sha256 = Regex("[0-9a-f]{64}")
        private val modeShape = Regex("[0-7]{4}")
        /** Revision 2, with or without the effective bit. */
        private val capabilityHex = Regex("0[01]000002[0-9a-f]{32}")

        private fun kind(payload: Payload) = when (payload) {
            Payload.Directory -> "directory"
            is Payload.Regular -> "regular"
            is Payload.Symlink -> "symlink"
        }

        /** The permitted set for the eye and all stored bytes for a comparison. */
        private fun text(capability: Capability) = when (capability) {
            Capability.Absent -> NONE
            is Capability.Raw -> Ext4Fields(HexFormat.of().parseHex(capability.hex)).run {
                "0x${(u32(4) or (u32(12) shl 32)).toULong().toString(16)}:${capability.hex}"
            }
        }

        /**
         * Accepts exactly what [encode] writes: the result is encoded again and compared. Rows with one inode are names of one
         * file, so they agree in all but the path, and none of them claims more names than there are rows.
         */
        fun decode(document: ByteArray): Ext4Census {
            fun <T : Any> part(value: T?, what: String): T = value ?: throw Ext4Refusal(CENSUS, what)
            // Only the row in hand becomes text, for the reason given at rows.
            val ends = document.indices.filter { document[it] == '\n'.code.toByte() } + document.size
            fun row(index: Int, name: String, size: Int): List<String> {
                val cells = ends.getOrNull(index)?.let { end ->
                    val start = if (index == 0) 0 else ends[index - 1] + 1
                    String(document, start, end - start, Charsets.UTF_8).split("\t")
                }
                return part(cells?.takeIf { it.size == size && it[0] == name }, "$name row")
            }
            row(0, NAME, 2)
            val origin = row(1, "origin", 2)[1]
            demand(origin == InventoryOrigin.READ_FROM_IMAGE.name, CENSUS) { "origin $origin" }
            val image = row(2, "image", 3)
            val system = row(3, "filesystem", 4)
            val nodes = (4 until ends.size - 2).map { index ->
                val r = row(index, "node", 12)
                val payload = when (r[2]) {
                    "directory" -> Payload.Directory
                    "regular" -> Payload.Regular(part(r[10].toLongOrNull(), "size"), part(r[11].takeIf(sha256::matches), "digest"))
                    else -> Payload.Symlink(r[11].removePrefix(LINK))
                }
                val capability = if (r[7] == NONE) Capability.Absent else Capability.Raw(part(r[7].substringAfter(':').takeIf(capabilityHex::matches), "capability"))
                Ext4Node(if (r[1] == ROOT) "" else r[1], Node(payload, ImageAttributes(r[3], part(r[4].toIntOrNull(), "owner"), part(r[5].toIntOrNull(), "group"),
                    r[6].takeIf { it != ABSENT })), capability, part(r[8].toLongOrNull(), "inode"), if (payload == Payload.Directory) 1 else part(r[9].toIntOrNull(), "names"))
            }
            val uuid = part(runCatching { UUID.fromString(system[2]) }.getOrNull(), "uuid")
            val census = Ext4Census(image[1], part(image[2].toLongOrNull(), "image length"), uuid, part(system[3].toLongOrNull(), "length"), nodes)
            for ((inode, same) in nodes.groupBy { it.inode }) {
                val (_, node, capability, _, names) = same.first()
                demand(same.all { it.node == node && it.capability == capability && it.names == names } && names <= same.size &&
                    (same.size == 1 || node.payload != Payload.Directory), CENSUS) { "rows of inode $inode" }
            }
            var at = 0
            val equal = census.rows().all { row -> Arrays.equals(row, 0, row.size, document, at, minOf(at + row.size, document.size)).also { at += row.size } }
            demand(equal && at == document.size, CENSUS) { "not in the form of this version" }
            return census
        }
    }
}
