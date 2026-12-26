// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.HexFormat

/**
 * The cluster map of one compressed file. The data is cut into extents of any length, and each of them fills whole
 * blocks of its own. The map has one record for every 4 KiB of the unpacked file: a head where an extent begins, with
 * the offset of its first byte, or else the distances back to that head and on to the next one.
 *
 * All extents of a file lie side by side in one run of [blocks] blocks, as mkfs.erofs writes them without
 * deduplication. Any other map is refused, and so is a record that says the same thing in another way.
 *
 * [at] is the end of the attributes and [largest] the most blocks that the superblock allows for one extent.
 */
internal class PaxReaderClusters(
    private val raw: PaxReaderSource, private val lz4: PaxReaderLz4, private val path: String,
    private val size: Long, private val blocks: Long, private val compact: Boolean, private val largest: Int, at: Long,
    /** Gets the unpacked file too. */ private val content: OutputStream? = null,
) {
    /** The header is aligned to eight bytes. The full index leaves eight more unused behind it. */
    val start = (at + 7) / 8 * 8
    private val records = start + if (compact) HEADER else 2 * HEADER
    private val count = (size - 1) / BLOCK + 1
    /** Compact records come in packs with one address each: pairs of them up to a multiple of 32 bytes, then sixteens, then pairs. */
    private val pairs = (32 - records % 32) / 4 and 7
    private val dense = if (count > pairs) (count - pairs) / WIDE * WIDE else 0L
    val end = records + when {
        !compact -> count * RECORD
        count <= pairs -> (count + 1) / 2 * RECORD
        else -> pairs * 4 + dense * 2 + (count - pairs - dense + 1) / 2 * RECORD
    }
    private val big = largest > 1
    /** The address of a compact pack is one less than the first block it speaks of, unless extents may have several blocks. */
    private val bias = if (compact && !big) 1 else 0

    private val digest = MessageDigest.getInstance("SHA-256")
    private var first = 0L
    /** Where the extent that is being collected begins in the file, in the map and in the image. */
    private var from = 0L
    private var head = -1L
    private var address = 0L
    private var plain = false
    private var offset = 0
    private var length = 0
    private var next = -1L
    private var closed = false

    private inline fun sound(ok: Boolean, what: () -> String) = demand(ok, PaxReaderReason.CLUSTER_MAP) { "$path: ${what()}" }

    /** Checks the header and returns the first block of the run. The caller has claimed the map and claims the run. */
    fun open(): Long {
        val header = ByteBuffer.wrap(raw.bytes(start, HEADER.toInt())).order(ByteOrder.LITTLE_ENDIAN)
        val advice = header.getShort(4).toInt() and 0xffff
        val known = if (compact) (if (big) 7 else 1) else if (big) 2 else 0
        val names = listOf(0x01 to if (compact) "sparse compact index" else "extent index", 0x06 to "size of clusters",
            0x08 to "tail packing", 0x10 to "interlaced data", 0x20 to "fragments").filter { (bit, _) -> (advice xor known) and bit != 0 }.map { it.second }
        sound(names.isEmpty()) { "unsupported ${names.joinToString()}" }
        sound(advice == known) { "unsupported advice $advice" }
        sound(header.getInt(0) == 0) { "unsupported fragment or inline size" }
        val algorithms = header.get(6).toInt() and 0xff
        sound(algorithms == 0) { "unsupported algorithm ${listOf(algorithms and 15, algorithms shr 4).joinToString { ALGORITHMS.getOrNull(it) ?: "$it" }}" }
        sound(header.get(7).toInt() == 0) { "unsupported size of logical clusters" }
        if (!compact) sound(raw.isZero(start + HEADER, records)) { "data behind the header" }
        val stored = u32(raw.bytes(records + (if (compact && pairs == 0L && dense > 0) WIDE_PACK else RECORD) - 4, 4))
        first = stored + bias
        address = first
        return first
    }

    /** SHA-256 of the unpacked file. */
    fun sha256(): String {
        if (compact) packs() else rows()
        if (!closed) finish(size, count)
        sound(address == first + blocks) { "clusters use ${address - first} blocks of $blocks" }
        return HexFormat.of().formatHex(digest.digest())
    }

    private fun rows() {
        var at = 0L
        while (at < count) {
            val some = minOf(count - at, ROWS).toInt()
            val rows = ByteBuffer.wrap(raw.bytes(records + at * RECORD, some * RECORD.toInt())).order(ByteOrder.LITTLE_ENDIAN)
            repeat(some) {
                val advice = rows.getShort().toInt() and 0xffff
                val offset = rows.getShort().toInt() and 0xffff
                val value = rows.getInt()
                sound(advice and 0x8000 == 0) { "unsupported partial reference" }
                sound(advice < 4) { "unknown flags $advice" }
                if (advice != TAIL) begin(at + it, advice, offset, value.toLong() and 0xffffffffL)
                else {
                    val back = value and 0xffff
                    sound(at + it == 0L || offset == this.offset) { "record ${at + it} repeats another offset" }
                    tail(at + it, back.takeIf { it and COUNTED == 0 }, value ushr 16, back.takeIf { it and COUNTED != 0 })
                }
            }
            at += some
        }
    }

    private fun packs() {
        var at = 0L
        var place = records
        while (at < count) {
            val wide = at >= pairs && at - pairs < dense
            val cells = if (wide) WIDE else 2
            val bits = if (wide) 14 else 16
            val pack = raw.bytes(place, if (wide) WIDE_PACK.toInt() else RECORD.toInt())
            fun cell(i: Int): Int {
                val bit = bits * i
                fun byte(k: Int) = pack[bit / 8 + k].toInt() and 0xff
                return (byte(0) or (byte(1) shl 8) or (byte(2) shl 16) ushr bit % 8) and (1 shl bits) - 1
            }
            // The first extent that begins in this pack, or the running one if its size follows here. mkfs.erofs keeps
            // the address going in packs without a head too.
            val split = big && cell(0) ushr 12 == TAIL && cell(0) and COUNTED != 0
            val base = address + (if (split) 0 else length) - bias
            sound(u32(pack.copyOfRange(pack.size - 4, pack.size)) == base) { "pack at record $at has another address" }
            for (i in 0 until cells) {
                val cell = cell(i)
                val value = cell and 0xfff
                when {
                    at + i >= count -> sound(cell == 0) { "data behind the last record" }
                    cell ushr 12 > 3 -> sound(false) { "unknown flags in record ${at + i}" }
                    cell ushr 12 != TAIL -> begin(at + i, cell ushr 12, value, null)
                    value and COUNTED != 0 -> tail(at + i, null, null, value)
                    // The last one of a pack looks ahead, all others look back.
                    i == cells - 1 -> tail(at + i, null, value, null)
                    else -> tail(at + i, value, null, null)
                }
            }
            place += pack.size
            at += cells
        }
    }

    /** An extent begins in [record], and the one before it ends there. */
    private fun begin(record: Long, type: Int, offset: Int, stored: Long?) {
        sound(type == PLAIN || type == PACKED) { "unsupported second algorithm" }
        sound(offset < BLOCK && (record > 0 || offset == 0)) { "record $record begins at $offset" }
        val at = record * BLOCK + offset
        // The last extent began in an earlier record and ends inside this one. No data belongs to such a record.
        val last = at == size && record > 0 && type == PLAIN && (stored ?: 0L) == 0L
        sound(at < size || last) { "record $record begins behind the end" }
        if (record > 0) finish(at, record)
        closed = last
        if (last) return
        sound(stored == null || stored == address) { "record $record has another address" }
        from = at
        head = record
        plain = type == PLAIN
        this.offset = offset
        length = 1
        next = -1L
    }

    /** The extent goes on through all of [record]. [back] and [ahead] are distances, [counted] is its size in blocks and stands in for the first of them. */
    private fun tail(record: Long, back: Int?, ahead: Int?, counted: Int?) {
        sound(head >= 0) { "record $record refers back before the start" }
        val distance = record - head
        demand(distance < COUNTED, PaxReaderReason.LIMIT) { "$path: extent of more than $distance records, at most $COUNTED" }
        sound((record + 1) * BLOCK <= size) { "record $record goes on behind the end" }
        sound((counted != null) == (big && distance == 1L)) { "record $record has ${if (counted == null) "no" else "an unexpected"} size" }
        if (counted != null) {
            length = counted and COUNTED.inv()
            sound(length in 1..largest) { "extent of $length blocks, at most $largest" }
        }
        sound(back == null || back.toLong() == distance) { "record $record refers $back back, not $distance" }
        if (ahead != null) {
            sound(ahead > 0 && (next < 0 || next == record + ahead)) { "record $record refers $ahead ahead, not ${next - record}" }
            next = record + ahead
        }
    }

    /** Unpacks the extent that ends at byte [end] of the file, in [record]. */
    private fun finish(end: Long, record: Long) {
        sound(next < 0 || next == record) { "extent ends in record $record, not $next" }
        sound(address + length <= first + blocks) { "clusters use more than $blocks blocks" }
        val size = end - from
        val data = raw.cluster(address * BLOCK, length * BLOCK)
        if (plain) {
            sound(size <= BLOCK && length == 1) { "plain extent of $size bytes" }
            digest.update(data, 0, size.toInt())
            content?.write(data, 0, size.toInt())
            demand((size.toInt() until BLOCK).all { data[it].toInt() == 0 }, PaxReaderReason.UNACCOUNTED) { "$path data after the end of a plain extent" }
        } else {
            // Compressed data ends with its last block. The zeros are in front, and no block of LZ4 begins with one.
            val padding = data.indices.firstOrNull { data[it].toInt() != 0 } ?: data.size
            demand(padding < BLOCK, PaxReaderReason.CLUSTER_DATA) { "$path: $padding zeros before the data of a cluster" }
            lz4.unpack(data, padding, size, path) { window, at, some ->
                digest.update(window, at, some)
                content?.write(window, at, some)
            }
        }
        address += length
        length = 0
    }

    private fun u32(four: ByteArray) = ByteBuffer.wrap(four).order(ByteOrder.LITTLE_ENDIAN).getInt().toLong() and 0xffffffffL

    companion object {
        private const val HEADER = 8L
        private const val RECORD = 8L
        private const val WIDE_PACK = 32L
        private const val WIDE = 16
        private const val ROWS = 512L
        private const val PLAIN = 0
        private const val PACKED = 1
        private const val TAIL = 2
        /** Marks a size in blocks in place of a distance back. So a distance has the eleven bits below it. */
        private const val COUNTED = 1 shl 11
        val ALGORITHMS = listOf("lz4", "lzma", "deflate", "zstd")
    }
}
