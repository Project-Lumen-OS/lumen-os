// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxpack

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.util.zip.CRC32C

/**
 * Gives every link that Linux 5.15 cannot read a block of its own, and returns their number.
 *
 * erofs_fill_symlink of that kernel looks for the target of an inline link only in the block in which the inode ends, and
 * refuses the link with EFSCORRUPTED if attributes and target do not fit there. mkfs.erofs 1.9 keeps a target in one block,
 * but not always in that one, no option prevents it, and fsck.erofs accepts the result. A device with 5.15.167 did not start
 * with four such links. In the plain layout the kernel reads a target like the data of a file, whatever its version is.
 *
 * Changed are only the layout and address of these inodes, the old place of their targets, which becomes zero, the blocks at
 * the end, the number of blocks and the checksum. Everything else is what the packer wrote. An image of another kind and a
 * target that is itself cut stay as they are, because the packer does not write them. fsck.erofs and the separate reader, which
 * shares no code with this, decide afterwards whether the image is right. An inode that is to be changed has to be sound before,
 * so that no damage is written over. [most] is the bound of the profile: a longer image is not read, and refused behind this.
 */
internal fun moveLinks(image: Path, most: Long): Int = if (Files.size(image) > most) 0 else FileChannel.open(image, READ, WRITE).use { ErofsLinks(it).move() }

/**
 * Clears what mkfs.erofs 1.9 now and then leaves between an inode and the next 32 byte slot, and between the attributes of a
 * compressed file and its index, which begins at a multiple of 8: a few bytes of its own memory, such as a part of another label.
 * For a compressed file the inode ends with this index, so it is cleared before and behind it. No kernel reads these bytes, but they
 * say nothing about the tree and nobody promises that they are always the same. Returns the number of cleared places. The separate
 * reader works out for itself where an index ends and refuses every byte that belongs to nothing. The bounds and the images that stay
 * as they are are those of [moveLinks].
 */
internal fun clearPadding(image: Path, most: Long): Int = if (Files.size(image) > most) 0 else FileChannel.open(image, READ, WRITE).use { ErofsLinks(it).clear() }

private class ErofsLinks(private val file: FileChannel) {
    /** [end] is where the inode ends, and its attributes and inline data follow. */
    private class Node(val at: Long, val format: Int, val kind: Int, val end: Long, val attributes: Int, val size: Long, val address: Long) {
        val layout = format shr 1 and 7
        val tail = end + attributes
    }

    private val length = file.size()
    private val head = bytes(0, BLOCK)
    private val blocks = head.getInt(SUPER + 36).toLong() and 0xffffffffL
    private var entries = 0L
    private val metadata = (head.getInt(SUPER + 40).toLong() and 0xffffffffL) * BLOCK

    private fun sound(ok: Boolean, what: String) = check(ok) { "The links of this image cannot be moved: $what" }

    private fun bytes(at: Long, size: Int): ByteBuffer {
        sound(at >= 0 && size >= 0 && at + size <= length, "$size bytes at $at of $length")
        val buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        while (buffer.hasRemaining()) sound(file.read(buffer, at + buffer.position()) > 0, "the image became shorter")
        return buffer.flip()
    }

    private fun write(at: Long, buffer: ByteBuffer) {
        var next = at
        while (buffer.hasRemaining()) next += file.write(buffer, next)
    }

    private fun node(nid: Long): Node {
        sound(nid in 0..length / 32, "inode number $nid")
        val at = metadata + nid * 32
        val short = bytes(at, 32)
        val format = short.getShort(0).toInt() and 0xffff
        val long = format and 1 == 1
        val slots = short.getShort(2).toInt() and 0xffff
        val size = if (long) short.getLong(8) else short.getInt(8).toLong() and 0xffffffffL
        return Node(at, format, short.getShort(4).toInt() shr 12 and 0xf, at + if (long) 64 else 32, if (slots == 0) 0 else 8 + slots * 4, size, short.getInt(16).toLong() and 0xffffffffL)
    }

    private fun children(node: Node): List<Long> {
        sound(node.size > 0 && (node.layout == PLAIN || node.layout == INLINE), "directory of ${node.size} bytes in layout ${node.layout}")
        entries += node.size
        sound(entries in 1..MOST_ENTRIES, "directories of more than $MOST_ENTRIES bytes")
        val rest = if (node.layout == INLINE) ((node.size - 1) % BLOCK + 1).toInt() else 0
        val whole = (node.size - rest).toInt()
        val data = ByteBuffer.allocate(node.size.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        if (whole > 0) data.put(bytes(node.address * BLOCK, whole))
        if (rest > 0) data.put(bytes(node.tail, rest))
        val found = mutableListOf<Long>()
        for (start in 0 until data.capacity() step BLOCK) {
            val end = minOf(start + BLOCK, data.capacity())
            sound(end - start >= ENTRY, "directory block of ${end - start} bytes")
            fun name(entry: Int) = data.getShort(start + entry * ENTRY + 8).toInt() and 0xffff
            val count = name(0) / ENTRY
            sound(count > 0 && name(0) % ENTRY == 0 && count * ENTRY <= end - start, "directory entries")
            for (entry in 0 until count) {
                val from = start + name(entry)
                val to = if (entry + 1 < count) start + name(entry + 1) else end
                sound(from in start until to && to <= end, "directory entry")
                val text = String(data.array(), from, to - from, Charsets.ISO_8859_1).substringBefore('\u0000')
                if (text != "." && text != "..") found += data.getLong(start + entry * ENTRY)
            }
        }
        return found
    }

    /** The rule of the kernel, with its own arithmetic: an inode that goes over the end of a block is counted in the next one. */
    private fun refused(node: Node): Boolean {
        if (node.kind != LINK || node.layout != INLINE || node.size >= BLOCK) return false
        val end = (node.end - 1) % BLOCK + 1
        return end + node.attributes + node.size > BLOCK && node.tail % BLOCK + node.size <= BLOCK
    }

    /** 4 KiB blocks, a checksum, and as the only incompatible features LZ4 and its clusters of more than one block, which change nothing about an inode, a link or the length of an index. */
    private fun known() = head.getInt(SUPER) == MAGIC && head.get(SUPER + 12).toInt() == 12 && head.getInt(SUPER + 8) and 1 == 1 && head.getInt(SUPER + 80) in setOf(1, 3) &&
        blocks * BLOCK == length && checksum() == head.getInt(SUPER + 4)

    private fun walk(visit: (Node) -> Unit) {
        val inodes = head.getLong(SUPER + 16)
        val seen = mutableSetOf<Long>()
        val open = ArrayDeque(listOf(head.getShort(SUPER + 14).toLong() and 0xffffL))
        while (open.isNotEmpty()) {
            val nid = open.removeLast()
            sound(seen.add(nid) && seen.size <= inodes, "a node with two names")
            sound(seen.size <= MOST_NODES, "more than $MOST_NODES nodes")
            val node = node(nid)
            if (node.kind == DIRECTORY) open.addAll(children(node))
            visit(node)
        }
    }

    fun clear(): Int {
        if (!known()) return 0
        var cleared = 0
        walk { node ->
            val plain = node.layout == PLAIN || node.layout == INLINE
            sound(plain || node.layout == FULL || node.layout == COMPACT, "layout ${node.layout}")
            fun rest(stop: Long, border: Int) {
                val rest = ((stop + border - 1) / border * border - stop).toInt()
                if (rest > 0 && bytes(stop, rest).array().any { it != 0.toByte() }) {
                    write(stop, ByteBuffer.allocate(rest))
                    cleared++
                }
            }
            if (plain) rest(node.tail + if (node.layout == INLINE && node.size > 0) (node.size - 1) % BLOCK + 1 else 0, SLOT)
            else {
                rest(node.tail, INDEX)
                // The packer of the profile writes no full index. One would stay as it is.
                if (node.layout == COMPACT) rest(indexEnd(node), SLOT)
            }
        }
        // The checksum covers the first block, which may hold inodes.
        if (cleared > 0) seal(blocks)
        return cleared
    }

    /**
     * The compact index has a head of 8 bytes and one record for every 4 KiB of the file. Two of them share 8 bytes. If the head
     * allows it, 16 share 32 bytes from the first multiple of 32 on, as long as 16 are left.
     */
    private fun indexEnd(node: Node): Long {
        val start = (node.tail + INDEX - 1) / INDEX * INDEX
        val records = (node.size + BLOCK - 1) / BLOCK
        val first = start + INDEX
        val before = (SLOT - first % SLOT) % SLOT / 4
        val dense = if (bytes(start, INDEX).getShort(4).toInt() and 1 == 1 && before < records) (records - before) / 16 * 16 else 0
        return first + dense * 2 + (records - dense + 1) / 2 * 8
    }

    fun move(): Int {
        if (!known()) return 0
        val moved = mutableListOf<Node>()
        walk { if (refused(it)) moved += it.also { sound(it.format shr 4 == 0 && it.address == NO_BLOCK, "the inode of a link at ${it.at}") } }
        if (moved.isEmpty()) return 0
        for ((index, node) in moved.sortedBy { it.at }.withIndex()) {
            val block = ByteBuffer.allocate(BLOCK).put(bytes(node.tail, node.size.toInt())).clear()
            write(length + index.toLong() * BLOCK, block)
            write(node.tail, ByteBuffer.allocate(node.size.toInt()))
            write(node.at + 16, number(4).putInt((blocks + index).toInt()).flip())
            write(node.at, number(2).putShort((node.format and 1).toShort()).flip())
        }
        seal(blocks + moved.size)
        return moved.size
    }

    /** Number of blocks and checksum. The first block may hold inodes too, so it is read again. */
    private fun seal(count: Long) {
        head.put(0, bytes(0, BLOCK).array())
        head.putInt(SUPER + 36, count.toInt())
        head.putInt(SUPER + 4, checksum())
        write(0, head.duplicate().clear())
    }

    /** CRC32C of the first block from the superblock on, its own field as zero, without the last inversion of Java. */
    private fun checksum(): Int {
        val body = head.array().copyOfRange(SUPER, BLOCK).also { it.fill(0, 4, 8) }
        return CRC32C().apply { update(body) }.value.inv().toInt()
    }

    private fun number(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private companion object {
        const val BLOCK = 4096
        const val SUPER = 1024
        const val MAGIC = 0xE0F5E1E2L.toInt()
        const val ENTRY = 12
        const val SLOT = 32
        const val INDEX = 8
        const val PLAIN = 0
        const val FULL = 1
        const val INLINE = 2
        const val COMPACT = 3
        const val DIRECTORY = 0x4
        const val LINK = 0xa
        /** What an inode without whole blocks has in the place of an address. */
        const val NO_BLOCK = 0xffffffffL
        /** The bounds of the separate reader, for all directories together and for all nodes. */
        const val MOST_ENTRIES = 4L * 1024 * 1024
        const val MOST_NODES = 1 shl 16
    }
}
