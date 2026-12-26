// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

/**
 * What the image of a model gets beside its base and its packages, row by row in the order in which the rows work (image-plan/layer/FORMAT.md). It is made of the recipes and
 * committed, and `check` refuses one that is not what the recipes give, so a check of the sources asks the plan and not the recipes. [name] is its place in the checkout.
 */
class PlanFile(val name: String, text: String) {
    class Row internal constructor(private val cells: List<String>) {
        val operation get() = cells[0]
        val by get() = cells[1]
        val path get() = cells[2].trim('/')
        /** The files of this tree and of the build that the row takes. */
        val sources: List<String> get() = cells[3].split(',').filter { it != "-" }
        val value get() = cells[4]
        /** Operation, by, path and source, as they stand in a recipe. */
        val first: List<String> get() = cells.take(4)
    }

    val model: String = name.substringAfterLast('/').removeSuffix(".tsv")
    private val lines = text.removeSuffix("\n").split('\n')
    private val head = lines.indexOf(COLUMNS).also { if (lines.first() != FORMAT || it < 0 || it == lines.lastIndex) throw ModelRefused(name, "no plan") }
    private val facts = lines.subList(1, head).map { it.substringBefore('\t') to it.substringAfter('\t', "") }
    val flags: Set<String> = facts.filter { it.first == "flag" }.map { it.second }.toSet()
    /** The facts of the model that the recipe takes, `word.` left out before the names of those that belong to one recipe. */
    val words: Map<String, String> = facts.filter { it.first != "flag" }.associate { (key, said) -> key.removePrefix("word.") to said }
    val rows: List<Row> = lines.drop(head + 1).map { Row(it.split('\t')) }
    /** Each file of this tree that the image gets, by its place there. What the build makes or fetches is none. */
    val files: Map<String, String> = rows.filter { it.operation == "file" }.associate { it.path to it.sources.single() }.filterValues(::ours)
    /** The init files of this tree that the image gets, and what a row puts behind one of them. */
    val inits: List<String> = rows.filter { it.operation in setOf("file", "append") && it.path.endsWith(".rc") }.flatMap { it.sources }.filter(::ours).distinct()
    fun edited(by: String): Boolean = rows.any { it.operation == "edit" && it.by == by }

    private fun ours(source: String) = !source.startsWith("made/") && !source.startsWith("inputs/")

    private companion object {
        const val FORMAT = "layer-plan\t2"
        const val COLUMNS = "operation\tby\tpath\tsource\tvalue\tmode\tuid\tgid\tlabel"
    }
}
