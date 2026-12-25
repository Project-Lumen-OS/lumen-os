// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.File
import java.util.jar.JarFile

/**
 * What the tables of image-plan in [module] say about one image, so that a line about another model does not make it anew. A table is cut only where it is
 * known whom its lines are about. Everything else, and every table that this class has never heard of, belongs to every image.
 */
class ImageTables(private val module: File) {
    /** The lines about [pair], by the path of their table. A table that says nothing about it is not there. */
    fun of(pair: ImagePair): Map<String, List<String>> {
        val facts = rows("layer/models.tsv").filter { it.first() == pair.model }.groupBy({ it[1] }, { it[2] })
        fun fact(key: String) = requireNotNull(facts[key]?.singleOrNull()) { "BLOCKED: layer/models.tsv has no $key for ${pair.model}" }
        val (recipe, base) = fact("recipe") to fact("base")
        // Every part that a recipe can bring, whatever the condition of its row is.
        val parts = closure(recipe) { name -> rows(if (name == recipe) "layer/recipes/$name.tsv" else "layer/parts/$name.tsv").filter { it[1] == INCLUDE }.map { it[4] } }
        val operations = lines(OPERATIONS).map { it.split('\t') }
        val own = mapOf("model" to setOf(pair.model), "recipe" to setOf(recipe), "base" to setOf(base), "stock" to setOf(pair.stock))
        return files().filter { name ->
            val (place, file) = name.substringBeforeLast('/', "") to name.substringAfterLast('/').removeSuffix(".tsv")
            when {
                place == "layer/plans" -> file == pair.model
                place == "layer/recipes" -> file == recipe
                place == "layer/parts" -> file in parts
                place.startsWith("bases/") -> place.split('/')[1] == base
                else -> name !in ASIDE
            }
        }.associateWith { name ->
            val lines = lines(name)
            val columns = CUT[name]
            when {
                name == REGISTRY -> registry(lines, pair.model)
                name == OPERATIONS -> cut(lines, mapOf("recipe" to closure(recipe) { from -> operations.filter { it.first() == from && it.getOrNull(4) == INCLUDE }.map { it[5] } }))
                columns != null -> cut(lines, columns.associateWith(own::getValue))
                name == EXCEPTIONS -> lines.filter { line -> line.split('\t').getOrNull(1)?.let { !it.startsWith(RECIPE) || it == "$RECIPE$recipe" } ?: true }
                else -> lines
            }
        }
    }

    /** One line for each of these tables: its path and the SHA-256 of what it says about [pair]. */
    fun digests(pair: ImagePair): List<String> = of(pair).map { (name, lines) -> "$name ${imageDigest(lines.joinToString("\n").encodeToByteArray())}" }

    private fun files(): List<String> = (TABLES.filter { module.resolve(it).isFile } + DIRECTORIES.flatMap { directory ->
        module.resolve(directory).walk().filter { it.isFile && (directory == "bases" || it.extension == "tsv") }.map { it.relativeTo(module).invariantSeparatorsPath }
    }).sorted()

    private fun lines(name: String) = module.resolve(name).readText().lines()
    private fun rows(name: String) = lines(name).map { it.split('\t') }.filter { it.size > 2 }

    /** [first] and everything that [next] brings from there. */
    private fun closure(first: String, next: (String) -> List<String>): Set<String> {
        val all = mutableSetOf(first)
        fun walk(name: String) { for (other in next(name)) if (all.add(other)) walk(other) }
        walk(first)
        return all
    }

    /** The head of a table, up to the line that names all of these columns, and the rows that have a wanted word in each of them. One cell can have several words, with commas. */
    private fun cut(lines: List<String>, wanted: Map<String, Set<String>>): List<String> {
        val head = lines.indexOfFirst { it.split('\t').containsAll(wanted.keys) }
        if (head < 0) return lines
        val at = lines[head].split('\t').let { names -> wanted.mapKeys { (name, _) -> names.indexOf(name) } }
        return lines.take(head + 1) + lines.drop(head + 1).filter { line -> line.split('\t').let { cells -> at.all { (column, words) -> cells.getOrElse(column) { "" }.split(',').any { it in words } } } }
    }

    /** The table of this model and those that are about no model. */
    private fun registry(lines: List<String>, model: String): List<String> {
        var mine = true
        return lines.filter { line ->
            if (line.startsWith("[")) mine = !line.startsWith("[model_") || line.substringBefore(']') == "[model_$model"
            mine
        }
    }

    companion object {
        private const val REGISTRY = "registry.toml"
        private const val EXCEPTIONS = "policy/exceptions.tsv"
        private const val OPERATIONS = "app-operations.tsv"
        private const val RECIPE = "recipe:"
        private const val INCLUDE = "include"
        private val TABLES = listOf(REGISTRY, "revisions.tsv", OPERATIONS, "restored-bases.tsv", "reviews.tsv", "published/codes.tsv")
        private val DIRECTORIES = listOf("layer", "policy", "bases")
        /** The columns that say whom a row is about. */
        private val CUT = mapOf("layer/models.tsv" to listOf("model"), "layer/bases.tsv" to listOf("base"), "layer/questions.tsv" to listOf("recipe"), "layer/left.tsv" to listOf("recipe"),
            "layer/signing.tsv" to listOf("recipe"), "revisions.tsv" to listOf("model"), "restored-bases.tsv" to listOf("base"), "reviews.tsv" to listOf("model", "stock"))
        /** Neutral trees for the tests of the policy. No image asks them. */
        private val ASIDE = setOf("policy/cases.tsv")
        /** The digests of the reviewed tables. Every change of any model writes them anew, and what the tables say about a model is asked here line by line. */
        private const val REVIEWED = "org/lumen/imageplan/Reviewed.class"

        /** The SHA-256 of a [program] behind the images: its file, or of one with the digests of the reviewed tables everything in it but these. */
        fun program(program: File): String {
            if (program.extension != "jar") return imageDigest(program)
            JarFile(program).use { jar ->
                if (jar.getEntry(REVIEWED) == null) return imageDigest(program)
                val entries = jar.entries().asSequence().filter { !it.isDirectory && it.name != REVIEWED }.sortedBy { it.name }
                return imageDigest(entries.joinToString("\n") { "${it.name} ${imageDigest(jar.getInputStream(it).use { input -> input.readAllBytes() })}" }.encodeToByteArray())
            }
        }
    }
}
