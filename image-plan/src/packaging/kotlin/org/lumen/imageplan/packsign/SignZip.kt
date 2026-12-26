// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packsign

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.zip.CRC32
import java.util.zip.Inflater
import org.lumen.imageplan.paxreader.PaxReaderSource

/**
 * One entry. [record] is its row in the directory without its place, [head] the fixed part of the header in front of its data without the checksum and the lengths, which are those of the [record], [extra] those of them that do
 * more than to align the data, and [tail] what stands behind the data if the header does not know their length. [data] is where they begin.
 */
internal class SignEntry(val name: String, val record: ByteArray, val head: ByteArray, val extra: ByteArray, val tail: ByteArray, val method: Int, val crc: Long, val packed: Long, val size: Long, val place: Long, val data: Long)

/**
 * A package or a module as the zip that it is, read strictly: every byte belongs to an entry, to the signing block in front of the directory, to the directory or to its end record, or it is a
 * zero between two of them. So nothing can hide in a file whose entries were compared.
 */
internal class SignZip(val source: PaxReaderSource) {
    /** In the order of the directory. */
    val entries: List<SignEntry>
    /** Where the directory begins, and where its end record. */
    val directory: Long
    val end: Long
    /** Where the signing block begins, or the directory if there is none. The signature of a package covers everything in front of it. */
    val block: Long
    /** What the signing block holds, by its numbers. */
    val signatures: Map<Int, ByteArray>
    private val names: Map<String, SignEntry>

    init {
        end = ending()
        val record = source.copy(end, END.toLong(), "the end record").little()
        val count = record.short(10)
        directory = record.word(16)
        signNeed(record.short(4) == 0 && record.short(6) == 0 && record.short(8) == count && directory + record.word(12) == end) { "the directory of the zip does not lie in front of its end record" }
        block = blockAt()
        signatures = if (block < directory) pairs() else emptyMap()
        entries = entries(count)
        names = entries.associateBy { it.name }
        signNeed(names.size == entries.size) { "an entry is there twice" }
        var at = 0L
        for ((index, entry) in entries.sortedBy { it.place }.withIndex()) {
            signNeed(entry.place >= at && source.isZero(at, entry.place) && (index > 0 || entry.place == 0L)) { "bytes that belong to no entry in front of ${entry.name}" }
            at = entry.data + entry.packed + entry.tail.size
            signNeed(at <= block) { "the entry ${entry.name} is longer than its zip" }
        }
        signNeed(source.isZero(at, block)) { "bytes that belong to no entry behind the last one" }
    }

    operator fun get(name: String): SignEntry = names[name] ?: throw SignRefused("no entry $name")
    /** The bytes of an entry that is not compressed, where they lie. */
    fun plain(entry: SignEntry): PaxReaderSource { signNeed(entry.method == 0) { "the entry ${entry.name} is compressed" }; return SignPart(source, entry.data, entry.size) }

    /** What an entry holds, after it was compared with its checksum. */
    fun content(entry: SignEntry): ByteArray {
        signNeed(entry.size <= CONTENT) { "the entry ${entry.name} has ${entry.size} bytes" }
        val bytes = if (entry.method == 0) source.copy(entry.data, entry.size, "the entry ${entry.name}", CONTENT) else inflated(entry)
        signNeed(CRC32().apply { update(bytes) }.value == entry.crc) { "the entry ${entry.name} is damaged" }
        return bytes
    }

    private fun inflated(entry: SignEntry): ByteArray {
        signNeed(entry.method == 8) { "the entry ${entry.name} is packed by the method ${entry.method}" }
        val all = ByteArray(entry.size.toInt())
        var filled = 0
        val more = ByteArray(1) // for whatever comes when everything is there: nothing, and then the end
        val inflater = Inflater(true)
        try {
            source.windows(entry.data, entry.packed) { bytes, _ ->
                inflater.setInput(bytes)
                while (!inflater.needsInput() && !inflater.finished()) {
                    if (filled < all.size) filled += inflater.inflate(all, filled, all.size - filled) else signNeed(inflater.inflate(more) == 0) { "the entry ${entry.name} is longer than it says" }
                }
            }
            signNeed(inflater.finished() && filled == all.size && inflater.bytesRead == entry.packed) { "the entry ${entry.name} has another length" }
        } finally { inflater.end() }
        return all
    }

    /** The end record has a comment only to fill the last block of the file, and that one is zero. */
    private fun ending(): Long {
        val most = minOf(source.size, END + 0xffffL)
        val tail = source.copy(source.size - most, most, "the end of the zip").little()
        for (at in (most - END).toInt() downTo 0) if (tail.getInt(at) == 0x06054b50 && at + END + tail.short(at + 20) == most.toInt()) {
            signNeed(source.isZero(source.size - most + at + END, source.size)) { "the zip has a comment" }
            return source.size - most + at
        }
        throw SignRefused("no zip")
    }

    private fun blockAt(): Long {
        if (directory < 32 || String(source.bytes(directory - 16, 16), Charsets.ISO_8859_1) != MAGIC) return directory
        val size = source.bytes(directory - 24, 8).little().getLong(0)
        val start = directory - 8 - size
        signNeed(size in 24..directory - 8 && source.bytes(start, 8).little().getLong(0) == size) { "a damaged signing block" }
        return start
    }

    private fun pairs(): Map<Int, ByteArray> {
        val all = source.copy(block + 8, directory - block - 32, "the signing block").little()
        return buildMap {
            while (all.hasRemaining()) {
                val size = all.long
                signNeed(size in 4..all.remaining()) { "a damaged signing block" }
                val id = all.int
                signNeed(put(id, ByteArray(size.toInt() - 4).also(all::get)) == null) { "the signing block has ${Integer.toHexString(id)} twice" }
            }
        }
    }

    private fun entries(count: Int): List<SignEntry> {
        val all = source.copy(directory, end - directory, "the directory of the zip").little()
        val found = List(count) {
            val start = all.position()
            signNeed(all.remaining() >= RECORD && all.getInt(start) == 0x02014b50) { "a damaged directory" }
            val (name, extra, comment) = listOf(28, 30, 32).map { all.short(start + it) }
            val record = ByteArray(RECORD + name + extra + comment).also(all::get)
            entry(record, String(record, RECORD, name, Charsets.ISO_8859_1))
        }
        signNeed(!all.hasRemaining()) { "the directory of the zip is longer than its entries" }
        return found
    }

    private fun entry(record: ByteArray, name: String): SignEntry {
        val row = record.little()
        val (crc, packed, size) = listOf(16, 20, 24).map(row::word)
        val place = row.word(42)
        row.putInt(42, 0)
        val (flags, method) = row.short(8) to row.short(10)
        val head = source.bytes(place, HEAD)
        val own = head.little()
        signNeed(own.getInt(0) == 0x04034b50 && own.short(6) == flags && own.short(8) == method) { "the header of $name says something else than the directory" }
        val (nameLength, extraLength) = own.short(26) to own.short(28)
        own.putShort(28, 0)
        val names = source.bytes(place + HEAD, nameLength)
        val data = place + HEAD + nameLength + extraLength
        signNeed(String(names, Charsets.ISO_8859_1) == name) { "the header of $name has another name" }
        // Without the third bit the header has the same three numbers. With it they stand behind the data, with or without a mark in front, and in the header there are zeros. zipalign writes them there too.
        val numbers = listOf(crc, packed, size)
        val said = listOf(14, 18, 22).map(own::word)
        signNeed(said == numbers || flags and 8 != 0 && said.all { it == 0L }) { "the header of $name says something else than the directory" }
        for (at in listOf(14, 18, 22)) own.putInt(at, 0)
        val tail = if (flags and 8 == 0) ByteArray(0) else source.bytes(data + packed, 16).let { bytes ->
            val at = if (bytes.little().getInt(0) == 0x08074b50) 4 else 0
            signNeed(listOf(0, 4, 8).map { bytes.little().word(at + it) } == numbers) { "the numbers behind $name say something else than the directory" }
            bytes.copyOf(at + 12)
        }
        return SignEntry(name, record, head, extra(name, source.bytes(place + HEAD + nameLength, extraLength)), tail, method, crc, packed, size, place, data)
    }

    /** Without the field that apksigner aligns the data with, and without the zeros of zipalign. */
    private fun extra(name: String, bytes: ByteArray): ByteArray {
        val kept = java.io.ByteArrayOutputStream()
        val all = bytes.little()
        while (all.hasRemaining()) {
            val from = all.position()
            if (bytes.drop(from).all { it.toInt() == 0 }) break
            val whole = all.remaining() >= 4 && all.short(from + 2) <= all.remaining() - 4
            val to = if (whole) from + 4 + all.short(from + 2) else bytes.size
            if (whole && all.short(from) == ALIGNMENT) signNeed(bytes.slice(minOf(from + 6, to) until to).all { it.toInt() == 0 }) { "something lies where the data of $name are aligned" }
            else kept.write(bytes, from, to - from)
            all.position(to)
        }
        return kept.toByteArray()
    }

    private companion object {
        const val END = 22
        const val RECORD = 46
        const val HEAD = 30
        const val ALIGNMENT = 0xd935
        const val MAGIC = "APK Sig Block 42"
        /** The longest entry that is held in the memory: a module in its compressed form. */
        const val CONTENT = 256L shl 20
    }
}

internal fun ByteArray.little(): ByteBuffer = ByteBuffer.wrap(this).order(LITTLE_ENDIAN)
internal fun ByteBuffer.short(at: Int) = getShort(at).toInt() and 0xffff
internal fun ByteBuffer.word(at: Int) = getInt(at).toLong() and 0xffffffffL
