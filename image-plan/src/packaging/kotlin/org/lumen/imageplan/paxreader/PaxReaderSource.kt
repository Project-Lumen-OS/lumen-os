// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.largeio.LargeFileRange

/**
 * All that the parser asks of an image, whether it is an array or stays in a file. The parser proves that a range
 * lies inside [size] before it asks for it.
 */
internal interface PaxReaderSource {
    val size: Long

    /** A copy of one field, name, label or link target. File data goes through [sha256] or [cluster] only. */
    fun bytes(start: Long, count: Int): ByteArray

    /** A copy of the blocks of one compressed extent, at most 1 MiB. */
    fun cluster(start: Long, count: Int): ByteArray

    fun isZero(start: Long, end: Long): Boolean

    /** SHA-256 of all [ranges] joined in the given order. */
    fun sha256(ranges: List<LargeFileRange>): String
}

/** [raw] must be a copy that nobody else can change. */
internal class PaxReaderArray(private val raw: ByteArray) : PaxReaderSource {
    override val size = raw.size.toLong()

    override fun bytes(start: Long, count: Int) = raw.copyOfRange(start.toInt(), start.toInt() + count)

    override fun cluster(start: Long, count: Int) = bytes(start, count)

    override fun isZero(start: Long, end: Long) = (start.toInt() until end.toInt()).all { raw[it].toInt() == 0 }

    override fun sha256(ranges: List<LargeFileRange>): String {
        val sha = MessageDigest.getInstance("SHA-256")
        for (range in ranges) sha.update(raw, range.start.toInt(), range.size.toInt())
        return HexFormat.of().formatHex(sha.digest())
    }
}

/** Keeps one block of [file]: the fields of a structure lie side by side and would otherwise cost a system call each. */
internal class PaxReaderFile(private val file: LargeFile, /** Where the image ends, if something else lies behind it in the file. */ override val size: Long = file.size) : PaxReaderSource {
    private var block = ByteArray(0)
    private var blockStart = -1L

    override fun bytes(start: Long, count: Int): ByteArray {
        val first = start / BLOCK * BLOCK
        if (start + count > first + BLOCK) return file.bytes(start, count)
        if (first != blockStart) {
            block = file.bytes(first, BLOCK)
            blockStart = first
        }
        val at = (start - first).toInt()
        return block.copyOfRange(at, at + count)
    }

    /** Past the block kept here, which still holds the map that is being followed. */
    override fun cluster(start: Long, count: Int): ByteArray {
        if (count <= LargeFile.WINDOW) return file.bytes(start, count)
        val all = ByteArray(count)
        for (at in 0 until count step LargeFile.WINDOW) file.bytes(start + at, minOf(LargeFile.WINDOW, count - at)).copyInto(all, at)
        return all
    }

    /**
     * [LargeFile.isZero] allocates its whole window, too much for the few bytes between two structures.
     * An empty range is common and may lie at the very end of the file, where no block begins.
     */
    override fun isZero(start: Long, end: Long) = when {
        start == end -> true
        end - start > BLOCK -> file.isZero(LargeFileRange(start, end - start))
        else -> bytes(start, (end - start).toInt()).all { it.toInt() == 0 }
    }

    override fun sha256(ranges: List<LargeFileRange>) = file.sha256(ranges)
}
