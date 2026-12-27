// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.File
import org.lumen.imageplan.digest
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.Release

/**
 * What the checkout around image-plan, the folder [module], says about one image, so that a line about another model does not make it anew. A table is cut only where it is
 * known whom its lines are about. Everything else, and every table that this class has never heard of, belongs to every image.
 */
class ImageTables(private val module: File) {
    private val models = Models.of(module.canonicalFile.parentFile.toPath())

    /** The lines about [model], by the path of their table. A table that says nothing about it is not there. */
    fun of(model: String): Map<String, List<String>> {
        val said = models[model]
        fun fact(key: String) = requireNotNull(said.image(key)) { "BLOCKED: $model has no $key in [${Model.IMAGE}]" }
        val (recipe, base) = fact("recipe") to fact("base")
        // Every part that a recipe can bring, whatever the condition of its row is.
        val parts = closure(recipe) { name -> rows(if (name == recipe) "layer/recipes/$name.tsv" else "layer/parts/$name.tsv").filter { it[1] == INCLUDE }.map { it[4] } }
        val own = mapOf("model" to setOf(model), "recipe" to setOf(recipe), "base" to setOf(base))
        return mapOf(said.own.file to facts(said)) + files().filter { name ->
            val (place, file) = name.substringBeforeLast('/', "") to name.substringAfterLast('/').removeSuffix(".tsv")
            when {
                place == "layer/plans" -> file == model
                place == "layer/recipes" -> file == recipe
                place == "layer/parts" -> file in parts
                place.startsWith("bases/") -> place.split('/')[1] == base
                else -> name !in ASIDE
            }
        }.associateWith { name ->
            val lines = lines(name)
            val columns = CUT[name]
            when {
                name == PLACES -> cut(lines, mapOf("recipe" to setOf(recipe, "*")))
                columns != null -> cut(lines, columns.associateWith(own::getValue))
                name == EXCEPTIONS -> lines.filter { line -> line.split('\t').getOrNull(1)?.let { !it.startsWith(RECIPE) || it == "$RECIPE$recipe" } ?: true }
                else -> lines
            }
        }
    }

    /** What decides about the image of [model]: what it is, what its image is like and whether there may be one, each with the word of the nearest folder. On which stock it may be installed is none of that. */
    private fun facts(model: Model): List<String> = listOf(Model.DEVICE, Model.IMAGE).flatMap { table -> model.table(table).map { (key, said) -> "$table $key $said" } } +
        model.release.run { listOf("${Release.TABLE} $decision") + candidates.map { "${Release.TABLE} $it" } }

    /** One line for each of these tables: its path and the SHA-256 of what it says about [model]. */
    fun digests(model: String): List<String> = of(model).map { (name, lines) -> "$name ${digest(lines.joinToString("\n"))}" }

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

    private companion object {
        const val EXCEPTIONS = "policy/exceptions.tsv"
        const val PLACES = "apps/places.tsv"
        const val RECIPE = "recipe:"
        const val INCLUDE = "include"
        val TABLES = listOf(PLACES, "reviews.tsv", "published/codes.tsv")
        val DIRECTORIES = listOf("layer", "policy", "bases")
        /** The columns that say whom a row is about. */
        val CUT = mapOf("layer/bases.tsv" to listOf("base"), "layer/questions.tsv" to listOf("recipe"), "layer/left.tsv" to listOf("recipe"),
            "layer/signing.tsv" to listOf("recipe"), "reviews.tsv" to listOf("model"))
        /** Neutral trees for the tests of the policy. No image asks them. */
        val ASIDE = setOf("policy/cases.tsv")
    }
}
