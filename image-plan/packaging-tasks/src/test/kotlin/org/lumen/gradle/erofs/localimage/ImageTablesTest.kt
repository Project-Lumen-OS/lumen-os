// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Which images a changed line of the tables makes anew, with copies of the real tables.
private lateinit var scratch: File
private lateinit var module: File
private var serial = 0

private val pairs: List<ImagePair> by lazy { ImageSelection(module.resolve("registry.toml").readText()).every() }
private fun fact(key: String): Map<String, List<String>> = module.resolve("layer/models.tsv").readLines().map { it.split('\t') }.filter { it.size == 3 && it[1] == key }.groupBy({ it[2] }, { it[0] })
private fun copy() = scratch.resolve("${serial++}").also { to -> module.copyRecursively(to) }

/** The models with another image after [change] of a copy of the tables. */
private fun changed(change: (File) -> Unit): Set<String> {
    val other = ImageTables(copy().also(change))
    val now = ImageTables(module)
    return pairs.filter { now.digests(it) != other.digests(it) }.map { it.model }.toSet()
}
private fun same(what: String, found: Set<String>, wanted: Collection<String>) {
    check(wanted.isNotEmpty() && found == wanted.toSet()) { "$what: expected ${wanted.sorted()}\ngot ${found.sorted()}" }
    println("  $what: ${found.size} models")
}
private fun File.edit(name: String, old: String, new: String) = resolve(name).run { writeText(readText().also { check(old in it) { "$name has no $old" } }.replaceFirst(old, new)) }

private val cases = linkedMapOf<String, () -> Unit>(
    // A line that no image has would be a change that nobody builds.
    "whole" to {
        val seen = pairs.map { ImageTables(module).of(it) }
        val names = seen.flatMap { it.keys }.toSet()
        val all = listOf("layer", "policy", "bases").flatMap { directory -> module.resolve(directory).walk().filter { it.isFile && it.extension == "tsv" } } + listOf("registry.toml", "revisions.tsv", "app-operations.tsv", "restored-bases.tsv", "reviews.tsv", "published/codes.tsv").map(module::resolve)
        for (file in all.filter { it.name != "cases.tsv" }) {
            val name = file.relativeTo(module).invariantSeparatorsPath
            check(name in names) { "$name is about no image" }
            val mine = seen.flatMap { it[name].orEmpty() }.toSet()
            // The installer knows a member of a family that has no image of its own.
            fun foreign(line: String) = name == "revisions.tsv" && line.split('\t')[1] !in pairs.map { it.model }
            file.readLines().forEachIndexed { at, line -> check(line in mine || foreign(line)) { "$name line ${at + 1} is about no image: $line" } }
        }
        check(all.size > 60) { "only ${all.size} tables" }
    },
    "one model" to {
        val models = pairs.map { it.model }.toSet()
        for (model in listOf("g0111", "g0058").onEach { check(it in models) }) {
            same("the plan of $model", changed { it.edit("layer/plans/$model.tsv", "\n", "\nanother line\n") }, listOf(model))
            same("a fact of $model", changed { it.edit("layer/models.tsv", "\n$model\t", "\n$model\tword.new\tx\n$model\t") }, listOf(model))
            same("the registry about $model", changed { it.edit("registry.toml", "[model_$model]\n", "[model_$model]\nnew = 'x'\n") }, listOf(model))
        }
        val (model, stock) = pairs.first()
        val other = pairs.map { it.model }.first { it != model }
        same("a review", changed { it.edit("reviews.tsv", "\n$model\t$stock\t", "\n$model\t$stock\tnew") }, listOf(model))
        same("a verdict about a stock", changed { file -> file.resolve("revisions.tsv").appendText("$other\t$other\t0.0.1\tDRY\n") }, listOf(other))
    },
    "one recipe" to {
        for ((recipe, models) in fact("recipe")) {
            same("the recipe $recipe", changed { it.edit("layer/recipes/$recipe.tsv", "\n", "\nanother line\n") }, models)
            same("a question of $recipe", changed { it.resolve("layer/questions.tsv").appendText("new\t$recipe\t*\t1\n") }, models)
            same("an app of $recipe", changed { it.resolve("app-operations.tsv").appendText("$recipe\t999\t1\t*\tneed\tNew\t-\t-\n") }, models)
            same("what $recipe leaves", changed { it.resolve("layer/left.tsv").appendText("$recipe\t*\topen\tNew.\n") }, models)
        }
        val (one, two) = fact("recipe").entries.sortedBy { it.key }.take(2)
        same("a certificate of two recipes", changed { it.resolve("layer/signing.tsv").appendText("${one.key},${two.key}\tnew\tx\t-\t-\n") }, one.value + two.value)
        same("an exception of ${one.key}", changed { it.resolve("policy/exceptions.tsv").appendText("new\trecipe:${one.key}\t-\t-\t-\tx\n") }, one.value)
        // A part belongs to the recipes that include it, also through another part.
        val through = "gmsprops"
        val direct = module.resolve("layer/recipes").listFiles()!!.map { it.nameWithoutExtension }.filter { recipe -> module.resolve("layer/recipes/$recipe.tsv").readLines().any { it.split('\t').getOrNull(4) == through } }
        val found = changed { it.edit("layer/parts/$through.tsv", "\n", "\nanother line\n") }
        check(direct.isEmpty() && found.isNotEmpty()) { "$through is no longer the part of a part: $direct, $found" }
    },
    "one base" to {
        for ((base, models) in fact("base")) {
            same("the records of $base", changed { it.edit("bases/$base/inventory.tsv", "\n", "\nanother line\n") }, models)
            same("the row of $base", changed { it.edit("layer/bases.tsv", "\n$base\t", "\n$base\tnew") }, models)
        }
    },
    // What is about all of them, and what nobody has told this class about.
    "all" to {
        val all = pairs.map { it.model }
        for (name in listOf("policy/rules.tsv", "layer/base-fixes.tsv", "published/codes.tsv")) same(name, changed { it.resolve(name).appendText("another line\n") }, all)
        same("a new table", changed { it.resolve("layer/new.tsv").writeText("model\tkey\ng0111\tx\n") }, all)
        check(changed { it.resolve("policy/cases.tsv").appendText("another line\n") }.isEmpty()) { "a case of a test makes images" }
    },
    // The digests of the reviewed tables are in a program, and any other class of it is a part of every image.
    "programs" to {
        fun program(name: String, vararg classes: Pair<String, String>) = scratch.resolve(name).also { file ->
            ZipOutputStream(file.outputStream()).use { zip -> for ((path, text) in classes) { zip.putNextEntry(ZipEntry(path)); zip.write(text.toByteArray()) } }
        }
        val (reviewed, other) = "org/lumen/imageplan/Reviewed.class" to "org/lumen/imageplan/Other.class"
        val first = ImageTables.program(program("a.jar", reviewed to "one", other to "x"))
        check(first == ImageTables.program(program("b.jar", reviewed to "two", other to "x"))) { "a review is a change of the program" }
        check(first != ImageTables.program(program("c.jar", reviewed to "one", other to "y"))) { "another class is no change of the program" }
        val plain = program("d.jar", other to "x")
        check(ImageTables.program(plain) == imageDigest(plain))
    },
)

/** Arguments: the directory image-plan, a private scratch directory, "all" or the names of cases. */
fun main(args: Array<String>) {
    module = File(args[0]).absoluteFile.canonicalFile
    scratch = File(args[1])
    // Only the tables. The module has a build directory beside them.
    val tables = scratch.resolve("tables")
    for (name in listOf("registry.toml", "revisions.tsv", "app-operations.tsv", "restored-bases.tsv", "reviews.tsv", "published", "layer", "policy", "bases")) module.resolve(name).copyRecursively(tables.resolve(name))
    module = tables
    val names = args.drop(2).let { if (it == listOf("all")) cases.keys.toList() else it }
    require(names.isNotEmpty() && names.all { it in cases }) { "BLOCKED: no matching cases of the image tables" }
    val failed = names.filter { name ->
        val result = runCatching { cases.getValue(name)() }
        println("IMAGE TABLES ${if (result.isSuccess) "PASS" else "FAIL"} $name ${result.exceptionOrNull() ?: ""}")
        result.isFailure
    }
    check(failed.isEmpty()) { "IMAGE TABLES failed=$failed" }
    println("IMAGE TABLES cases=${names.size}")
}
