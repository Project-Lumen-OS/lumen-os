// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import org.lumen.imageplan.paxreader.PaxReaderSource

/** The same for an image with ext4, as our packer makes them: extents, and blocks of 4 KiB. A structure that no image of ours has is refused with an [IllegalArgumentException]. */
internal class Ext4Lookup(private val raw: PaxReaderSource) : FarFiles {
    private class Inode(val mode: Int, val size: Long, val flags: Long, val map: ByteBuffer)

    private val head = field(SUPER, 1024)
    private val perGroup = head.getInt(0x28)
    private val inodeSize = head.getShort(0x58).toInt()
    /** Descriptors with 64 bits are longer, and say how long. */
    private val descriptor = if (head.getInt(0x60) and WIDE != 0) head.getShort(0xfe).toInt() else 32

    init { require(isOne(raw) && 1024 shl head.getInt(0x18) == BLOCK && perGroup > 0 && inodeSize >= 128 && descriptor >= 32) { "no ext4 with blocks of $BLOCK bytes" } }

    private fun field(at: Long, size: Int): ByteBuffer = bytes(at, size).let { ByteBuffer.wrap(it).order(LITTLE_ENDIAN) }
    private fun bytes(at: Long, size: Int): ByteArray { require(at >= 0 && at + size <= raw.size) { "$at+$size is not in the image" }; return raw.bytes(at, size) }

    private fun inode(number: Int): Inode {
        require(number > 0) { "a damaged folder" }
        val group = field(BLOCK + ((number - 1) / perGroup).toLong() * descriptor, descriptor)
        val table = (group.getInt(8).toLong() and WORD) or (if (descriptor >= 64) group.getInt(0x28).toLong() shl 32 else 0)
        val said = field(table * BLOCK + ((number - 1) % perGroup).toLong() * inodeSize, 128)
        return Inode(said.getShort(0).toInt() and 0xffff, (said.getInt(4).toLong() and WORD) or (said.getInt(0x6c).toLong() shl 32), said.getInt(0x20).toLong() and WORD, said.slice(0x28, 60).order(LITTLE_ENDIAN))
    }

    private fun content(inode: Inode): ByteArray {
        require(inode.size <= LIMIT) { "a file of ${inode.size} bytes" }
        require(inode.flags and EXTENTS != 0L) { "a file without extents" }
        val all = ByteArray(inode.size.toInt())
        pour(inode.map, all, 0)
        return all
    }

    /** A node of the tree of extents. What no extent names is a hole. */
    private fun pour(node: ByteBuffer, all: ByteArray, level: Int) {
        require((node.getShort(0).toInt() and 0xffff) == MAGIC && level <= 5) { "a damaged extent" }
        val leaf = node.getShort(6).toInt() == 0
        for (n in 1..node.getShort(2)) {
            val at = n * 12
            if (!leaf) { pour(field(((node.getInt(at + 4).toLong() and WORD) or (node.getShort(at + 8).toLong() and 0xffff shl 32)) * BLOCK, BLOCK), all, level + 1); continue }
            val (first, count) = (node.getInt(at).toLong() and WORD) to (node.getShort(at + 4).toInt() and 0xffff)
            if (count > WRITTEN) continue
            val from = (node.getInt(at + 8).toLong() and WORD) or (node.getShort(at + 6).toLong() and 0xffff shl 32)
            val start = first * BLOCK
            if (start < all.size) bytes(from * BLOCK, minOf(count.toLong() * BLOCK, all.size - start).toInt()).copyInto(all, start.toInt())
        }
    }

    private fun find(path: String): Inode? = path.split('/').fold(inode(ROOT) as Inode?) { folder, name -> folder?.takeIf { it.mode and TYPE == DIRECTORY }?.let { child(it, name) }?.let(::inode) }

    private fun child(folder: Inode, name: String): Int? {
        val all = ByteBuffer.wrap(content(folder)).order(LITTLE_ENDIAN)
        var at = 0
        while (at + 8 <= all.limit()) {
            val (number, length, letters) = Triple(all.getInt(at), all.getShort(at + 4).toInt() and 0xffff, all.get(at + 6).toInt() and 0xff)
            require(length >= 8 && at + length <= all.limit()) { "a damaged folder" }
            if (number != 0 && letters == name.length && ByteArray(letters).also { all.get(at + 8, it) }.decodeToString() == name) return number
            at += length
        }
        return null
    }

    override fun has(path: String): Boolean = find(path) != null
    override fun text(path: String): String? = find(path)?.takeIf { it.mode and TYPE == FILE }?.let { content(it).decodeToString() }

    companion object {
        /** Whether [image] has the mark of ext4. */
        fun isOne(image: PaxReaderSource): Boolean = image.size > 2048 && image.bytes(SUPER + 0x38, 2).let { it[0] == 0x53.toByte() && it[1] == 0xef.toByte() }

        private const val SUPER = 1024L
        private const val BLOCK = 4096
        private const val ROOT = 2
        private const val WORD = 0xffffffffL
        private const val WIDE = 0x80
        private const val EXTENTS = 0x80000L
        private const val MAGIC = 0xf30a
        /** A longer extent is reserved and was never written. */
        private const val WRITTEN = 32768
        private const val TYPE = 0xf000
        private const val DIRECTORY = 0x4000
        private const val FILE = 0x8000
        private const val LIMIT = 1L shl 20
    }
}
