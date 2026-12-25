// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/**
 * What a text among the inputs takes from outside: the [words], the operations that it [asks] and the [files] that it reads, each with the condition under which it does so, "*" if it always does.
 * [release] are the property files into which it writes the release name or in which it looks for it. All of it is read out of the text, see [LayerTexts].
 */
internal data class LayerUses(val text: LayerText, val words: Map<String, String>, val asks: Map<String, String> = emptyMap(), val files: Map<String, String> = emptyMap(), val release: Map<String, String> = emptyMap(), /** Every flag that a condition of it names. */ val flags: Set<String> = emptySet()) {
    companion object {
        /** The file of the row that names the text. */
        const val OWN = "."
    }
}

/** A row of a text with operations. [at] is the text and the line. */
internal class LayerLine(val at: String, val condition: String, val operation: String, val arguments: List<String>)

/** Reads these uses out of a text, and refuses a row that no function could answer. The functions that work with a text take its rows from here too, so nobody reads them in a second way. */
internal object LayerTexts {
    private val marked = Regex("@([A-Za-z_]+)@")
    private val operations: Map<LayerText, Map<String, LayerAsk>> = mapOf(LayerText.CHECK to LayerQuestion.entries, LayerText.BLOCK to LayerBlockStep.entries).mapValues { (_, all) -> all.associateBy { it.word } }

    /** The operations that the module knows in a [text], null if it has none of its own. */
    fun known(text: LayerText): Set<String>? = operations[text]?.keys

    /** Condition, operation and arguments of each row. An operation that nobody knows is no fault here: whoever asks it for a model names it. */
    fun rows(text: LayerText, name: String, bytes: ByteArray): List<LayerLine> = layerRows(name, bytes).map { (number, line) ->
        val cells = line.split('\t')
        val at = "$name line $number"
        layerDemand(cells.size >= 2 && LayerModel.condition.matches(cells[0])) { "$at: not a condition and an operation" }
        operations.getValue(text)[cells[1]]?.let { layerDemand(cells.size - 2 in it.arguments) { "$at: another number of arguments for ${cells[1]}" } }
        LayerLine(at, cells[0], cells[1], cells.drop(2))
    }

    fun read(text: LayerText, name: String, bytes: ByteArray): LayerUses {
        if (text == LayerText.EDITS) return LayerUses(text, layerRows(name, bytes).flatMap { (_, line) -> marked.findAll(line).map { it.groupValues[1] } }.associateWith { "*" }, release = LayerEditProps.places(name, bytes, LayerPlaces.VERSION).associateWith { "*" })
        val (words, asks, files, release) = List(4) { mutableListOf<Pair<String, String>>() }
        for (row in rows(text, name, bytes)) {
            val ask = operations.getValue(text)[row.operation]
            asks += row.operation to row.condition
            (row.arguments.flatMap(::layerNames) + listOfNotNull(ask?.takes?.spelled(text))).mapTo(words) { it to row.condition }
            ask?.file(row.arguments)?.let { files += it to row.condition }
            ask?.place(row.arguments, LayerPlaces.VERSION)?.let { release += it to row.condition }
        }
        return LayerUses(text, conditions(words), conditions(asks), conditions(files), conditions(release), asks.flatMap { layerFlags(it.second) }.toSet())
    }

    /** All conditions of one name as one. A flag and its opposite are always. */
    private fun conditions(found: List<Pair<String, String>>) = found.groupBy({ it.first }, { it.second }).mapValues { (_, all) -> if ("*" in all || all.any { ',' !in it && "!$it" in all }) "*" else all.distinct().sorted().joinToString("|") }
}
