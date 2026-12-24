// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Planner

/**
 * What the tables in layer/ give for every model, written for a person who looks at a change of them: plans/<model>.tsv with every word resolved, in the form of the reviewed
 * ones in layer/plans/, and apps.tsv with the application plan of every stock. Nothing here writes into the module.
 * Arguments: module directory, a new directory.
 */
fun main(args: Array<String>) {
    require(args.size == 2) { "BLOCKED: module and directory required" }
    val module = Path.of(args[0])
    val out = Files.createDirectory(Path.of(args[1]))
    val tables = LayerTables.load(module.resolve("layer"))
    val planner = Planner.load(module.resolve("registry.toml"))
    val apps = mutableListOf<List<Any?>>()
    for (model in tables.models.keys) {
        val plan = tables.resolve(model)
        val layouts = layerLayouts(planner, model)
        for (layout in layouts) layout.entries.mapTo(apps) { listOf(model, layout.declaration.stock, layout.identity, it.app, it.path) + it.attributes.run { listOf(mode, uid, gid, label) } }
        out.resolve(LayerTables.planFile(model)).let { Files.createDirectories(it.parent); Files.writeString(it, plan.text) }
        // A build refuses these. Here they stand beside the text, for the person who has just changed a table.
        LayerContract.problems(plan).forEach { println("PROBLEM $it") }
        println("LAYER $model recipe=${plan.recipe} rows=${plan.rows.size} inputs=${plan.inputs.size} " + LayerState.entries.joinToString(" ") { state -> "${state.word}=${plan.left.count { it.state == state }}" })
    }
    Files.writeString(out.resolve("apps.tsv"), apps.joinToString("") { it.joinToString("\t", postfix = "\n") })
}

/** The application plan of every stock of a model that an image can be made for. */
internal fun layerLayouts(planner: Planner, model: String): List<AppLayout> =
    planner.registry.matrix().filter { it.profile.id == model }.map { it.stock }.also { layerNeed(it.isNotEmpty(), LayerIssue.MODEL, "$model has no stock in the registry") }.map { AppLayout.resolve(planner, model, it) }
