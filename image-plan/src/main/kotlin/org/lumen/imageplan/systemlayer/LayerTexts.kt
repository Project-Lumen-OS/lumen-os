// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer


/**
 * What a text among the inputs takes from outside: the [words], the operations that it [asks], the [files] that it reads and the other [checks] that it includes, each with the
 * condition under which it does so. The condition is about the flags of a model, "*" if it always does or if nobody can say before the build. A file of which nobody can say it
 * has [OPEN] there. [release] are the property files into which it writes the release name or in which it looks for it. All of it is read out of the text, see [LayerTexts].
 */
internal data class LayerUses(val text: LayerText, val words: Map<String, String>, val asks: Map<String, String> = emptyMap(), val files: Map<String, String> = emptyMap(), /** Each of them is a text too. */ val checks: Map<String, String> = emptyMap(), val release: Map<String, String> = emptyMap()) {
    /** In four words, for a person. */
    val cells get() = listOf(text.word, cell(words), cell(asks), cell(files + checks.mapKeys { INCLUDED + it.key } + release.mapKeys { RELEASE + it.key }))

    companion object {
        /** The check works out by itself whether it needs the file. */
        const val OPEN = "?"
        /** In front of a file whose rows belong to the check. */
        private const val INCLUDED = "+"
        /** In front of a property file below the system directory, or of [LayerEditBlock.OUT]. */
        private const val RELEASE = "@"
        private fun cell(all: Map<String, String>) = all.toSortedMap().map { (name, condition) -> if (condition == "*") name else "$name:$condition" }.joinToString(" ").ifEmpty { "-" }
    }
}

/** What a check has made before it includes another one, which goes on with it: its [flags], and its [words], each with the conditions of the rows that make it. [condition] is the one of the row that includes. */
internal class LayerAbove(val condition: String = "*", val flags: Set<String> = emptySet(), val words: Map<String, List<String>> = emptyMap())

/** A text after somebody has read it. [checks] are the names of the ones that it includes, each time that it does so. */
internal class LayerReading(val uses: LayerUses, val checks: List<Pair<String, LayerAbove>> = emptyList())

/**
 * Reads these uses out of a text, and refuses a row that no function could answer: with another number of arguments, an argument that has to be one of a few words and is not, or a flag that
 * no row before it makes. The functions that work with a text refuse all of that too, but only when a tree is there.
 */
internal object LayerTexts {
    private val marked = Regex("@([A-Za-z_]+)@")
    private val operations: Map<LayerText, Map<String, LayerAsk>> = mapOf(LayerText.CHECK to LayerQuestion.entries + LayerSilence.entries, LayerText.PUBLIC to LayerPublicQuestion.entries, LayerText.BLOCK to LayerBlockStep.entries)
        .mapValues { (_, all) -> all.associateBy { it.word } }

    private class Row(val at: String, val condition: String, val operation: String, val arguments: List<String>)

    /** The operations that the module knows in a [text], null if it has none of its own. */
    fun known(text: LayerText): Set<String>? = operations[text]?.keys

    fun read(text: LayerText, name: String, bytes: ByteArray, above: LayerAbove = LayerAbove()): LayerReading {
        if (text == LayerText.EDITS) return LayerReading(LayerUses(text, layerRows(name, bytes).flatMap { (_, line) -> marked.findAll(line).map { it.groupValues[1] } }.associateWith { "*" }, release = LayerEditProps.places(name, bytes, LayerPlaces.VERSION).associateWith { "*" }))
        val rows = layerRows(name, bytes).map { (number, line) ->
            val cells = line.split('\t')
            layerDemand(cells.size >= 2) { "$name line $number: not a condition and an operation" }
            Row("$name line $number", cells[0], cells[1], cells.drop(2))
        }
        val known = operations.getValue(text)

        // The flags of a recipe for a block are the ones of the model, and any other text makes its own.
        val model = if (text == LayerText.BLOCK) null else model(rows, known)
        val flags = above.flags.toMutableSet()
        val words = above.words.mapValues { it.value.toMutableList() }.toMutableMap()
        val (needs, asks, files, checks, release) = List(5) { mutableListOf<Pair<String, String>>() }
        // The conditions of the lines with the release name in a block that nothing has put into a file yet.
        val waiting = mutableListOf<String>()
        val included = mutableListOf<Pair<String, LayerAbove>>()
        for (row in rows) {
            val ask = known[row.operation]
            ask?.arguments?.let { layerDemand(row.arguments.size in it) { "${row.at}: another number of arguments" } }
            ask?.wrong(row.arguments)?.let { layerRefuse("${row.at}: $it") }
            val terms = if (row.condition == "*") emptyList() else row.condition.split(',')
            // Nobody looks at the condition of a row that asks nothing.
            if (model != null && !(ask is LayerSilence && ask.kind != LayerSilence.Kind.TEST)) (terms + ask?.flags(row.arguments).orEmpty()).firstOrNull { it.removePrefix("!") !in flags }?.let { layerRefuse("${row.at}: no flag $it") }
            // Without the terms that nobody can answer yet it holds for every model that can get there. In the recipe of a block "|" binds first, and nobody has needed both signs in one condition there.
            val condition = if (model != null) terms.filter { it.removePrefix("!") in model }.joinToString(",").ifEmpty { "*" } else if (',' in row.condition && '|' in row.condition) "*" else row.condition
            asks += row.operation to condition
            if (ask?.fills != false) needs += (row.arguments.flatMap(::layerNames) + ask?.names(row.arguments).orEmpty()).filterNot { it in LayerEditBlock.places && text == LayerText.BLOCK || covered(words[it].orEmpty(), "${above.condition},${row.condition}") }.map { it to condition }
            for (file in ask?.files(row.arguments).orEmpty()) {
                if (ask == LayerQuestion.INCLUDE) { checks += file to condition; included += file to LayerAbove(row.condition, flags.toSet(), words.mapValues { it.value.toList() }) }
                else files += file to if (model != null && terms.any { it.removePrefix("!") !in model }) LayerUses.OPEN else condition
            }
            ask?.place(row.arguments, LayerPlaces.VERSION)?.let { release += it to condition }
            if (ask == LayerBlockStep.LINE && row.arguments.firstOrNull()?.substringBefore('=') == LayerPlaces.VERSION) waiting += condition
            if (ask == LayerBlockStep.EMIT) { waiting.mapTo(release) { row.arguments[1].removePrefix(LayerEditBlock.TREE) to it }; waiting.clear() }
            when (ask?.makes) {
                LayerMakes.WORD -> words.getOrPut(row.arguments[0]) { mutableListOf() } += row.condition
                // Made again it can have another answer, so what was made under the old one is not sure to be there.
                LayerMakes.FLAG -> row.arguments[0].let { flag -> if (!flags.add(flag)) for (all in words.values) all.removeAll { flag in it.split(',', '|').map { term -> term.removePrefix("!") } } }
                LayerMakes.NOTHING, null -> {}
            }
        }
        return LayerReading(LayerUses(text, conditions(needs), conditions(asks), conditions(files), conditions(checks), conditions(release)), included)
    }

    /** All conditions of one name as one. A flag and its opposite are always. */
    private fun conditions(found: List<Pair<String, String>>) = found.groupBy({ it.first }, { it.second }).mapValues { (_, all) -> if (always(all)) "*" else all.filter { it != LayerUses.OPEN }.distinct().sorted().joinToString("|").ifEmpty { LayerUses.OPEN } }
    private fun always(all: List<String>) = "*" in all || all.any { ',' !in it && "!$it" in all }

    /** Whether one of the rows [made] with these conditions holds wherever a row with the condition [used] does. "a|b" does where "a" does. */
    private fun covered(made: List<String>, used: String): Boolean {
        fun terms(condition: String) = condition.split(',').filter { it != "*" }.map { it.split('|').toSet() }
        return always(made) || made.any { one -> terms(one).all { term -> terms(used).any(term::containsAll) } }
    }

    /** The flags of a check that are those of the model: one row, always asked, that looks for this very flag. Any other one is known when the check runs. */
    private fun model(rows: List<Row>, known: Map<String, LayerAsk>): Set<String> = rows.filter { known[it.operation]?.makes == LayerMakes.FLAG }.groupBy { it.arguments.firstOrNull().orEmpty() }
        .filter { (flag, all) -> all.singleOrNull()?.run { listOf(condition, operation) + arguments } == listOf("*", LayerQuestion.FLAG.word, flag, LayerTerm.FLAGS.spelled(LayerText.CHECK), "(.*,)?$flag(,.*)?") }.keys
}
