// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packimage

import java.nio.ByteBuffer
import java.nio.file.Path
import java.util.UUID
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.Node
import org.lumen.imageplan.Payload
import org.lumen.imageplan.ext4reader.BaseTree
import org.lumen.imageplan.ext4reader.Ext4Fields
import org.lumen.imageplan.ext4reader.Ext4Limits
import org.lumen.imageplan.ext4reader.Ext4Reader
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.largeio.LargeFileRange
import org.lumen.imageplan.packinputs.ImageNode
import org.lumen.imageplan.paxreader.BLOCK
import org.lumen.imageplan.paxreader.PaxReaderFile
import org.lumen.imageplan.paxreader.PaxReaderProfile
import org.lumen.imageplan.paxreader.PaxReaderSource
import org.lumen.imageplan.paxreader.PaxReaderType
import org.lumen.imageplan.paxreader.readPaxReaderImage

/**
 * What a packed image says about itself, read without the programs that packed it and without a mount: every node, and beside them what their comparison does not see. Nothing that is expected comes in
 * here, so nothing can agree with it by mistake.
 */
internal sealed class SeenImage(val sha256: String, val nodes: Map<String, ImageNode>, val uuid: String, val epoch: Long, /** Nodes with a time of their own. */ val foreignTimes: Int) {
    val files = nodes.values.count { it.node.payload is Payload.Regular }
    val capabilities = nodes.values.count { it.capability != null }
}

/** An EROFS image with LZ4. [compressed] counts its compressed files, and [long] those that are not and need more than one block. */
internal class SeenErofs private constructor(sha256: String, nodes: Map<String, ImageNode>, uuid: String, epoch: Long, foreignTimes: Int, val compressed: Int, val long: Int) : SeenImage(sha256, nodes, uuid, epoch, foreignTimes) {
    companion object {
        /** [clusters] says that the image was ordered in clusters of 64 KiB. */
        fun read(image: Path, clusters: Boolean): SeenErofs = LargeFile.open(image).use { file ->
            val seen = readPaxReaderImage(file, if (clusters) PaxReaderProfile.LZ4_NOINLINE_64K else PaxReaderProfile.LZ4_NOINLINE_4K)
            val nodes = seen.entries.associate {
                val payload = when (it.type) {
                    PaxReaderType.DIRECTORY -> Payload.Directory
                    PaxReaderType.FILE -> Payload.Regular(it.size, checkNotNull(it.sha256))
                    PaxReaderType.SYMLINK -> Payload.Symlink(checkNotNull(it.link))
                }
                it.path.removePrefix("/") to ImageNode(Node(payload, ImageAttributes(it.mode.toString(8).padStart(4, '0'), it.uid, it.gid, it.label)), it.capability?.hex)
            }
            check(nodes.size == seen.entries.size) { "BLOCKED: a path of the image is there twice" }
            val plain = seen.entries.filter { it.type == PaxReaderType.FILE && !it.compressed }
            // The digest and the nodes come from two passes, and each of them refuses a file that is no longer the one that was opened.
            SeenErofs(file.sha256(), nodes, "${seen.uuid}", seen.epoch, seen.entries.count(seen::ownTime), seen.entries.count { it.compressed }, plain.count { it.size > BLOCK })
        }
    }
}

/** An ext4 image with the fields of its superblock. Every word of [features] is a set of bits. [keptBlocks] are those for the super user. */
internal class SeenExt4 private constructor(
    sha256: String, nodes: Map<String, ImageNode>, uuid: String, epoch: Long, foreignTimes: Int, val size: Long,
    val hashSeed: String, val volume: String, val mounted: String, val features: List<String>, val blocks: Long, val freeBlocks: Long, val keptBlocks: Long,
) : SeenImage(sha256, nodes, uuid, epoch, foreignTimes) {
    companion object {
        /** Every time of an inode and its extra part: change, access, modification, creation. */
        private val TIMES = listOf(0x8 to 0x8c, 0xc to 0x84, 0x10 to 0x88, 0x90 to 0x94)
        /** The first ten inodes have a use of their own. One of them is the root, which is a node. */
        private const val RESERVED = 9

        fun read(image: Path): SeenExt4 = LargeFile.open(image).use { file ->
            val whole = listOf(LargeFileRange(0, file.size))
            val sha256 = file.sha256(whole)
            val source = PaxReaderFile(file)
            val reader = Ext4Reader(source, Ext4Limits())
            val census = BaseTree.census(reader, reader.read(), sha256, file.size)
            val sb = Ext4Fields(source.bytes(1024, 1024))
            fun text(at: Int, room: Int) = String(sb.raw, at, room, Charsets.ISO_8859_1).substringBefore('\u0000')
            val used = sb.u32(0) - sb.u32(0x10) - RESERVED
            check(used == census.nodes.size.toLong()) { "BLOCKED: the image uses $used inodes for ${census.nodes.size} nodes" }
            val seen = SeenExt4(sha256, census.nodes.associate { it.path to ImageNode(it.node, it.capability) }, "${census.uuid}", sb.u32(0x108), foreignTimes(source, sb), file.size,
                ByteBuffer.wrap(sb.raw).let { "${UUID(it.getLong(0xec), it.getLong(0xf4))}" }, text(0x78, 16), text(0x88, 64), listOf(0x5c, 0x60, 0x64).map { "0x" + sb.u32(it).toString(16) }, sb.u32(4), sb.u32(0xc), sb.u32(8))
            // The reader looks at the file more than once. All of it has to be the one that was measured first.
            file.verify(whole, sha256)
            seen
        }

        /** The inodes with another time than [sb], the superblock, says for the whole image, and one more if that has two itself. The reader has accepted the superblock, so its places are the known ones. */
        private fun foreignTimes(source: PaxReaderSource, sb: Ext4Fields): Int {
            val made = sb.u32(0x108)
            val (perGroup, size) = sb.u32(0x28) to sb.u16(0x58)
            val descriptor = if (sb.word(0x60) and 0x80 != 0) 64 else 32
            val own = if (sb.u32(0x30) == made && sb.u32(0x40) == made && sb.u32(0x2c) == 0L) 0 else 1
            return own + (0 until sb.u32(0)).count { number ->
                val group = Ext4Fields(source.bytes(BLOCK + number / perGroup * descriptor, 32))
                val inode = Ext4Fields(source.bytes(group.u32(8) * BLOCK + number % perGroup * size, size))
                // Without a name there is no node: the first ones are reserved, and later ones are free.
                inode.u16(0x1a) != 0 && (size < 256 || inode.u16(0x80) < 0x18 || TIMES.any { (time, extra) -> inode.u32(time) != made || inode.u32(extra) != 0L })
            }
        }
    }
}

/** Every path that is another node in an image than it has to be, sorted, with what it should be and what it is. */
internal fun differences(wanted: Map<String, ImageNode>, found: Map<String, ImageNode>): List<String> =
    (wanted.keys + found.keys).sorted().filter { wanted[it] != found[it] }.map { "/$it: wanted ${wanted[it]?.text ?: "nothing"}, found ${found[it]?.text ?: "nothing"}" }
