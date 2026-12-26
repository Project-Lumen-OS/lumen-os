// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packsign

import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.ext4reader.Ext4Inode
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.largeio.LargeFileRange
import org.lumen.imageplan.paxreader.PaxReaderSource

/** Why a package or a module is not what it has to be. [why] does not name the file, whoever asked does. */
internal class SignRefused(val why: String) : IllegalArgumentException(why)

internal inline fun signNeed(ok: Boolean, why: () -> String) { if (!ok) throw SignRefused(why()) }

/** Something that lies inside of another source and is read as if it stood alone. */
internal abstract class SignInside : PaxReaderSource {
    override fun cluster(start: Long, count: Int) = bytes(start, count)
    override fun isZero(start: Long, end: Long): Boolean { windows(start, end - start) { bytes, _ -> if (bytes.any { it.toInt() != 0 }) return false }; return true }
    override fun sha256(ranges: List<LargeFileRange>): String {
        val sha = MessageDigest.getInstance("SHA-256")
        for (range in ranges) windows(range.start, range.size) { bytes, _ -> sha.update(bytes) }
        return HexFormat.of().formatHex(sha.digest())
    }
    protected fun requireInside(start: Long, count: Int) = signNeed(start >= 0 && count >= 0 && start <= size - count) { "$count bytes at $start of $size" }
}

/** A file of any length. PaxReaderFile reads whole blocks, and a package seldom ends with one. */
internal class SignFile(private val file: LargeFile) : SignInside() {
    override val size = file.size
    override fun bytes(start: Long, count: Int) = file.bytes(start, count)
    override fun sha256(ranges: List<LargeFileRange>) = file.sha256(ranges)
}

/** [size] bytes of [whole] from [first] on. */
internal class SignPart(private val whole: PaxReaderSource, private val first: Long, override val size: Long) : SignInside() {
    init { signNeed(first >= 0 && size >= 0 && first <= whole.size - size) { "$size bytes at $first of ${whole.size}" } }
    override fun bytes(start: Long, count: Int): ByteArray { requireInside(start, count); return whole.bytes(first + start, count) }
}

/** A file of the file system in [whole], which lies there in pieces. What no piece holds is zero. */
internal class SignPieces(private val whole: PaxReaderSource, private val file: Ext4Inode) : SignInside() {
    override val size = file.size
    override fun bytes(start: Long, count: Int): ByteArray {
        requireInside(start, count)
        val all = ByteArray(count)
        for (run in file.runs) {
            val first = run.logical * BLOCK
            val from = maxOf(start, first)
            val to = minOf(start + count, first + run.count * BLOCK)
            if (from < to) whole.bytes(run.physical * BLOCK + from - first, (to - from).toInt()).copyInto(all, (from - start).toInt())
        }
        return all
    }
    private companion object { const val BLOCK = 4096L }
}

/** All bytes from [start] on, a window at a time with its place behind [start]. */
internal inline fun PaxReaderSource.windows(start: Long, count: Long, use: (ByteArray, Long) -> Unit) {
    var at = 0L
    while (at < count) {
        val window = bytes(start + at, minOf(LargeFile.WINDOW.toLong(), count - at).toInt())
        use(window, at)
        at += window.size
    }
}

/** A part of it in the memory. [what] is said if it is longer than anything of this kind in a sound file. */
internal fun PaxReaderSource.copy(start: Long, count: Long, what: String, most: Long = MOST): ByteArray {
    signNeed(start >= 0 && count in 0..most && start <= size - count) { "$what of $count bytes at $start" }
    return ByteArray(count.toInt()).also { all -> windows(start, count) { bytes, at -> bytes.copyInto(all, at.toInt()) } }
}

/** Whether [count] bytes are the same ones here from [start] on and in [other] from [from] on. */
internal fun PaxReaderSource.same(start: Long, other: PaxReaderSource, from: Long, count: Long): Boolean {
    windows(start, count) { bytes, at -> if (!bytes.contentEquals(other.bytes(from + at, bytes.size))) return false }
    return true
}

internal fun PaxReaderSource.sha256(): String = sha256(listOf(LargeFileRange(0, size)))
internal fun hex(bytes: ByteArray): String = HexFormat.of().formatHex(bytes)

/** The directory of a big package has some hundred KB. Nothing that is read at once here is longer. */
private const val MOST = 16L shl 20
