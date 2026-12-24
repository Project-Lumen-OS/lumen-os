// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.Path

/** What a removal list may never take out of a base. It is asked before the removal. */
internal object LayerEditKeep {
    private val module = Regex("(?:.*/)?([^/]+)\\.c?apex")

    /**
     * No module with jars on the class path, because every start would compile the system again. The compiled services of the base in
     * [services] name those modules. And no app that provisions the device. Only the one for work profiles may go.
     */
    fun check(list: ByteArray, services: Path) {
        val name = "removal list"
        val entries = layerText(name, list).split('\n').mapIndexed { at, line -> at + 1 to line.substringBefore('\t').trim() }
            .filter { (_, entry) -> entry.isNotEmpty() && !entry.startsWith("#") }
        layerDemand(Files.isRegularFile(services) && Files.size(services) > 0) { "$name: no compiled services in the base" }
        val named by lazy { Files.readAllBytes(services).toString(Charsets.ISO_8859_1) }
        for ((number, entry) in entries) {
            module.matchEntire(entry)?.run { groupValues[1] }?.let { module ->
                layerDemand("/apex/$module/" !in named) { "$name line $number: $module has jars on the class path" }
            }
            layerDemand("rovision" !in entry || "ManagedProvisioning" in entry) { "$name line $number: $entry provisions the device" }
        }
    }
}
