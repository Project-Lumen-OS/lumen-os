// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.File
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.Here
import org.lumen.models.Models

// Which images a changed line of a model or of a table makes anew, with copies of the real ones.
private lateinit var scratch: File
private lateinit var checkout: File
private val module get() = checkout.resolve("image-plan")
private var serial = 0

private val described by lazy { Models.of(Here.checkout) }
private val models: List<String> by lazy { ImageSelection(described).every() }
private fun fact(key: String): Map<String, List<String>> = described.built.groupBy({ checkNotNull(it.image(key)) }, { it.id })
private fun copy() = scratch.resolve("${serial++}").also { to -> checkout.copyRecursively(to) }

/** The models with another image after [change] of a copy of the checkout. */
private fun edited(change: (File) -> Unit): Set<String> {
    val other = ImageTables(copy().also(change).resolve("image-plan"))
    val now = ImageTables(module)
    return models.filter { now.digests(it) != other.digests(it) }.toSet()
}
/** The same after a change of its folder image-plan. */
private fun changed(change: (File) -> Unit) = edited { change(it.resolve("image-plan")) }
private fun same(what: String, found: Set<String>, wanted: Collection<String>) {
    check(wanted.isNotEmpty() && found == wanted.toSet()) { "$what: expected ${wanted.sorted()}\ngot ${found.sorted()}" }
    println("  $what: ${found.size} models")
}
private fun File.edit(name: String, old: String, new: String) = resolve(name).run { writeText(readText().also { check(old in it) { "$name has no $old" } }.replaceFirst(old, new)) }

class ImageTablesTest {
    /** Only the models and the tables. The module has a build directory beside them. */
    @BeforeEach fun tables(@TempDir place: File) {
        scratch = place.canonicalFile
        checkout = scratch.resolve("checkout")
        val real = Here.checkout.toFile()
        for (name in listOf("apps/places.tsv", "reviews.tsv", "published", "layer", "policy", "bases").map { "image-plan/$it" }) real.resolve(name).copyRecursively(checkout.resolve(name))
        for (top in listOf("devices", "vendors")) real.resolve(top).walk().filter { it.isFile && (it.extension == "toml" || it.name == "platform.x509.pem") }.forEach { it.copyTo(checkout.resolve(it.relativeTo(real).path)) }
    }

    // A line that no image has would be a change that nobody builds.
    @Test fun whole() {
        val seen = models.map { ImageTables(module).of(it) }
        val names = seen.flatMap { it.keys }.toSet()
        val all = listOf("layer", "policy", "bases").flatMap { directory -> module.resolve(directory).walk().filter { it.isFile && it.extension == "tsv" } } + listOf("apps/places.tsv", "reviews.tsv", "published/codes.tsv").map(module::resolve)
        for (file in all.filter { it.name != "cases.tsv" }) {
            val name = file.relativeTo(module).invariantSeparatorsPath
            check(name in names) { "$name is about no image" }
            val mine = seen.flatMap { it[name].orEmpty() }.toSet()
            file.readLines().forEachIndexed { at, line -> check(line in mine) { "$name line ${at + 1} is about no image: $line" } }
        }
        check(all.isNotEmpty())
    }

    @Test fun oneModel() {
        for (model in listOf("g0082", "g0058").onEach { check(it in models) }) {
            same("the plan of $model", changed { it.edit("layer/plans/$model.tsv", "\n", "\nanother line\n") }, listOf(model))
            for (table in listOf("device", "image")) same("the table $table of $model", edited { it.edit("devices/$model/model.toml", "[$table]\n", "[$table]\nnew = 'x'\n") }, listOf(model))
        }
        val model = models.first()
        same("a review", changed { it.edit("reviews.tsv", "\n$model\t", "\n$model\tnew") }, listOf(model))
        // Where an image may be installed is no question about the image.
        check(edited { it.edit("devices/g0111/model.toml", "'G0111 v1.3.38 live'", "'G0111 v1.3.38 dry'") }.isEmpty()) { "a verdict about a stock makes images" }
    }

    @Test fun oneRecipe() {
        for ((recipe, models) in fact("recipe")) {
            same("the recipe $recipe", changed { it.edit("layer/recipes/$recipe.tsv", "\n", "\nanother line\n") }, models)
            same("a question of $recipe", changed { it.resolve("layer/questions.tsv").appendText("new\t$recipe\t*\t1\n") }, models)
            same("an app of $recipe", changed { it.resolve("apps/places.tsv").appendText("LumenNew\t$recipe\tapp/LumenNew/LumenNew.apk\n") }, models)
            same("what $recipe leaves", changed { it.resolve("layer/left.tsv").appendText("$recipe\t*\topen\tNew.\n") }, models)
        }
        val (one, two) = fact("recipe").entries.sortedBy { it.key }.take(2)
        same("a certificate of two recipes", changed { it.resolve("layer/signing.tsv").appendText("${one.key},${two.key}\tnew\tx\t-\t-\n") }, one.value + two.value)
        same("an exception of ${one.key}", changed { it.resolve("policy/exceptions.tsv").appendText("new\trecipe:${one.key}\t-\t-\t-\tx\n") }, one.value)
        // A part belongs to the recipes that include it, also through another part.
        val through = "gapps_addon"
        val direct = module.resolve("layer/recipes").listFiles()!!.map { it.nameWithoutExtension }.filter { recipe -> module.resolve("layer/recipes/$recipe.tsv").readLines().any { it.split('\t').getOrNull(4) == through } }
        val found = changed { it.edit("layer/parts/$through.tsv", "\n", "\nanother line\n") }
        check(direct.isNotEmpty() && found.containsAll(direct.flatMap(fact("recipe")::getValue)) && (found - direct.flatMap(fact("recipe")::getValue).toSet()).isNotEmpty()) { "$through is no longer also the part of a part: $direct, $found" }
    }

    @Test fun oneBase() {
        for ((base, models) in fact("base")) {
            same("the records of $base", changed { it.edit("bases/$base/inventory.tsv", "\n", "\nanother line\n") }, models)
            same("the row of $base", changed { it.edit("layer/bases.tsv", "\n$base\t", "\n$base\tnew") }, models)
        }
    }

    // What is about all of them, and what nobody has told this class about.
    @Test fun all() {
        val all = models
        same("the place of an app", changed { it.resolve("apps/places.tsv").appendText("LumenNew\t*\tapp/LumenNew/LumenNew.apk\n") }, all)
        for (name in listOf("policy/rules.tsv", "published/codes.tsv")) same(name, changed { it.resolve(name).appendText("another line\n") }, all)
        same("a new table", changed { it.resolve("layer/new.tsv").writeText("model\tkey\ng0111\tx\n") }, all)
        check(changed { it.resolve("policy/cases.tsv").appendText("another line\n") }.isEmpty()) { "a case of a test makes images" }
    }
}
