// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/**
 * The block of properties that a recipe of its own makes for the property files of a base, and the single lines that it rewrites
 * there. A recipe may do only one of the two. A row has a condition, an operation and arguments. [files] are the files that the rows
 * name, [words] fill {WORD}, [flags] answer the conditions: a comma is an and, a bar an or, ! a not. The bar binds first, as every recipe
 * has it. In the tables it binds last, see [LayerModel.holds], so the two are not one function.
 */
internal class LayerBlockInputs(val recipe: ByteArray, val files: Map<String, ByteArray>, val words: Map<String, String>, val flags: Set<String>) {
    constructor(recipe: ByteArray, files: Map<String, ByteArray>, given: LayerGiven) : this(recipe, files, given.names, given.flags)
}

internal object LayerEditBlock {
    const val TREE = "{sys}/"
    /** The property file of the row that starts the recipe. */
    const val OUT = "{out}"
    /** Two places and no words: the property files of the base and the new block. */
    val places = setOf("sys", "out")
    private const val SOURCE_COMMIT = "ro.lumen.source_commit"
    private val lineBased = setOf(RegexOption.MULTILINE, RegexOption.UNIX_LINES)

    /**
     * [tree] are the property files of the base by their place below the system directory. A block that the recipe writes to {out} is
     * appended to [target]. Gives the changed files.
     */
    fun apply(inputs: LayerBlockInputs, tree: Map<String, ByteArray>, target: String): Map<String, ByteArray> {
        val work = Work(inputs, tree, target)
        for ((number, line) in layerRows("block recipe", inputs.recipe)) {
            val cells = line.split('\t')
            layerDemand(cells.size >= 2) { "block recipe line $number: not a condition and an operation" }
            if (holds(cells[0], inputs.flags)) work.step("block recipe line $number", cells[1], cells.drop(2))
        }
        return work.result()
    }

    private fun holds(condition: String, flags: Set<String>) = condition == "*" ||
        condition.split(',').all { term -> term.split('|').any { if (it.startsWith("!")) it.drop(1) !in flags else it in flags } }

    private class Work(private val inputs: LayerBlockInputs, private val tree: Map<String, ByteArray>, private val target: String) {
        private val words = inputs.words.toMutableMap()
        private val texts = tree.mapValues { (path, bytes) -> layerText(path, bytes) }.toMutableMap()
        private val block = mutableListOf<String>()
        private val added = mutableMapOf<String, MutableList<String>>()
        private lateinit var where: String

        fun step(where: String, operation: String, a: List<String>) {
            this.where = where
            val step = LayerBlockStep.of(operation) ?: layerRefuse("$where: unknown operation $operation")
            layerDemand(a.size in step.arguments) { "$where: another number of arguments for $operation" }
            fun message(at: Int, other: String) = a.getOrNull(at)?.let(::filled) ?: other
            when (step) {
                LayerBlockStep.LET -> { words[a[0]] = filled(a.getOrElse(1) { "" }) }
                LayerBlockStep.ABOUT -> { words[a[0]] = LayerEditProps.about(filled(a[1])) }
                LayerBlockStep.LINE -> { add(operation, listOf(filled(a.getOrElse(0) { "" }))) }
                LayerBlockStep.ROWS -> { add(operation, rows(a[0], a.getOrNull(1))) }
                LayerBlockStep.TEXT -> { add(operation, whole(a[0])) }
                LayerBlockStep.OTA -> { add(operation, LayerEditUpdate.channel(file(a[0]), filled(a[1]))) }
                LayerBlockStep.REQUIRE -> { layerDemand(filled(a[0]) in block) { "$where: ${message(1, "no line ${filled(a[0])}")}" } }
                LayerBlockStep.FORBID -> { pattern(a[0]).let { rule -> layerDemand(block.none { rule.matchesAt(it, 0) }) { "$where: ${message(1, "a line that may not be there")}" } } }
                LayerBlockStep.UNIQUE -> { unique(a[0], a.getOrNull(1)) }
                LayerBlockStep.EMIT -> { emit(a[0], a[1]) }
                LayerBlockStep.SETLINE -> { replace(place(a[1 - 1]), a[1], a[2], a[3]) }
                LayerBlockStep.FORBID_IN -> {
                    val rule = pattern(a[0], lineBased)
                    for (path in a.drop(2).map(::below)) layerDemand(texts[path]?.let(rule::containsMatchIn) != true) { "$where: ${filled(a[1])}" }
                }
                LayerBlockStep.EXPERIMENTS, LayerBlockStep.EXPLINES, LayerBlockStep.PRINT -> layerDemand(inputs.flags.none { it.startsWith("exp") }) { "$where: experiments" }
            }
        }

        fun result(): Map<String, ByteArray> {
            layerDemand(block.isEmpty()) { "block recipe: ${block.size} lines that go nowhere" }
            val changed = texts.mapValues { it.value.encodeToByteArray() }.filter { (path, bytes) -> !bytes.contentEquals(tree.getValue(path)) }
            layerDemand(changed.isNotEmpty()) { "block recipe: changes nothing" }
            return changed
        }

        private fun add(operation: String, lines: List<String>) {
            for (line in lines) layerDemand('\n' !in line && !line.startsWith("$SOURCE_COMMIT=")) { "$where: a line break, or $SOURCE_COMMIT set by hand" }
            block += lines
            added.getOrPut(operation) { mutableListOf() } += lines
        }

        private fun file(name: String): ByteArray = filled(name).let { inputs.files[it] ?: layerRefuse("$where: no file $it") }

        /** The lines that say something and do not begin with [drop]. */
        private fun rows(name: String, drop: String?): List<String> {
            val rule = drop?.let(::pattern)
            return layerText(name, file(name)).split('\n').filter { !it.startsWith("#") && it.isNotEmpty() && rule?.matchesAt(it, 0) != true }
        }

        private fun whole(name: String): List<String> = layerText(name, file(name)).split('\n').also { layerDemand(it.last().isEmpty()) { "$where: $name has no last line end" } }.dropLast(1)

        private fun unique(operation: String, message: String?) {
            for (line in added[operation].orEmpty()) {
                val key = line.substringBefore('=') + "="
                layerDemand(line in block && block.count { it.startsWith(key) } == 1) { "$where: " + (message?.let(::filled) ?: "not once: %s").replace("%s", line) }
            }
        }

        private fun emit(mode: String, path: String) {
            val to = when {
                mode == "write" && path == OUT -> target.also { layerDemand(it in texts) { "$where: no $it in the base" } }
                mode == "append" -> place(path)
                else -> layerRefuse("$where: emit $mode $path")
            }
            val before = texts.getValue(to)
            layerDemand(before.endsWith("\n")) { "$where: $to has no last line end" }
            texts[to] = before + block.joinToString("") { "$it\n" }
            block.clear()
            added.clear()
        }

        private fun replace(path: String, find: String, text: String, count: String) {
            val rule = pattern(find, lineBased)
            val found = rule.findAll(texts.getValue(path)).count()
            layerDemand(found > 0 && "$found" == count) { "$where: $found lines, not $count" }
            val line = filled(text)
            texts[path] = rule.replace(texts.getValue(path)) { line }
        }

        private fun below(path: String): String {
            layerDemand(path.startsWith(TREE)) { "$where: a file outside of the system directory" }
            return filled(path.removePrefix(TREE))
        }

        private fun place(path: String) = below(path).also { layerDemand(it in texts) { "$where: no $it in the base" } }

        private fun filled(text: String) = layerPut(text) { words[it] ?: layerRefuse("$where: nobody fills {$it}") }

        private fun pattern(text: String, options: Set<RegexOption> = emptySet()) = try {
            Regex(text, options)
        } catch (_: IllegalArgumentException) {
            layerRefuse("$where: no pattern")
        }
    }
}
