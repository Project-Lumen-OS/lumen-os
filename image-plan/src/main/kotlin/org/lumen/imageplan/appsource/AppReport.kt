// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.ProjectorMenu

/** What the packages are made of, for the tests that ask something of every model, and the sources of one package. It is the same code that assembleApps runs. */
internal class AppReport(root: Path) {
    private val checkout = Checkout(root, listOf("apps", "devices", "keys/public", "vendors"), listOf("apps/sdk"))
    private val folders = ModelFolders(checkout)
    private val recipes = Recipes(checkout, folders)
    private val assembler = Assembler(checkout, folders)
    /** Those with a menu. Nobody can make the apps of a model whose stock has not been read yet. */
    private val models get() = checkout.entries("devices").filter { !it.startsWith("_") && folders.isModel(it) && checkout.isFile("devices/$it/$MENU") }

    /**
     * Into [menus] MODEL/menu.json, the finished menu of each model, and recipes.tsv, MODEL, APP and a line of the recipe as it reads for the model, a module with its folder. Into [manifests]
     * MODEL/APP.xml, the finished manifests. An app that is the same for all models has - as its model.
     */
    fun write(menus: Path, manifests: Path) {
        for (model in models) write(menus.resolve(model).resolve(MENU), ProjectorMenu.text("devices/$model/$MENU", checkout::bytes))
        val all = models.flatMap { model -> recipesOf(model).map { (app, path) -> Triple(model, app, path) } } + own.map { (app, path) -> Triple(NONE, app, path) }
        write(menus.resolve("recipes.tsv"), all.joinToString("") { (model, app, path) -> lines(recipes.read(path, model.takeIf { it != NONE })).joinToString("") { "$model\t$app\t$it\n" } })
        for ((model, app, path) in all) write(manifests.resolve(model).resolve("$app.xml"), model.takeIf { it != NONE }.let { assembler.manifest(recipes.read(path, it), it).bytes })
    }

    /** The recipes in the folders of [model], the nearest one of each app. */
    private fun recipesOf(model: String): Map<String, String> = folders.of(model).flatMap { folder -> checkout.entries("$folder/app").filter { it.endsWith(".layers") }.map { "$folder/app/$it" } }
        .groupBy(recipes::appOf).mapValues { it.value.first() }.toSortedMap()

    /** The recipes beside the sources of the apps. */
    private val own: Map<String, String> by lazy { AppCatalog.roots.flatMap { root -> checkout.entries(root).map { "$root/$it/app.layers" } }.filter(checkout::isFile).associateBy(recipes::appOf) }

    /** What the recipe says for its model, a word and its names in each line, without comments and with the files that the model really has. */
    private fun lines(recipe: Recipe): List<String> = recipe.run {
        fun line(word: String, vararg names: String?) = "${word.padEnd(9)} ${names.filterNotNull().joinToString(" ")}"
        listOf(line("app", this.app)) + features.map { line("feature", it) } + parts.map { part ->
            when (part) {
                is Part.Folder -> line("base", part.from, part.list)
                is Part.Optional -> line("parts", part.from)
                is Part.Module -> line("module", part.from)
                is Part.Library -> line("library", part.name)
                is Part.Single -> line("file", part.from, part.to)
                is Part.Menu -> line("menu", part.from, part.to)
                is Part.Made -> line("gen", part.by, part.from, part.to)
            }
        } + drops.map { line("drop", it.text) } + patches.map { line("patch", it.text) } + listOfNotNull(top?.let { line("top", it.text) }, version?.let { line("version", it.code, it.name) })
    }

    /** The sources of the package that [model] gets of [app], into the empty folder [out]. */
    fun tree(model: String, app: String, out: Path) {
        if (Files.list(out).use { it.findAny().isPresent }) refuse("$out: there is something already")
        val recipe = recipes.read(recipesOf(model)[app] ?: own[app] ?: refuse("$app of $model has no recipe"), model)
        for ((name, file) in assembler.assemble(recipe, model)) write(out.resolve(name), file.bytes)
        val version = recipe.version ?: own[app]?.let { "${it.substringBeforeLast('/')}/BUILD_VERSION" }?.takeIf(checkout::isFile)?.let { file -> checkout.lines(file).single().words.let { (code, name) -> BuildVersion(code, name) } }
        if (version != null) write(out.resolve("BUILD_VERSION"), "${version.code} ${version.name}\n")
    }

    private fun write(file: Path, text: String) = write(file, text.encodeToByteArray())
    private fun write(file: Path, bytes: ByteArray) { Files.createDirectories(file.parent); Files.write(file, bytes) }

    private companion object {
        const val NONE = "-"
        const val MENU = "menu.json"
    }
}

/** Arguments: the checkout, then the folders for the menus and for the manifests, or a model, an app and the folder for its sources. */
fun main(args: Array<String>) {
    try {
        val report = AppReport(Path.of(args[0]))
        if (args.size == 3) report.write(Path.of(args[1]), Path.of(args[2])) else report.tree(args[1], args[2], Path.of(args[3]))
    } catch (wrong: IllegalArgumentException) {
        System.err.println(((wrong as? SourcesRefused)?.problems ?: listOf(wrong.message)).joinToString("\n") { "apps: $it" })
        exitProcess(1)
    }
}
