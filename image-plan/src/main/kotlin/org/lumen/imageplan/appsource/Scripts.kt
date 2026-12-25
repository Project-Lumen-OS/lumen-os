// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.Json
import org.lumen.imageplan.Planner
import org.lumen.imageplan.ProjectorMenu

/**
 * What the tests that are scripts ask about the apps, answered by the same code that assembleApps runs. tools/apps/app starts it, and its head has
 * the words. The checkout may be a copy with an error in it, or only the part of one that the question needs.
 */
internal class Scripts(private val root: Path, private val say: (String) -> Unit) {
    private val checkout = Checkout(root, listOf("apps", "devices", "keys/public", "vendors"), listOf("apps/sdk", "apps/third_party"), links = true)
    private val folders = ModelFolders(checkout)
    private val recipes = Recipes(checkout, folders)
    private val models get() = checkout.entries("devices").filter { !it.startsWith("_") && folders.isModel(it) }
    private val menus get() = checkout.entries("devices").filter { !it.startsWith("_") && checkout.isFile("devices/$it/$MENU") }

    fun answer(words: List<String>) {
        fun word(index: Int) = words.getOrNull(index) ?: refuse("${words.firstOrNull() ?: "nothing"}: a word is missing, see tools/apps/app")
        when (word(0)) {
            "recipes" -> for (model in words.drop(1).ifEmpty { models }) for ((app, path) in recipesOf(model)) say("$model\t$app\t$path")
            "recipe" -> for (line in lines(recipe(word(1), word(2))) { it.substringAfterLast('/') }) say(line)
            "every-recipe" -> {
                for (model in models) for ((app, path) in recipesOf(model)) for (line in lines(recipes.read(path, model)) { it }) say("$model\t$app\t$line")
                for ((app, path) in own) for (line in lines(recipes.read(path, null)) { it }) say("$NONE\t$app\t$line")
            }
            "folder" -> say(folder(word(1)))
            "modules" -> for (part in recipe(word(1), word(2)).parts.filterIsInstance<Part.Module>()) say(part.from)
            "files" -> for ((name, file) in assembled(word(1), word(2)).files) say("$name\t${file.origin}")
            "tree" -> tree(word(1), word(2), Path.of(word(3)))
            "image-apps" -> for (profile in Planner.load(root.resolve("image-plan/registry.toml")).registry.planned()) for (app in profile.apps.build) say("${profile.id}\t$app")
            "manifests" -> {
                fun made(model: String, app: String) = assembled(model, app).files.getValue(MANIFEST).bytes.let { write(Path.of(word(1)).resolve(model).resolve("$app.xml"), it) }
                for (model in models) for (app in recipesOf(model).keys) made(model, app)
                for (app in own.keys) made(NONE, app)
            }
            "menu" -> say(menu(word(1)).removeSuffix("\n"))
            "menu-layers" -> for (name in layers(word(1))) say(name)
            "menus" -> for (model in menus) write(Path.of(word(1)).resolve(model).resolve(MENU), menu("devices/$model/$MENU"))
            "menu-view" -> view(Path.of(word(1)))
            "menu-check" -> MenuGuard(checkout, folders).problems().let { if (it.isNotEmpty()) throw SourcesRefused(it) }
            "patch" -> say(ExactPatch.apply(Files.readString(Path.of(word(1))), Files.readString(Path.of(word(2)))).removeSuffix("\n"))
            else -> refuse("${words[0]}: no such word, see tools/apps/app")
        }
    }

    /** The recipes in the folders of [model], the nearest one of each app. */
    private fun recipesOf(model: String): Map<String, String> = folders.of(model).flatMap { folder -> checkout.entries("$folder/app").filter { it.endsWith(".layers") }.map { "$folder/app/$it" } }
        .groupBy(recipes::appOf).mapValues { it.value.first() }.toSortedMap()

    /** The recipes beside the sources of the apps. */
    private val own: Map<String, String> by lazy { AppCatalog.roots.flatMap { root -> checkout.entries(root).map { "$root/$it/app.layers" } }.filter(checkout::isFile).associateBy(recipes::appOf) }

    /** [app] is its name, or the file of a recipe. [model] is `-` for an app that is the same for all models. */
    private fun path(model: String, app: String): String = if ('/' in app) Path.of(app).let { if (it.isAbsolute) "${root.toAbsolutePath().normalize().relativize(it.normalize())}" else app } else (if (model == NONE) null else recipesOf(model)[app]) ?: own[app] ?: refuse("$app of $model has no recipe")

    private fun recipe(model: String, app: String) = recipes.read(path(model, app), model.takeIf { it != NONE })
    private fun assembled(model: String, app: String) = Assembler(checkout, folders).assemble(recipe(model, app), model.takeIf { it != NONE })

    /** The folder with the sources of [app]: the one of its own recipe, else the last layer of the recipe of a model. */
    private fun folder(app: String): String = own[app]?.substringBeforeLast('/')
        ?: models.firstNotNullOfOrNull { model -> recipesOf(model)[app]?.let { recipes.read(it, model).top?.text } } ?: refuse("no app $app")

    /** What the recipe says for its model, a word and its names in each line, without comments and with the files that the model really has. [module] writes the folder of a module. */
    private fun lines(recipe: Recipe, module: (String) -> String): List<String> = recipe.run {
        fun line(word: String, vararg names: String?) = "${word.padEnd(9)} ${names.filterNotNull().joinToString(" ")}"
        listOf(line("app", this.app)) + features.map { line("feature", it) } + parts.map { part ->
            when (part) {
                is Part.Folder -> line("base", part.from, part.list)
                is Part.Optional -> line("parts", part.from)
                is Part.Module -> line("module", module(part.from))
                is Part.Single -> line("file", part.from, part.to)
                is Part.Menu -> line("menu", part.from, part.to)
                is Part.Made -> line("gen", part.by, part.from, part.to)
            }
        } + drops.map { line("drop", it.text) } + patches.map { line("patch", it.text) } + listOfNotNull(top?.let { line("top", it.text) }, version?.let { line("version", it.code, it.name) })
    }

    private fun tree(model: String, app: String, out: Path) {
        if (Files.exists(out, NOFOLLOW_LINKS) && Files.list(out).use { it.findAny().isPresent }) refuse("$out: there is something already")
        val made = assembled(model, app)
        for ((name, file) in made.files) write(out.resolve(name), file.bytes)
        val version = recipe(model, app).version ?: own[app]?.let { "${it.substringBeforeLast('/')}/BUILD_VERSION" }?.takeIf(checkout::isFile)?.let { file -> checkout.lines(file).single().words.let { (code, name) -> BuildVersion(code, name) } }
        if (version != null) write(out.resolve("BUILD_VERSION"), "${version.code} ${version.name}\n")
        for (note in made.notes) System.err.println("NOTE $note")
    }

    private fun menu(name: String): String = ProjectorMenu.text(name, checkout::bytes)

    /** The layers of a menu from the widest to [name]. */
    private fun layers(name: String): List<String> {
        val chain = mutableListOf(name)
        while (true) {
            val table = atLine(chain.last()) { Json.parse(checkout.bytes(chain.last())) } as? Json.Table ?: refuse("${chain.last()}: no table")
            val below = (table.of["include"] as? Json.Text)?.of ?: return chain.reversed()
            if (below in chain) refuse("$below: include cycle")
            chain += below
        }
    }

    /** The checkout as links, but with the finished menu of each model in the place of its own layer. For tests that open the file of a model themselves. */
    private fun view(out: Path) {
        if (Files.exists(out, NOFOLLOW_LINKS)) refuse("$out: there is something already")
        Files.createDirectories(out.resolve("devices"))
        fun link(from: Path, to: Path, except: String) = Files.list(from).use { all -> all.toList() }.filter { "${it.fileName}" != except }.forEach { Files.createSymbolicLink(to.resolve(it.fileName), it) }
        val top = root.toRealPath()
        link(top, out, "devices")
        val own = menus.toSet()
        for (folder in Files.list(top.resolve("devices")).use { it.toList() }) {
            val to = out.resolve("devices").resolve(folder.fileName)
            if ("${folder.fileName}" !in own) { Files.createSymbolicLink(to, folder); continue }
            Files.createDirectory(to)
            link(folder, to, MENU)
            write(to.resolve(MENU), menu("devices/${folder.fileName}/$MENU"))
        }
    }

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
