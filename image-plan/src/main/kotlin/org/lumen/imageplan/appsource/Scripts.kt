// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.ProjectorMenu

/**
 * What the tests of the modules and the programs that are scripts ask about the apps, answered by the same code that assembleApps runs. tools/apps/app
 * starts it, and its head has the words.
 */
internal class Scripts(root: Path, private val say: (String) -> Unit) {
    private val checkout = Checkout(root, listOf("apps", "devices", "keys/public", "vendors"), listOf("apps/sdk", "apps/third_party"), links = true)
    private val folders = ModelFolders(checkout)
    private val recipes = Recipes(checkout, folders)
    private val models get() = checkout.entries("devices").filter { !it.startsWith("_") && folders.isModel(it) }
    private val menus get() = checkout.entries("devices").filter { !it.startsWith("_") && checkout.isFile("devices/$it/$MENU") }

    fun answer(words: List<String>) {
        fun word(index: Int) = words.getOrNull(index) ?: refuse("${words.firstOrNull() ?: "nothing"}: a word is missing, see tools/apps/app")
        when (word(0)) {
            "recipes" -> for (model in words.drop(1).ifEmpty { models }) for ((app, path) in recipesOf(model)) say("$model\t$app\t$path")
            "every-recipe" -> {
                for (model in models) for ((app, path) in recipesOf(model)) for (line in lines(recipes.read(path, model))) say("$model\t$app\t$line")
                for ((app, path) in own) for (line in lines(recipes.read(path, null))) say("$NONE\t$app\t$line")
            }
            "tree" -> tree(word(1), word(2), Path.of(word(3)))
            "manifests" -> {
                fun made(model: String, app: String) = assembler.manifest(recipe(model, app), model.takeIf { it != NONE }).bytes.let { write(Path.of(word(1)).resolve(model).resolve("$app.xml"), it) }
                for (model in models) for (app in recipesOf(model).keys) made(model, app)
                for (app in own.keys) made(NONE, app)
            }
            "menu" -> say(menu(word(1)).removeSuffix("\n"))
            "menus" -> for (model in menus) write(Path.of(word(1)).resolve(model).resolve(MENU), menu("devices/$model/$MENU"))
            else -> refuse("${words[0]}: no such word, see tools/apps/app")
        }
    }

    /** The recipes in the folders of [model], the nearest one of each app. */
    private fun recipesOf(model: String): Map<String, String> = folders.of(model).flatMap { folder -> checkout.entries("$folder/app").filter { it.endsWith(".layers") }.map { "$folder/app/$it" } }
        .groupBy(recipes::appOf).mapValues { it.value.first() }.toSortedMap()

    /** The recipes beside the sources of the apps. */
    private val own: Map<String, String> by lazy { AppCatalog.roots.flatMap { root -> checkout.entries(root).map { "$root/$it/app.layers" } }.filter(checkout::isFile).associateBy(recipes::appOf) }

    /** [model] is `-` for an app that is the same for all models. */
    private fun path(model: String, app: String): String = (if (model == NONE) null else recipesOf(model)[app]) ?: own[app] ?: refuse("$app of $model has no recipe")

    private fun recipe(model: String, app: String) = recipes.read(path(model, app), model.takeIf { it != NONE })
    private val assembler = Assembler(checkout, folders)
    private fun assembled(model: String, app: String) = assembler.assemble(recipe(model, app), model.takeIf { it != NONE })

    /** What the recipe says for its model, a word and its names in each line, without comments and with the files that the model really has. A module is there with its folder. */
    private fun lines(recipe: Recipe): List<String> = recipe.run {
        fun line(word: String, vararg names: String?) = "${word.padEnd(9)} ${names.filterNotNull().joinToString(" ")}"
        listOf(line("app", this.app)) + features.map { line("feature", it) } + parts.map { part ->
            when (part) {
                is Part.Folder -> line("base", part.from, part.list)
                is Part.Optional -> line("parts", part.from)
                is Part.Module -> line("module", part.from)
                is Part.Single -> line("file", part.from, part.to)
                is Part.Menu -> line("menu", part.from, part.to)
                is Part.Made -> line("gen", part.by, part.from, part.to)
            }
        } + drops.map { line("drop", it.text) } + patches.map { line("patch", it.text) } + listOfNotNull(top?.let { line("top", it.text) }, version?.let { line("version", it.code, it.name) })
    }

    private fun tree(model: String, app: String, out: Path) {
        if (Files.exists(out, NOFOLLOW_LINKS) && Files.list(out).use { it.findAny().isPresent }) refuse("$out: there is something already")
        for ((name, file) in assembled(model, app)) write(out.resolve(name), file.bytes)
        val version = recipe(model, app).version ?: own[app]?.let { "${it.substringBeforeLast('/')}/BUILD_VERSION" }?.takeIf(checkout::isFile)?.let { file -> checkout.lines(file).single().words.let { (code, name) -> BuildVersion(code, name) } }
        if (version != null) write(out.resolve("BUILD_VERSION"), "${version.code} ${version.name}\n")
    }

    private fun menu(name: String): String = ProjectorMenu.text(name, checkout::bytes)

    private fun write(file: Path, text: String) = write(file, text.encodeToByteArray())
    private fun write(file: Path, bytes: ByteArray) { Files.createDirectories(file.parent); Files.write(file, bytes) }

    private companion object {
        const val NONE = "-"
        const val MENU = "menu.json"
        const val MANIFEST = "AndroidManifest.xml"
    }
}

/** `<checkout> <word> ...`, see tools/apps/app. */
fun main(args: Array<String>) {
    val out = StringBuilder()
    try {
        Scripts(Path.of(args[0])) { out.append(it).append('\n') }.answer(args.drop(1))
    } catch (wrong: IllegalArgumentException) {
        System.err.println(((wrong as? SourcesRefused)?.problems ?: listOf(wrong.message)).joinToString("\n") { "apps: $it" })
        exitProcess(1)
    }
    System.out.write(out.toString().encodeToByteArray())
    System.out.flush()
}
