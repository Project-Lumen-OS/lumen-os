// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import org.lumen.imageplan.systemlayer.LayerEditorsPlay6
import org.lumen.imageplan.systemlayer.LayerTables

/**
 * Which packages the layer of a model wants to have compiled code for, with their places on the device. The compiled files themselves are not asked for: this is how they are made.
 * Arguments: module directory, order, pair, the table to write.
 */
fun main(args: Array<String>) {
    require(args.size == 4) { "BLOCKED: module, order, pair and table required" }
    val (module, pair) = Path.of(args[0]) to args[2]
    val order = PackOrder.read(module, Path.of(args[1]))
    val packages = PackPackages(order.packages).run { of(assigned(PackRegistry.load(module).planner), pair) }
    val places = LayerTables.load(module.resolve("layer"), order.files).resolve(pair.substringBefore('-')).rows.filter { it.editor == LayerEditorsPlay6.COMPILED }.map { LayerEditorsPlay6.packageOf(it.path!!) }.distinct()
    require(places.isNotEmpty()) { "BLOCKED: the layer of $pair has no compiled code" }
    val byApp = packages.apks.associateBy { it.app }
    val byPlace = packages.layout.entries.associateBy { it.path }
    val rows = places.map { place ->
        val apk = byApp.getValue(requireNotNull(byPlace[place]) { "BLOCKED: the application plan has no package at $place" }.app)
        "/system/$place\t${apk.file}\t${apk.pin}\n"
    }
    Files.writeString(Path.of(args[3]), "place\tfile\tsha256\n" + rows.joinToString(""), CREATE_NEW)
    println("COMPILE $pair packages=${rows.size}")
}
