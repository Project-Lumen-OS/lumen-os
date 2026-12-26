// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.ZipFile
import org.lumen.imageplan.ext4reader.Ext4Limits
import org.lumen.imageplan.ext4reader.Ext4Reader
import org.lumen.imageplan.ext4reader.Ext4Refusal
import org.lumen.imageplan.ext4reader.Ext4Type
import org.lumen.imageplan.paxreader.PaxReaderArray

/** A file out of a module of the base. A plain .apex is a zip with a file system in one entry, which is read without a mount. */
internal object LayerPayload {
    private const val ENTRY = "apex_payload.img"
    private const val MAX_PAYLOAD = 64 shl 20
    private const val MAX_FILE = 16L shl 20

    /** [path] is relative to the root of the module. */
    fun file(module: Path, path: String): ByteArray {
        val name = "${module.fileName}"
        val raw = payload(name, module)
        return try {
            val reader = Ext4Reader(PaxReaderArray(raw), Ext4Limits(image = MAX_PAYLOAD.toLong()))
            val inode = reader.read().names.singleOrNull { it.path == path }?.inode ?: layerRefuse("$name: no $path in it")
            layerDemand(inode.type == Ext4Type.REGULAR && inode.size in 1..MAX_FILE) { "$name: $path is no file that can be used" }
            ByteArrayOutputStream(inode.size.toInt()).also { out -> reader.stream(inode) { bytes, count -> out.write(bytes, 0, count) } }.toByteArray()
        } catch (refusal: Ext4Refusal) {
            layerRefuse("$name: ${refusal.reason} in its file system")
        }
    }

    private fun payload(name: String, module: Path): ByteArray = try {
        ZipFile(module.toFile()).use { zip ->
            val entry = zip.entries().asSequence().filter { it.name == ENTRY }.toList().singleOrNull() ?: layerRefuse("$name: not one $ENTRY")
            layerDemand(entry.size in 1..MAX_PAYLOAD) { "$name: a payload of ${entry.size} bytes" }
            val bytes = zip.getInputStream(entry).use { it.readNBytes(MAX_PAYLOAD + 1) }
            layerDemand(bytes.size.toLong() == entry.size && CRC32().apply { update(bytes) }.value == entry.crc) { "$name: damaged payload" }
            bytes
        }
    } catch (_: IOException) {
        layerRefuse("$name: not a readable module")
    }
}
