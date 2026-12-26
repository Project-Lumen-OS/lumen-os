// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.HexFormat

/**
 * What the caller expects of an image. Nothing in the image chooses it: a compressed image is refused under
 * [UNCOMPRESSED], and one without compression under the others.
 */
enum class PaxReaderProfile(internal val packed: Boolean, internal val limits: PaxReaderLimits, internal val narrow: Boolean = false, internal val firstInode: Long = 1, /** The largest cluster in blocks, where the profile is narrow. */ internal val clusters: Int = 1) {
    /** The images of the neutral gates: 32-byte inodes, plain or inline data, one label on every inode and nothing else. */
    UNCOMPRESSED(false, PaxReaderLimits()),

    /**
     * `mkfs.erofs -b4096 -zlz4hc -E noinline_data`, also with larger clusters (-C) and with the full index
     * (legacy-compress). Inodes may have a time of their own, and an inode may have `security.capability` beside its label.
     */
    LZ4_NOINLINE(true, PaxReaderLimits(inodes = MANY_INODES, directories = MANY_ENTRIES, paths = MANY_PATHS, targets = MANY_TARGETS)),

    /**
     * Only what that command writes without further options: clusters of one block and the compact index, labels with their
     * final NUL as an archive has them, and no link that Linux 5.15 refuses. For a caller that knows the command and the kernel.
     */
    LZ4_NOINLINE_4K(true, LZ4_NOINLINE.limits, narrow = true),

    /** The same command with -C65536: clusters of up to sixteen blocks, and everything else as in [LZ4_NOINLINE_4K]. */
    LZ4_NOINLINE_64K(true, LZ4_NOINLINE.limits, narrow = true, clusters = 16),

    /** An image that went out before this build made them. The packer of that time numbered the inodes from zero. Only for a list of what is in it. */
    LZ4_PUBLISHED(true, LZ4_NOINLINE.limits, firstInode = 0),
}

/** A system image has about 45 000 nodes. The next power of two leaves room and still fits into the 256 MiB heap of the gates. */
internal const val MANY_INODES = 1 shl 16

/** 64 bytes for each of these nodes: 12 of the directory entry and 52 of its name, on average. */
internal const val MANY_ENTRIES = MANY_INODES * 64

/** 256 characters for each of these nodes. Every path is kept about five times, once for each claimed area of its node. */
internal const val MANY_PATHS = MANY_INODES * 256L

/** 64 bytes for each of these nodes, as if all of them were links. */
internal const val MANY_TARGETS = MANY_INODES * 64L

/**
 * Upper bounds for one image. They cap memory and recursion before a damaged or hostile image can use either.
 * [bytes] is the length of an image in an array, [directories] the data of all directories together, and [paths] the
 * characters of all paths together. [label] is the length of one stored label with its NUL, and equal labels are kept once.
 * [targets] are the bytes of all link targets together. By default every node may be the longest link.
 */
internal class PaxReaderLimits(
    val bytes: Int = 1 shl 20, val inodes: Int = 4096, val depth: Int = 32, val path: Int = 1024,
    val directories: Int = bytes, val paths: Long = inodes.toLong() * path, val label: Int = 256, val targets: Long = inodes.toLong() * BLOCK,
)

/**
 * `security.capability` as stored. [hex] is every byte of it, the other fields are read from the same bytes.
 * A value that grants nothing is still not the absence of the attribute.
 */
data class PaxReaderCapability(
    val hex: String, val version: Int, val effective: Boolean, val permitted: ULong, val inheritable: ULong, val rootId: Long?,
) {
    internal companion object {
        private val sizes = mapOf(1 to 12, 2 to 20, 3 to 24)

        /** Linux `vfs_cap_data`: revision and flags, then permitted and inheritable words from the low half on, then the root id. */
        fun read(path: String, value: ByteArray): PaxReaderCapability {
            fun known(ok: Boolean, what: String) = demand(ok, PaxReaderReason.CAPABILITY) { "$path capability $what" }
            known(value.size >= 4, "of ${value.size} bytes")
            val words = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
            val version = words[0] ushr 24
            known(version in sizes, "version $version")
            known(value.size == sizes[version], "of ${value.size} bytes in version $version")
            known(words[0] and 0xfffffe == 0, "with unknown flags")
            fun mask(at: Int) = (words[at].toUInt().toULong()) or (if (version == 1) 0uL else words[at + 2].toUInt().toULong() shl 32)
            return PaxReaderCapability(HexFormat.of().formatHex(value), version, words[0] and 1 == 1, mask(1), mask(2),
                if (version == 3) words[5].toLong() and 0xffffffffL else null)
        }
    }
}
