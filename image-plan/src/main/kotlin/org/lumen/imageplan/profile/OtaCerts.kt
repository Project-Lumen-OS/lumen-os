// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.CRC32
import org.lumen.imageplan.PyText

/**
 * The otacerts.zip of a system image: the certificates whose updates the system takes. They are public and lie in the repository, and `certs` of a model names its own (in the
 * table installer, or in catalog for a model that the installer does not know). Two files with the same certificates have the same bytes: no compression, one fixed time.
 */
internal object OtaCerts {
    /** The names of the certificates of [model], none for one that has no keys of its own yet. */
    fun of(model: TreeModel): List<String> = PyText.words(listOf("installer", "catalog").firstNotNullOfOrNull { model[it, "certs"] }.orEmpty())

    /** A file with the [certificates], which are texts by the names of their files. */
    fun zip(certificates: List<Pair<String, String>>): ByteArray = stored(certificates.map { (name, text) ->
        require("PRIVATE KEY" !in text) { "$name has a private key, only a certificate belongs here" }
        name.substringAfterLast('/') to text.encodeToByteArray()
    })

    /** A ZIP file with [entries] as they are, regular files with the mode 0644 of 1 January 2009. */
    private fun stored(entries: List<Pair<String, ByteArray>>): ByteArray {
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

    private fun record(size: Int, fill: ByteBuffer.() -> Unit): ByteArray = ByteBuffer.allocate(size).order(LITTLE_ENDIAN).apply(fill).array()

    private const val DATE = ((2009 - 1980 shl 9) or (1 shl 5) or 1).toShort()
    private const val UNIX: Byte = 3
    private const val MODE = 420 // 0644

    /** Arguments: the checkout and a directory, which gets `devices/<model>/image/otacerts.zip`, the place that the tables of the images name. */
    @JvmStatic
    fun main(args: Array<String>) {
        val (root, out) = args.map(Path::of)
        val read = ModelTree.reader(root)
        // a model that is gone leaves nothing
        out.resolve("devices").toFile().deleteRecursively()
        val owners = HashMap<String, String>()
        for (model in ModelTree(read).models(ModelTree.folders(root))) {
            val certificates = of(model).map { it to (read(it) ?: throw TreeRefused(model.own.file, "no certificate $it")) }.ifEmpty { continue }
            // nobody's updates are taken by the projector of another model
            owners.put(certificates.first().second, model.id)?.let { throw TreeRefused(model.own.file, "$it has the certificate ${certificates.first().first} too") }
            val file = out.resolve("devices/${model.id}/image/otacerts.zip")
            Files.createDirectories(file.parent)
            Files.write(file, zip(certificates))
        }
        println("OTA CERTS ${owners.size} models")
    }
}
