// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import org.lumen.imageplan.packsign.SignEntry
import org.lumen.imageplan.packsign.SignProof
import org.lumen.imageplan.packsign.SignZip
import org.lumen.imageplan.packsign.copy
import org.lumen.imageplan.packsign.little
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

private fun words(size: Int, fill: ByteBuffer.() -> Unit) = ByteBuffer.allocate(size).order(LITTLE_ENDIAN).apply(fill).array()
private const val VERSION: Short = 20
private const val DEFLATED: Short = 8

/** What both headers of an entry say about it, from the version that it needs to the length of its extra field. The four bytes of [time] are those of another entry. */
private fun facts(name: ByteArray, method: Short, time: ByteArray, plain: ByteArray, packed: ByteArray) = words(26) {
    putShort(VERSION); putShort(0); putShort(method); put(time); putInt(CRC32().apply { update(plain) }.value.toInt()); putInt(packed.size); putInt(plain.size); putShort(name.size.toShort()); putShort(0)
}

private fun packed(bytes: ByteArray, level: Int): ByteArray {
    val deflater = Deflater(level, true)
    try { return ByteArrayOutputStream().also { out -> DeflaterOutputStream(out, deflater).use { it.write(bytes) } }.toByteArray() } finally { deflater.end() }
}

private fun endRecord(count: Int, length: Int, directory: Int) = words(22) { putInt(0x06054b50); putInt(0); putShort(count.toShort()); putShort(count.toShort()); putInt(length); putInt(directory); putShort(0) }

/**
 * A container of a module like this one, with other content for the entries that [replaced] names. Every entry has the place in the row, the date and the way of packing that it had. The files of the
 * old signature are left out.
 */
internal fun SignZip.with(replaced: Map<String, ByteArray>): ByteArray {
    val (out, directory) = ByteArrayOutputStream() to ByteArrayOutputStream()
    val kept = entries.filterNot { it.name.startsWith("META-INF/") }
    need(kept.map { it.name }.containsAll(replaced.keys)) { "the container lacks one of ${replaced.keys.joinToString()}" }
    for (entry in kept) {
        val name = entry.name.toByteArray(Charsets.ISO_8859_1)
        val plain = replaced[entry.name] ?: content(entry)
        val packed = if (entry.method == 0) plain else packed(plain, Deflater.DEFAULT_COMPRESSION)
        val facts = facts(name, entry.method.toShort(), entry.record.copyOfRange(12, 16), plain, packed)
        val place = out.size()
        out.writeBytes(words(4) { putInt(0x04034b50) } + facts + name + packed)
        directory.writeBytes(words(46) {
            putInt(0x02014b50); put(20); put(entry.record[5]); put(facts); putShort(0); putShort(0); putShort(0)
            putInt(entry.record.little().getInt(38).let { if (it == 0) OWN else it }); putInt(place)
        } + name)
    }
    return out.toByteArray().let { it + directory.toByteArray() + endRecord(kept.size, directory.size(), it.size) }
}
/** What somebody may do with an entry that does not say it: the owner reads and writes. */
private const val OWN = 0x180 shl 16

/** The same package without a signature, and one entry more behind all others. No byte in front of the directory changes, and none of its rows. */
internal fun SignZip.plus(name: String, content: ByteArray): ByteArray {
    need(signatures.isEmpty() && source.size == end + 22) { "this is no plain package without a signature" }
    val packed = packed(content, Deflater.BEST_COMPRESSION)
    // 1 January 2009, as in every package of the build
    val facts = facts(name.encodeToByteArray(), DEFLATED, words(4) { putShort(0); putShort(((2009 - 1980 shl 9) or (1 shl 5) or 1).toShort()) }, content, packed)
    val rows = source.copy(directory, end - directory, "the directory")
    val entry = words(4) { putInt(0x04034b50) } + facts + name.encodeToByteArray() + packed
    val row = words(46) { putInt(0x02014b50); putShort(VERSION); put(facts); position(42); putInt(directory.toInt()) } + name.encodeToByteArray()
    return source.copy(0, directory, "the package", Int.MAX_VALUE.toLong()) + entry + rows + row + endRecord(entries.size + 1, rows.size + row.size, directory.toInt() + entry.size)
}

internal operator fun SignZip.contains(name: String) = entries.any { it.name == name }
/** Whether it has the files of the first scheme. */
internal val SignZip.old: Boolean get() = entries.any { SignProof.signature.matches(it.name) }
