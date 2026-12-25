// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/**
 * What the images leave out of their base: platform/image/debloat.tsv, the one list for every recipe. A path is below the system directory, "*" in it stands for any part of a name, and
 * everything below it goes too. The recipes in the column `kept` keep it.
 */
internal class LayerDebloat private constructor(private val rows: List<Row>) {
    private class Row(val line: Int, val path: String, val kept: Set<String>) { val shape = Regex(path.split('*').joinToString("[^/]*") { Regex.escape(it) }) }

    /** The paths that an image of [recipe] loses out of all [paths] of its base. Every row has to be about something there, also one that the recipe keeps. */
    fun removed(recipe: String, paths: Set<String>): Set<String> {
        val found = rows.associateWith { row -> paths.filter(row.shape::matches).also { layerDemand(it.isNotEmpty()) { "$NAME line ${row.line}: not in the base: ${row.path}" } } }
        val all = found.values.flatten()
        val roots = all.toSet()
        fun above(path: String) = path.indices.filter { path[it] == '/' }.map { path.substring(0, it) }
        val twice = roots.filter { root -> all.count { it == root } > 1 || above(root).any(roots::contains) }
        layerDemand(twice.isEmpty()) { "$NAME: twice or inside another entry: ${twice.sorted()}" }
        val gone = found.filterKeys { recipe !in it.kept }.values.flatten().toSet()
        return paths.filterTo(sortedSetOf()) { it in gone || above(it).any(gone::contains) }
    }

    /** The rows that [recipe] keeps, the exceptions. */
    fun kept(recipe: String): List<String> = rows.filter { recipe in it.kept }.map { it.path }

    /** Why the list says something without a meaning, null if it does not: a recipe that nobody has, or a row that every one of [recipes] keeps. */
    fun wrong(recipes: Set<String>): String? = rows.firstNotNullOfOrNull { row ->
        (row.kept - recipes).minOrNull()?.let { "$NAME line ${row.line}: no model has the recipe $it" } ?: "$NAME line ${row.line}: every recipe keeps it".takeIf { row.kept == recipes }
    }

    companion object {
        private const val NAME = "removal list"
        private val head = listOf(listOf("layer-debloat", "1"), listOf("path", "kept", "why"))
        private val module = Regex("(?:.*/)?([^/]+)\\.c?apex")

        fun read(list: ByteArray): LayerDebloat {
            val lines = layerText(NAME, list).removeSuffix("\n").split('\n').map { it.split('\t') }
            layerDemand(lines.take(2) == head) { "$NAME: not the head of its format" }
            return LayerDebloat(lines.drop(2).mapIndexed { index, cells ->
                val line = index + 3
                layerDemand(cells.size == 3 && cells.none { it.isBlank() } && cells[2] != "-") { "$NAME line $line: not a path, who keeps it and a reason" }
                layerDemand(!cells[0].startsWith("/") && cells[0].split('/').none { it.isEmpty() || it == "." || it == ".." }) { "$NAME line $line: bad path" }
                Row(line, cells[0], if (cells[1] == "-") emptySet() else cells[1].split(' ').toSet())
            })
        }

        /** The names of the modules among the [removed] paths. */
        fun modules(removed: Set<String>): List<String> = removed.mapNotNull { module.matchEntire(it)?.run { groupValues[1] } }
        /** Whether the class path of the system has jars out of [module], by the compiled [services] of the base. Without it every start would compile the system again. */
        fun needed(module: String, services: ByteArray): Boolean = "/apex/$module/" in services.toString(Charsets.ISO_8859_1)
    }
}
