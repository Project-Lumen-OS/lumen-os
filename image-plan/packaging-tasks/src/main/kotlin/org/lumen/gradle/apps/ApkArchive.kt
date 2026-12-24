// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.time.LocalDateTime
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private val TIME = LocalDateTime.of(2000, 1, 1, 0, 0)

private fun ZipOutputStream.store(name: String, bytes: ByteArray) {
    putNextEntry(ZipEntry(name).apply {
        setTimeLocal(TIME)
        method = ZipEntry.STORED
        size = bytes.size.toLong()
        crc = CRC32().apply { update(bytes) }.value
    })
    write(bytes)
    closeEntry()
}

/** The same entries give the same bytes everywhere: no time, and no compression that another Java could do otherwise. */
internal fun writeZip(file: File, entries: List<Pair<String, ByteArray>>) = ZipOutputStream(file.outputStream().buffered(), Charsets.US_ASCII).use { zip -> for ((name, bytes) in entries) zip.store(name, bytes) }

/** An archive as aapt2 writes it: one entry behind the other, then the directory, and nothing before, between or behind them. So a signature or a hidden part cannot be in it. */
internal class ApkArchive(private val bytes: ByteArray) {
    private val data = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
    private val end = bytes.size - END

    /** Where the directory begins. */
    private val directory: Int
    val names: List<String>

    /** Where the bytes of each entry begin. */
    val places = mutableMapOf<String, Int>()

    init {
        fun demand(sound: Boolean) = require(sound) { "no plain archive: a signature, a comment or something between its entries" }
        demand(end > 0 && data.getInt(end) == EOCD && data.getInt(end + 4) == 0 && data.getShort(end + 20).toInt() == 0)
        val count = data.getShort(end + 10).toInt()
        directory = data.getInt(end + 16)
        demand(data.getShort(end + 8).toInt() == count && directory in 1 until end && data.getInt(end + 12) == end - directory)
        var central = directory
        var local = 0
        names = List(count) {
            demand(central + 46 <= end && data.getInt(central) == CENTRAL && data.getInt(central + 42) == local && data.getInt(local) == LOCAL)
            val length = data.getShort(central + 28).toInt()
            demand(data.getInt(central + 30) == 0 && data.getShort(central + 8).toInt() == 0 && data.getShort(local + 26).toInt() == length)
            val name = bytes.decodeToString(central + 46, central + 46 + length)
            demand(bytes.decodeToString(local + 30, local + 30 + length) == name)
            places[name] = local + 30 + length + data.getShort(local + 28)
            local = places.getValue(name) + data.getInt(local + 18)
            central += 46 + length
            demand(local in 1..directory)
            name
        }
        demand(central == end && local == directory && names.distinct().size == names.size)
    }

    /** The same archive with more entries behind the last one: the libraries and the classes. They are not compressed, so Android runs them out of the archive. */
    fun with(entries: List<Pair<String, ByteArray>>): ByteArray {
        if (entries.isEmpty()) return bytes
        val own = ByteArrayOutputStream().also { buffer -> ZipOutputStream(buffer, Charsets.US_ASCII).use { zip -> for ((name, content) in entries) zip.store(name, content) } }.toByteArray()
        val addition = ApkArchive(own)
        // Java writes no creator, no attributes and version 1.0. A package has had those of the program zip since the first release, and they are in the bytes.
        addition.data.run {
            var central = addition.directory
            for (name in addition.names) {
                val local = getInt(central + 42)
                putShort(local + 4, 20)
                putShort(central + 4, 0x0314)
                putShort(central + 6, 20)
                putInt(central + 38, 0x0180 shl 16)
                putInt(central + 42, directory + local)
                central += 46 + name.length
            }
            putShort(addition.end + 8, (names.size + entries.size).toShort())
            putShort(addition.end + 10, (names.size + entries.size).toShort())
            putInt(addition.end + 12, end - directory + addition.end - addition.directory)
            putInt(addition.end + 16, directory + addition.directory)
        }
        return ByteArrayOutputStream(bytes.size + own.size).apply {
            write(bytes, 0, directory)
            write(own, 0, addition.directory)
            write(bytes, directory, end - directory)
            write(own, addition.directory, own.size - addition.directory)
        }.toByteArray()
    }

    private companion object {
        const val END = 22
        const val LOCAL = 0x04034b50
        const val CENTRAL = 0x02014b50
        const val EOCD = 0x06054b50
    }
}
