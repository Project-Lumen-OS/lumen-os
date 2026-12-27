// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.channels.FileChannel
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ

internal const val BLOCK = 4096

/** Room of a file system: blocks of 4 KiB and inodes. */
internal data class Ext4Size(val blocks: Long, val inodes: Long) {
    companion object {
        /**
         * For the first of two passes, from the length of every file and 0 for each other node. It only has to be enough: every file begins a block, a directory rarely needs more than two,
         * and a second block can hold the attributes of a node. The second pass goes by what the first one used.
         */
        fun estimate(lengths: List<Long>, reserve: Long): Ext4Size {
            val data = lengths.sumOf { (it + BLOCK - 1) / BLOCK + 2 }
            val inodes = lengths.size + maxOf(12L, lengths.size * 6L / 100)
            return Ext4Size(data + data / 50 + inodes / 8 + 64 + reserve / BLOCK, inodes)
        }

        /** The rule of the Android build: what is used and the reserve, and for the inodes two thousandths more, at least one. */
        fun fitted(used: Ext4Used, reserve: Long): Ext4Size {
            val blocks = used.blocks - used.freeBlocks + reserve / BLOCK
            val inodes = used.inodes - used.freeInodes
            // Without a reserve the shorter tables of the second pass do not make up for every rounding.
            return Ext4Size(maxOf(if (reserve == 0L) blocks * 1003 / 1000 + 1 else blocks, 64), inodes + maxOf(1, inodes * 2 / 1000))
        }
    }
}

/** What the superblock counts. Read here and not from the words of a program. */
internal class Ext4Used(val blocks: Long, val freeBlocks: Long, val inodes: Long, val freeInodes: Long) {
    companion object {
        fun of(image: Path): Ext4Used {
            val sb = ByteBuffer.allocate(1024).order(LITTLE_ENDIAN)
            FileChannel.open(image, READ, NOFOLLOW_LINKS).use { file ->
                while (sb.hasRemaining()) check(file.read(sb, 1024L + sb.position()) > 0) { "BLOCKED: the first pass wrote no file system" }
            }
            check(sb.getShort(0x38) == 0xef53.toShort() && sb.getInt(0x18) == 2) { "BLOCKED: the first pass wrote no file system with 4 KiB blocks" }
            fun word(at: Int) = sb.getInt(at).toLong() and 0xffffffffL
            return Ext4Used(word(4), word(0xc), word(0), word(0x10)).also {
                check(it.freeBlocks < it.blocks && it.freeInodes < it.inodes) { "BLOCKED: the first pass counts more free than there is" }
            }
        }
    }
}
