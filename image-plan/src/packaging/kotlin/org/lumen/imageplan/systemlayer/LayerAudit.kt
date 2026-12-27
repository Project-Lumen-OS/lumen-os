// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.systemlayer.LayerIssue.*

/**
 * What no plan asks of the [tables]: every file in layer/ is a known table, every table and row is used by some model, every word of a model by the
 * rows, texts or facts of some model with its recipe, and every condition asks for something that a model can have. A row that nobody takes says nothing, and nobody would hear of it.
 */
internal class LayerAudit(private val tables: LayerTables) {
    private val models = tables.models.values
    private val recipes = models.map { it.recipe }.toSortedSet()
    private val flags = models.flatMap { it.flags }.toSet()
    private val parts = sortedSetOf<String>()
    private val taken = mutableSetOf<LayerTable.Line>()
    /** The words that the rows of each model name. */
    private val named = mutableMapOf<String, MutableSet<String>>()

    /** Gives the paths of the tables below layer/. */
    fun ask(): Set<String> {
        for (recipe in recipes) note("recipes", recipe, models.filter { it.recipe == recipe })
        val used = recipes.map { tables.table("recipes", it) } + parts.map { tables.table("parts", it) }
        rows(used)
        words()
        (tables.bases.keys - models.map { it.base.name }.toSet()).firstOrNull()?.let { unused("bases.tsv $it") }
        return files().also { signers(); conditions(used) }
    }

    private fun unused(what: String): Nothing = throw LayerRefused(UNUSED, what)

    /** Follows a table and the parts that it includes, for the models that get there. */
    private fun note(kind: String, name: String, by: List<LayerModel>) {
        val table = tables.table(kind, name)
        for (model in by) named.getOrPut(model.id) { mutableSetOf() } += table.rows.filter { model.holds(it.condition) }.flatMap { row -> row.cells.values.flatMap(::layerNames) }
        for (line in table.rows) {
            val own = by.filter { it.holds(line.condition) }.groupBy { if (line.has("source")) it.expand(line["source"], table.at) else "" }
            if (own.isNotEmpty()) taken += line
            if (line.operation == null) for ((source, takers) in own) { parts += source; note("parts", source, takers) }
        }
    }

    private fun rows(used: List<LayerTable>) {
        for (table in used) table.rows.firstOrNull { it !in taken }?.let { unused("${table.at} line ${it.line}: no model takes this row") }
        // The list that says for each recipe what its images leave out of the base.
        for (table in used) for (line in table.rows) if (line.operation == LayerOperation.REMOVE && line.has("source"))
            LayerDebloat.read(tables.files.read(LayerInput(line["source"]))).wrong(recipes)?.let { unused("${table.at} line ${line.line}: $it") }
    }

    /** A family can bring a word along that one of its models leaves, but none that every model of the recipe leaves. */
    private fun words() {
        for (same in models.groupBy { it.recipe }.values) {
            val taken = same.flatMap(::takes).toSet()
            val idle = same.flatMap { model -> (model.words.keys - taken).sorted().map { "${LayerFact.WORD}$it of ${model.id}" } }
            if (idle.isNotEmpty()) unused("${idle.joinToString(", ")}: no row, text or fact of the recipe takes it")
        }
    }

    /** Every word that a model needs, also inside of another one. */
    private fun takes(model: LayerModel): Set<String> {
        // The packer of ext4 and the check of its image take these two, and the UUID stands there as it is.
        val image = if (model.ext4) listOf(LayerTerm.HASH_SEED.table!!, LayerTerm.RESERVE.table!!) else emptyList()
        val asked = named[model.id].orEmpty() + image + listOfNotNull(model.uuid, model.tag, model.epoch).flatMap(::layerNames)
        return generateSequence(asked.toSet()) { names -> (names + names.flatMap { layerNames(model.words[it].orEmpty()) }).takeIf { it != names } }.last()
    }

    private fun files(): Set<String> {
        val wanted = setOf("FORMAT.md", "bases.tsv", LayerTables.DUTIES, LayerTables.LEFT) + models.map { LayerTables.planFile(it.id) } + recipes.map { "recipes/$it.tsv" } + parts.map { "parts/$it.tsv" }
        val found = tables.files()
        (found - wanted - LayerTables.SIGNING).minOrNull()?.let { unused("$it is no known table") }
        (wanted - found).minOrNull()?.let { throw LayerRefused(FILE, it) }
        return found
    }

    private fun signers() {
        tables.signers.firstOrNull { it.recipe !in recipes }?.let { unused("${LayerTables.SIGNING} line ${it.line}: no model has the recipe ${it.recipe}") }
        for (model in models) for (row in tables.signers(model.recipe)) if (row.found != LayerSigner.MODULE)
            row.certificate(model.id)?.let { layerNeed(tables.files.knows(it), FILE, "${LayerTables.SIGNING} line ${row.line}: $it") }
    }

    /** A flag that is written wrong switches rows off, or it does nothing at all. */
    private fun conditions(used: List<LayerTable>) {
        fun known(at: String, asked: Set<String>) = (asked - flags).minOrNull()?.let { unused("$at: no model has the flag $it") }
        fun row(at: String, recipe: String, condition: String) {
            layerNeed(models.any { it.recipe == recipe && it.holds(condition) }, UNUSED, "$at: no model takes this row")
            known(at, layerFlags(condition))
        }
        for (one in tables.duties) row("${LayerTables.DUTIES} line ${one.line}", one.recipe, one.condition)
        for (one in tables.left) row("${LayerTables.LEFT} line ${one.line}", one.recipe, one.condition)
        for (table in used) for (line in table.rows) known("${table.at} line ${line.line}", layerFlags(line.condition))
        for (model in models) for ((file, uses) in tables.resolve(model.id).uses) known(file, uses.flags)
    }
}
