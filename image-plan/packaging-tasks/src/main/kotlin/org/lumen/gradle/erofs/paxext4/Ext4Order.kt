// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.channels.FileChannel
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.util.UUID
import org.lumen.imageplan.systemlayer.LAYER_EXT4_RESERVE
import org.lumen.imageplan.systemlayer.LAYER_LEAST_GROUP
import org.lumen.imageplan.systemlayer.layerLeastFree
import org.lumen.imageplan.systemlayer.layerReserveFits
import org.lumen.imageplan.systemlayer.layerUuid5

/**
 * Everything that decides about an image beside its nodes. [reserve] is the free room in bytes that the image keeps for whoever
 * mounts it writable, 64 MiB for a generic system image of the Android build. The image is no longer than its content needs.
 */
internal data class Ext4Order(val epochSeconds: Long, val uuid: String, val hashSeed: String, val reserve: Long) {
    init {
        require(epochSeconds in 1L..0x7fffffffL) { "Invalid fixed ext4 time in seconds" } // later ones need more than the 32 bits of an old kernel
        for (id in listOf(uuid, hashSeed)) require(UUID_TEXT.matches(id)) { "Expected canonical lowercase UUID" }
        require(uuid != hashSeed) { "One UUID for the image and for its hashes" }
        require(layerReserveFits(reserve)) { "Invalid reserve of $reserve bytes" }
    }

    /** The command of the Android build, with every value that it leaves to a default said aloud. */
    fun mke2fsArguments(tree: String, image: String, size: Ext4Size): List<String> = listOf(
        "-q", "-t", "ext4", "-b", "$BLOCK", "-I", "$INODE", "-m", "0", "-N", "${size.inodes}",
        "-O", "^has_journal,^resize_inode,^metadata_csum,^64bit,^flex_bg", // no newer feature of the host tool, the kernels are old
        "-L", LABEL, "-M", LABEL, "-U", uuid, "-E", "hash_seed=$hashSeed,root_owner=0:0,lazy_itable_init=0,nodiscard",
        "-d", tree, image, "${size.blocks}",
    )

    companion object {
        const val BLOCK = 4096
        const val INODE = 256
        /** Volume name and last place of the mount. A system image is the root of the device. */
        const val LABEL = "/"
        const val SYSTEM_RESERVE = LAYER_EXT4_RESERVE
        private val UUID_TEXT = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val URL_SPACE = UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8")

        /**
         * UUID and hash seed as build_image derives them for a system image: from the fingerprint that its property file names. The Android
         * build gave it ro.system.build.fingerprint for the base. The images of the Play 6 were made with a property file that has none, [fingerprint]
         * is null then, and all of them have the same two values. models.tsv has them.
         */
        fun ofFingerprint(fingerprint: String?): Pair<String, String> {
            require(fingerprint == null || fingerprint.isNotEmpty() && fingerprint.all { it in '!'..'~' }) { "Invalid fingerprint" }
            return named("$LABEL-${fingerprint.orEmpty()}") to named("hash_seed-$LABEL-${fingerprint.orEmpty()}")
        }

        /** The free blocks that an image with this [reserve] has at least. A last group that is left out comes off it, see Ext4Writer. */
        fun leastFree(reserve: Long): Long = layerLeastFree(reserve)

        private fun named(name: String): String = layerUuid5(URL_SPACE, name)
    }
}

/** Room of a file system: blocks of 4 KiB and inodes. */
internal data class Ext4Size(val blocks: Long, val inodes: Long) {
    companion object {
        /** No group is too small for mke2fs from here on: a table of 512 blocks is the largest, then two bitmaps, the copies and 50 blocks. */
        const val LEAST_GROUP = LAYER_LEAST_GROUP

        /**
         * For the first of two passes. It only has to be enough: every file begins a block, a directory rarely needs more than two,
         * and a second block can hold the attributes of a node. The second pass goes by what the first one used.
         */
        fun estimate(nodes: List<Ext4Item>, reserve: Long): Ext4Size {
            val data = nodes.sumOf { (it.size + Ext4Order.BLOCK - 1) / Ext4Order.BLOCK + 2 }
            val inodes = nodes.size + maxOf(12L, nodes.size * 6L / 100)
            return Ext4Size(data + data / 50 + inodes / 8 + 64 + reserve / Ext4Order.BLOCK, inodes)
        }

        /** The rule of the Android build: what is used and the reserve, and for the inodes two thousandths more, at least one. */
        fun fitted(used: Ext4Used, reserve: Long): Ext4Size {
            val blocks = used.blocks - used.freeBlocks + reserve / Ext4Order.BLOCK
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
                while (sb.hasRemaining()) check(file.read(sb, 1024L + sb.position()) > 0) { "The first pass wrote no file system" }
            }
            check(sb.getShort(0x38) == 0xef53.toShort() && sb.getInt(0x18) == 2) { "The first pass wrote no file system with 4 KiB blocks" }
            fun word(at: Int) = sb.getInt(at).toLong() and 0xffffffffL
            return Ext4Used(word(4), word(0xc), word(0), word(0x10)).also {
                check(it.freeBlocks < it.blocks && it.freeInodes < it.inodes) { "The first pass counts more free than there is" }
            }
        }
    }
}
