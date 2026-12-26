// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.largeio

import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.security.MessageDigest
import java.util.Arrays
import java.util.HexFormat

/** Exact cause of a refusal. Tests compare it, so a case cannot pass because of an unrelated check. */
enum class LargeFileReason { PATH, KIND, RANGE, LIMIT, TRUNCATED, CHANGED, PIN, MISMATCH }

class LargeFileRefusal(val reason: LargeFileReason, detail: String) : IllegalArgumentException("$reason: $detail")

private inline fun demand(ok: Boolean, reason: LargeFileReason, detail: () -> String) {
    if (!ok) throw LargeFileRefusal(reason, detail())
}

/** [size] bytes from [start]. A 32-bit EROFS block address reaches 2^44 bytes, an Int offset ends at 2^31. */
data class LargeFileRange(val start: Long, val size: Long)

/**
 * Reads parts of one regular file of any length through a buffer of [WINDOW] bytes and never holds the whole file.
 * Knows nothing about the format inside.
 *
 * Not a memory mapping: a file cut short under a mapping kills the read with an error of the JVM, not a refusal.
 *
 * The file may be replaced or rewritten while it is open. [sha256] and [verify] check for that themselves.
 * After [bytes] and [isZero] the caller has to finish with [requireUnchanged] before trusting any result.
 */
class LargeFile private constructor(
    private val path: Path, private val channel: FileChannel, private val opened: Map<String, Any>,
) : Closeable {
    val size = opened.getValue("size") as Long

    /** One small structure, at most [WINDOW] bytes. File contents go through [sha256]. */
    fun bytes(start: Long, count: Int): ByteArray {
        requireInside(LargeFileRange(start, count.toLong()))
        demand(count <= WINDOW, LargeFileReason.LIMIT) { "$count bytes at once, at most $WINDOW" }
        return ByteBuffer.allocate(count).also { fill(start, it) }.array()
    }

    fun isZero(range: LargeFileRange): Boolean {
        requireInside(range)
        scan(range, ByteBuffer.allocate(WINDOW)) { window, count ->
            if (Arrays.mismatch(window, 0, count, zeros, 0, count) >= 0) return false
        }
        return true
    }

    fun sha256(): String = sha256(listOf(LargeFileRange(0, size)))

    /** SHA-256 of all [ranges] joined in the given order, which need not be their order in this file. */
    fun sha256(ranges: List<LargeFileRange>): String {
        ranges.forEach(::requireInside)
        val sha = MessageDigest.getInstance("SHA-256")
        val buffer = ByteBuffer.allocate(WINDOW)
        for (range in ranges) scan(range, buffer) { window, count -> sha.update(window, 0, count) }
        requireUnchanged()
        return HexFormat.of().formatHex(sha.digest())
    }

    fun verify(ranges: List<LargeFileRange>, expected: String) {
        demand(expected.length == 64 && expected.all { it in '0'..'9' || it in 'a'..'f' }, LargeFileReason.PIN) {
            "expected value is not a lowercase SHA-256"
        }
        val actual = sha256(ranges)
        demand(actual == expected, LargeFileReason.MISMATCH) { "SHA-256 $actual, expected $expected" }
    }

    /** The path still names the file that was opened, with the same size and times. */
    fun requireUnchanged() = demand(state(path) == opened, LargeFileReason.CHANGED) { "file replaced or modified since it was opened" }

    override fun close() = channel.close()

    /** Subtraction instead of a sum of two values that may both be close to the end of Long. */
    private fun requireInside(range: LargeFileRange) =
        demand(range.start >= 0 && range.size >= 0 && range.start <= size - range.size, LargeFileReason.RANGE) {
            "${range.size} bytes at ${range.start} in a file of $size"
        }

    private inline fun scan(range: LargeFileRange, buffer: ByteBuffer, use: (ByteArray, Int) -> Unit) {
        var at = range.start
        val end = range.start + range.size
        while (at < end) {
            val count = minOf(end - at, WINDOW.toLong()).toInt()
            fill(at, buffer.clear().limit(count))
            use(buffer.array(), count)
            at += count
        }
    }

    /** One read may return less than asked for. It returns -1 only if the file has become shorter since it was opened. */
    private fun fill(start: Long, buffer: ByteBuffer) {
        while (buffer.hasRemaining()) {
            val at = start + buffer.position()
            demand(channel.read(buffer, at) > 0, LargeFileReason.TRUNCATED) { "no data at $at in a file opened with $size bytes" }
        }
    }

    companion object {
        /** Deliberately not a parameter: neither a caller nor a field of the image decides how much is held in memory. */
        const val WINDOW = 1 shl 16
        private val zeros = ByteArray(WINDOW)

        /** [path] must be absolute and free of links in every component. */
        fun open(path: Path): LargeFile {
            val real = try { path.toRealPath() } catch (_: IOException) { null }
            demand(path.isAbsolute && path == real, LargeFileReason.PATH) { "canonical absolute path of an existing file required" }
            val state = state(path)
            demand(state != null && state["isRegularFile"] == true, LargeFileReason.KIND) { "not a regular file" }
            // A file exchanged between these two lines no longer has the recorded state, see requireUnchanged.
            return LargeFile(path, FileChannel.open(path, READ, NOFOLLOW_LINKS), checkNotNull(state))
        }

        /** The change time cannot be set back by a program, unlike the modification time. Null if the path is gone. */
        private fun state(path: Path): Map<String, Any>? = try {
            Files.readAttributes(path, "unix:isRegularFile,dev,ino,size,lastModifiedTime,ctime", NOFOLLOW_LINKS)
        } catch (_: IOException) {
            null
        }
    }
}
