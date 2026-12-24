// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.IOException
import java.io.OutputStream
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.CheckedOutputStream
import java.util.zip.ZipFile

/**
 * Compressed modules of the base, unpacked. A .capex holds the signed .apex as it is in one entry. Android would unpack each of them
 * at the first start, which is too late for the watchdog of a slow 32-bit device.
 */
internal object LayerEditApex {
    private const val PACKED = ".capex"
    private const val PLAIN = ".apex"
    private const val ENTRY = "original_apex"

    /** Every packed module directly in [directory] with the place of the plain one. It takes owner and label of the packed file and mode 0644. */
    fun places(directory: String, paths: Set<String>): Map<String, String> {
        val packed = paths.filter { it.endsWith(PACKED) && it.substringBeforeLast('/', "") == directory }.sorted()
        layerDemand(packed.isNotEmpty()) { "modules: none is packed" }
        val places = packed.associateWith { it.removeSuffix(PACKED) + PLAIN }
        for (plain in places.values) layerDemand(plain !in paths) { "modules: ${plain.substringAfterLast('/')} is there twice" }
        return places
    }

    /** Writes the plain module of [packed] and gives its length. The modules are big, so none of them is held in memory. */
    fun unpack(packed: Path, to: OutputStream): Long {
        val name = packed.fileName
        return try {
            ZipFile(packed.toFile()).use { zip ->
                val entry = zip.entries().asSequence().filter { it.name == ENTRY }.toList().singleOrNull() ?: layerRefuse("$name: not one $ENTRY")
                val sum = CRC32()
                val length = zip.getInputStream(entry).use { it.transferTo(CheckedOutputStream(to, sum)) }
                layerDemand(length > 0 && length == entry.size && sum.value == entry.crc) { "$name: damaged $ENTRY" }
                length
            }
        } catch (_: IOException) {
            layerRefuse("$name: not a readable module")
        }
    }
}
