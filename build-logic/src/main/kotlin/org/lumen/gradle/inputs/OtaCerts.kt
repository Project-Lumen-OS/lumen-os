// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.zip.CRC32
import org.gradle.api.GradleException

/**
 * The otacerts.zip of a system image: the certificates whose updates the system takes. They are public and lie in the
 * repository, and `certs` in model.toml of a model names its own (table installer, or catalog for a model that the
 * installer does not know). Two files with the same certificates have the same bytes: no compression, one fixed time.
 */
object OtaCerts {
    /** Every model with certificates of its own under `devices`, with their files. */
    fun models(root: File): Map<String, List<File>> = File(root, "devices").listFiles().orEmpty()
        .filter { File(it, "model.toml").isFile }.sortedBy { it.name }
        .mapNotNull { folder ->
            val text = File(folder, "model.toml").readText()
            val certs = listOf("installer", "catalog").firstNotNullOfOrNull { TomlTable.read(text, it)?.get("certs") } ?: return@mapNotNull null
            folder.name to certs.split(' ').filter { it.isNotEmpty() }.map { File(root, it) }
        }.toMap()

    fun zip(certificates: List<File>): ByteArray = stored(certificates.map { file ->
        if (!file.isFile) throw GradleException("no certificate $file")
        if ("PRIVATE KEY" in file.readText()) throw GradleException("$file has a private key, only a certificate belongs here")
        file.name to file.readBytes()
    })

    /** A ZIP file with [entries] as they are, regular files with the mode 0644 of 1 January 2009. */
    internal fun stored(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        val directory = ByteArrayOutputStream()
        for ((name, bytes) in entries) {
            val label = name.toByteArray(Charsets.US_ASCII)
            val offset = out.size()
            // what both headers say: version 2.0, no flags, stored, time, CRC, size twice, length of the name, no extra field
            val common = record(26) {
                putShort(20).putShort(0).putShort(0).putShort(0).putShort(DATE)
                putInt(CRC32().apply { update(bytes) }.value.toInt()).putInt(bytes.size).putInt(bytes.size)
                putShort(label.size.toShort()).putShort(0)
            }
            out.writeBytes(record(4) { putInt(0x04034b50) } + common + label + bytes)
            directory.writeBytes(record(6) { putInt(0x02014b50).put(20).put(UNIX) } + common)
            directory.writeBytes(record(14) { putShort(0).putShort(0).putShort(0).putInt(MODE shl 16).putInt(offset) } + label)
        }
        val start = out.size()
        out.writeBytes(directory.toByteArray())
        out.writeBytes(record(22) {
            putInt(0x06054b50).putShort(0).putShort(0).putShort(entries.size.toShort()).putShort(entries.size.toShort())
            putInt(directory.size()).putInt(start).putShort(0)
        })
        return out.toByteArray()
    }

    private fun record(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(LITTLE_ENDIAN).apply(fill).array()

    private const val DATE = ((2009 - 1980 shl 9) or (1 shl 5) or 1).toShort()
    private const val UNIX: Byte = 3
    private const val MODE = 420 // 0644
}
