// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.ext4reader

import java.util.UUID
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.Node
import org.lumen.imageplan.Payload
import org.lumen.imageplan.ext4reader.Ext4Reason.*

/**
 * One name as the image states it. [capability] are the stored bytes in hex, null without any. Nodes with the same [inode] are names of
 * one file, and [names] is how many there are; a directory has one.
 */
internal data class Ext4Node(val path: String, val node: Node, val capability: String?, val inode: Long, val names: Int)

/**
 * What one finished image contains. It repeats that image and says nothing about its source or about a permission. [bytes] is the length of the file system, which may be shorter than
 * the image; what lies behind it is not read. As a document it has one row for each node, sorted by path: ASCII, cells apart by a tab, `-` for a label and `none` for a capability that is not there.
 */
internal class Ext4Census(val imageSha256: String, val imageBytes: Long, val uuid: UUID, val bytes: Long, val nodes: List<Ext4Node>) {
    fun encode(): ByteArray = (listOf(listOf(NAME, VERSION), listOf("origin", "READ_FROM_IMAGE"), listOf("image", imageSha256, "$imageBytes"), listOf("filesystem", "ext4", "$uuid", "$bytes")) +
        nodes.map(::cells) + listOf(listOf("end", "${nodes.size}"))).joinToString("") { it.joinToString("\t", postfix = "\n") }.encodeToByteArray()

    private fun cells(of: Ext4Node): List<String> {
        val (mode, uid, gid, label) = of.node.attributes
        val (kind, content) = when (val payload = of.node.payload) {
            Payload.Directory -> "directory" to listOf(ABSENT, ABSENT, ABSENT)
            is Payload.Regular -> "regular" to listOf("${of.names}", "${payload.length}", payload.sha256)
            is Payload.Symlink -> "symlink" to listOf("${of.names}", "${payload.target.encodeToByteArray().size}", LINK + payload.target)
        }
        return listOf("node", of.path.ifEmpty { ROOT }, kind, mode, "$uid", "$gid", label ?: ABSENT, of.capability?.let { "0x${permitted(it)}:$it" } ?: NONE, "${of.inode}") + content
    }

    companion object {
        private const val NAME = "ext4-census"
        private const val VERSION = "1"
        private const val ROOT = "."
        private const val ABSENT = "-"
        private const val NONE = "none"
        private const val LINK = "->"

        /** For the eye alone. The stored bytes stand behind it. */
        private fun permitted(hex: String) = Ext4Fields(java.util.HexFormat.of().parseHex(hex)).run { (u32(4) or (u32(12) shl 32)).toULong().toString(16) }

        /** Only a document as [encode] writes it. Whoever takes a node of it compares it with the records of the base. */
        fun decode(document: ByteArray): Ext4Census = try {
            val rows = document.decodeToString().removeSuffix("\n").split('\n').map { it.split('\t') }
            val (_, _, image, system) = rows
            Ext4Census(image[1], image[2].toLong(), UUID.fromString(system[2]), system[3].toLong(), rows.subList(4, rows.size - 1).map(::node)).also { require(it.encode().contentEquals(document)) { "another form or a part of it" } }
        } catch (broken: IllegalArgumentException) { throw Ext4Refusal(CENSUS, "${broken.message}") } catch (broken: IndexOutOfBoundsException) { throw Ext4Refusal(CENSUS, "${broken.message}") }

        private fun node(row: List<String>): Ext4Node {
            val payload = when (row[2]) {
                "directory" -> Payload.Directory
                "regular" -> Payload.Regular(row[10].toLong(), row[11])
                else -> Payload.Symlink(row[11].removePrefix(LINK))
            }
            return Ext4Node(if (row[1] == ROOT) "" else row[1], Node(payload, ImageAttributes(row[3], row[4].toInt(), row[5].toInt(), row[6].takeIf { it != ABSENT })),
                row[7].takeIf { it != NONE }?.substringAfter(':'), row[8].toLong(), if (payload == Payload.Directory) 1 else row[9].toInt())
        }
    }
}
