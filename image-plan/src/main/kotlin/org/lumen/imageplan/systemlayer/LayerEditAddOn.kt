// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.Payload
import org.lumen.imageplan.SYSTEM
import org.lumen.imageplan.above
import org.lumen.imageplan.inSystem

/**
 * The place for a separate add-on partition, which a program of the layer lays over some directories at the start. The [list] of that
 * program names the files of the add-on. No file of the add-on is in the image or in the list, only names, sizes and hashes.
 */
internal object LayerEditAddOn {
    private val overlaid = listOf("product", "system_ext/priv-app", "system_ext/etc/permissions", "app", "etc/permissions", "etc/sysconfig")
    private val linked = listOf("product", "system_ext")

    /**
     * Asks the finished tree. [nodes] are the paths of the partition. [packages] are the places below the system directory
     * that somebody else fills. Gives the number of listed files.
     */
    fun check(list: ByteArray, nodes: Map<String, Payload>, packages: Set<String> = emptySet()): Int {
        val name = "add-on list"
        for (path in overlaid) layerDemand(nodes[inSystem(path)] == Payload.Directory) { "$name: $path is not a directory" }
        for (path in linked) layerDemand(nodes[path] == Payload.Symlink("/${inSystem(path)}")) { "$name: /$path does not lead to /${inSystem(path)}" }
        layerDemand(inSystem("bin/unzip") in nodes) { "$name: no unzip" }
        val files = layerRows(name, list).map { (number, line) -> number to line.trim().split(Regex("[ \t]+")) }
            .filter { (_, words) -> words.size == 3 && !words[0].startsWith("zip=") }
        layerDemand(files.isNotEmpty()) { "$name: names no file" }
        for ((number, words) in files) {
            val path = inSystem(words[2].removePrefix("$SYSTEM/"))
            // A link above the path would hide what is really there.
            layerDemand(above(path).all { nodes[it] == null || nodes[it] == Payload.Directory }) { "$name line $number: not below directories" }
            layerDemand(path !in nodes && path.removePrefix("$SYSTEM/") !in packages) { "$name line $number: ${words[2]} is already in the image" }
        }
        return files.size
    }
}
