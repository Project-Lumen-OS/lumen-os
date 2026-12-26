// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.zip.CRC32

/** A file in a [StoredZip]. [copy] writes its [size] bytes, whose checksum is [crc]. */
internal class StoredEntry(val name: String, val size: Long, val crc: Long, val copy: (OutputStream) -> Unit) {
    constructor(name: String, bytes: ByteArray) : this(name, bytes.size.toLong(), CRC32().apply { update(bytes) }.value, { it.write(bytes) })
}

/**
 * A ZIP file whose entries lie in it as they are, regular files with the mode 0644 of 1 January 2009. The same entries give the same bytes. That is the form of the
 * certificates of an image and of an update package, out of which update_engine reads the payload by its place.
 */
internal object StoredZip {
    fun bytes(entries: List<StoredEntry>): ByteArray = ByteArrayOutputStream().also { write(entries, it) }.toByteArray()

    fun write(entries: List<StoredEntry>, out: OutputStream) {
        val directory = ByteArrayOutputStream()
        var offset = 0L
        for (entry in entries) {
            val label = entry.name.toByteArray(Charsets.US_ASCII)
            require(offset + entry.size < LIMIT) { "${entry.name} is too large for a ZIP file without the long form" }
            // what both headers say: version 2.0, no flags, stored, time, CRC, size twice, length of the name, no extra field
            val common = record(26) {
                putShort(20).putShort(0).putShort(0).putShort(0).putShort(DATE)
                putInt(entry.crc.toInt()).putInt(entry.size.toInt()).putInt(entry.size.toInt())
                putShort(label.size.toShort()).putShort(0)
            }
            out.write(record(4) { putInt(0x04034b50) } + common + label)
            entry.copy(out)
            directory.writeBytes(record(6) { putInt(0x02014b50).put(20).put(UNIX) } + common)
            directory.writeBytes(record(14) { putShort(0).putShort(0).putShort(0).putInt(MODE shl 16).putInt(offset.toInt()) } + label)
            offset += 30 + label.size + entry.size
        }
        out.write(directory.toByteArray())
        out.write(record(22) {
            putInt(0x06054b50).putShort(0).putShort(0).putShort(entries.size.toShort()).putShort(entries.size.toShort())
            putInt(directory.size()).putInt(offset.toInt()).putShort(0)
        })
    }

    private fun record(size: Int, fill: ByteBuffer.() -> Unit): ByteArray = ByteBuffer.allocate(size).order(LITTLE_ENDIAN).apply(fill).array()

    private const val LIMIT = 0x7fff0000L
    private const val DATE = ((2009 - 1980 shl 9) or (1 shl 5) or 1).toShort()
    private const val UNIX: Byte = 3
    private const val MODE = 420 // 0644
}
