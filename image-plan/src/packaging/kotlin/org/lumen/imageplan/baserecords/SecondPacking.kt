// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.baserecords

import java.util.Arrays
import org.lumen.imageplan.baserecords.BaseIssue.*
import org.lumen.imageplan.ext4reader.Ext4Census
import org.lumen.imageplan.ext4reader.Ext4Fields
import org.lumen.imageplan.largeio.LargeFile

/** What the comparison of the bytes found: [bytes] different ones in [fields] fields of a time, and [tail] bytes of the base behind the file system. */
internal class PackingFacts(val bytes: Long, val fields: Int, val tail: Long)

/**
 * The same staged tree packed once more with the tools of the same build. Android keeps no list of the modes, owners, labels and
 * capabilities that its packer gave, so a packing that is made apart from the image is the record of them: it takes them from the
 * tree, the tables in the tools and the labels, and never from the image.
 *
 * An image does not say who packed it, so BasePacking runs the tools itself. That the result is no copy of the base is checked here
 * once more: the file system and every node in it have another creation time.
 *
 * Both images have to have the same nodes, and every byte that differs has to belong to a time. So nothing that the reader of the
 * nodes does not know stays unseen.
 */
internal object SecondPacking {
    private const val BLOCK = 4096
    private const val SUPER = 1024
    private const val FOOTER = 64
    private const val CREATED = 144
    /** Mount, write, check and creation. */
    private val superTimes = setOf(0x2c, 0x30, 0x40, 0x108)
    /** Access, change and modification, their finer parts, and the creation with its own. */
    private val inodeTimes = setOf(8, 12, 16, 132, 136, 140, CREATED, 148)

    fun compare(base: LargeFile, seen: Ext4Census, second: LargeFile, again: Ext4Census): PackingFacts {
        for ((one, two) in seen.nodes.zip(again.nodes)) demand(one.copy(inode = 0) == two.copy(inode = 0), PACKING_NODE, "the second packing has another node", minOf(one.path, two.path))
        demand(seen.nodes.size == again.nodes.size, PACKING_NODE, "the second packing has another number of nodes")
        demand(seen.bytes == again.bytes && again.bytes == second.size, PACKING_FORM, "the second packing has another length")
        val tail = base.size - seen.bytes
        if (tail != 0L) {
            // Android puts its hash tree behind the file system. The last 64 bytes say how long the file system was.
            demand(tail >= FOOTER, IMAGE_TAIL, "something is behind the file system")
            val foot = base.bytes(base.size - FOOTER, FOOTER)
            val length = (12 until 20).fold(0L) { all, i -> all shl 8 or (foot[i].toLong() and 0xff) }
            demand(String(foot, 0, 4, Charsets.ISO_8859_1) == "AVBf" && length == seen.bytes, IMAGE_TAIL, "what is behind the file system is no hash tree of it")
        }

        val sb = Ext4Fields(base.bytes(SUPER.toLong(), SUPER))
        val other = Ext4Fields(second.bytes(SUPER.toLong(), SUPER))
        demand(sb.u32(0x108) != other.u32(0x108), PACKING_SAME, "the second packing was made at the same time as the image, so it is a copy of it")
        // With checksums in every structure a time would change more than itself.
        demand(sb.u32(0x64) and 0x400 == 0L, PACKING_FORM, "the image has checksums over its times")
        val perGroup = sb.u32(0x20)
        val inodes = sb.u32(0x28)
        val inode = sb.u16(0x58)
        val descriptor = if (sb.u32(0x60) and 0x80 != 0L) sb.u16(0xfe) else 32
        val blocks = seen.bytes / BLOCK
        val groups = ((blocks + perGroup - 1) / perGroup).toInt()
        val places = (0 until groups).map { Ext4Fields(base.bytes(BLOCK + it.toLong() * descriptor, descriptor)).u32(8) }
        val tables = places.sorted()
        for (node in seen.nodes) {
            val index = node.inode - 1
            // Both packings have the same tables, or a byte below differs that is no time.
            val created = places[(index / inodes).toInt()] * BLOCK + index % inodes * inode + CREATED
            demand(!base.bytes(created, 4).contentEquals(second.bytes(created, 4)), PACKING_SAME, "a node of the second packing was made at the same time as in the image, so it is a copy of it", node.path)
        }
        val length = inodes * inode / BLOCK
        val copies = (0 until groups).filter { it < 2 || listOf(3, 5, 7).any { root -> generateSequence(root) { it * root }.takeWhile { power -> power <= groups }.contains(it) } }
            .map { it * perGroup }.toSet()
        val fields = mutableSetOf<Long>()
        var count = 0L

        fun time(block: Long, at: Int): Boolean {
            if (block in copies) {
                val field = at - if (block == 0L) SUPER else 0
                if (field in 0 until SUPER) return field / 4 * 4 in superTimes
            }
            val index = tables.binarySearch(block).let { if (it >= 0) it else -it - 2 }
            if (index < 0 || block >= tables[index] + length) return false
            return ((block - tables[index]) * BLOCK + at).rem(inode).toInt() / 4 * 4 in inodeTimes
        }
        for (block in 0 until blocks step WINDOW) {
            val size = minOf(WINDOW, blocks - block).toInt() * BLOCK
            val one = base.bytes(block * BLOCK, size)
            val two = second.bytes(block * BLOCK, size)
            var at = 0
            while (true) {
                val step = Arrays.mismatch(one, at, size, two, at, size)
                if (step < 0) break
                at += step
                val place = block * BLOCK + at
                demand(time(place / BLOCK, (place % BLOCK).toInt()), PACKING_BYTES, "byte $place differs and is no time")
                fields += place / 4
                count++
                at++
            }
        }
        base.requireUnchanged()
        second.requireUnchanged()
        return PackingFacts(count, fields.size, tail)
    }

    private const val WINDOW = 16L
}
