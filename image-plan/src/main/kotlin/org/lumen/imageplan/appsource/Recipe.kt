// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource


/** What a line of a recipe gives to its app. [at] is that line. */
internal sealed interface Part {
    val at: String

    /** Every file of the folder [from], or those that the file [list] names. */
    class Folder(val from: String, val list: String?, override val at: String) : Part
    /** The optional parts in the folder [from]: each folder in it is one, taken by the line `feature` with its name. */
    class Optional(val from: String, override val at: String) : Part
    class Module(val from: String, override val at: String) : Part
    /** A library of others, by its [name] in the bundle `apps` of gradle/libs.versions.toml. */
    class Library(val name: String, override val at: String) : Part
    /** The file [from] as [to]. */
    class Single(val from: String, val to: String, override val at: String) : Part
    /** The merged menu of the model whose own layer is [from]. */
    class Menu(val from: String, val to: String, override val at: String) : Part
    /** What the generator [by] makes of the file [from]. */
    class Made(val by: String, val from: String, val to: String, override val at: String) : Part
}

/** The build version of a package whose manifest has none. */
internal class BuildVersion(val code: String, val name: String)

/**
 * A recipe as it reads for one model. README-apps.md has every word of it.
 *
 * [folder] is the nearest folder of the model that the recipe itself or a file by `{device}/` was found in, null for an app that is the same for
 * all models. The trees of two models with the same [path] and [folder] are the same tree: nothing nearer had a say.
 */
internal class Recipe(val path: String, val app: String, val parts: List<Part>, val drops: List<Line>, val patches: List<Line>, val top: Line?, val skips: List<String>,
    val features: Set<String>, val version: BuildVersion?, val folder: String?)

/** A pattern of a recipe: a folder that ends in `/`, a name, or one with `*` and `?`, which stand for a slash too. */
internal class Pattern(private val text: String) {
    private val form = if ('*' in text || '?' in text) Regex(text.map { if (it == '*') ".*" else if (it == '?') "." else Regex.escape("$it") }.joinToString(""), RegexOption.DOT_MATCHES_ALL) else null

    /** Whether it means the file [name] of a folder. */
    fun means(name: String): Boolean = if (text.endsWith("/")) name.startsWith(text) else form?.matches(name) ?: (name == text)

    /** The same for `skip`: a pattern without a slash means the last word of the name, in any folder. */
    fun skips(name: String): Boolean = means(if ('/' in text) name else name.substringAfterLast('/'))
}

internal class Recipes(private val checkout: Checkout, private val folders: ModelFolders) {
    /** The name of the package that the recipe [path] makes. */
    fun appOf(path: String): String = checkout.lines(path).map { it.words }.singleOrNull { it.size == 2 && it[0] == "app" }?.get(1) ?: refuse("$path: no line app, or more than one")

    /** [model] is needed for `{codename}` and `{device}/` only. */
    fun read(path: String, model: String?): Recipe = Reader(path, model).recipe()

    private inner class Reader(private val path: String, private val model: String?) {
        private val chain = model?.let(folders::of).orEmpty()
        private var nearest = chain.indexOf(path.substringBeforeLast("/app/", "")).let { if (it < 0) chain.size else it }
        private var app: String? = null
        private var top: Line? = null
        private var version: BuildVersion? = null
        private val parts = mutableListOf<Part>()
        private val drops = mutableListOf<Line>()
        private val patches = mutableListOf<Line>()
        private val skips = mutableListOf<String>()
        private val features = mutableSetOf<String>()

        fun recipe(): Recipe {
            read(path, emptyList())
            if (parts.isEmpty()) refuse("$path: no base, no module and no file")
            return Recipe(path, app ?: refuse("$path: no line app"), parts, drops, patches, top, skips, features, version, chain.getOrNull(nearest))
        }

        private fun read(file: String, above: List<String>) {
            for (line in checkout.lines(file)) atLine(line.at) { take(line, line.words.map { meant(it, line.at) }, file, above) }
        }

        /** A word with the names of the model in it. */
        private fun meant(word: String, at: String): String {
            if (CODENAME !in word && !word.startsWith(DEVICE)) return word
            if (model == null) refuse("$at: $word needs a model, and this app is made for none")
            if (CODENAME in word) nearest = 0
            val plain = word.replace(CODENAME, model)
            if (!plain.startsWith(DEVICE)) return plain
            val name = plain.removePrefix(DEVICE)
            val found = folders.find(model, name) ?: refuse("$at: no $name in ${chain.joinToString(" ")}")
            nearest = minOf(nearest, chain.indexOf(found.removeSuffix("/$name")))
            return found
        }

        private fun take(line: Line, words: List<String>, file: String, above: List<String>) {
            val (word, at) = words.first() to line.at
            val said = words.drop(1)
            fun wrong(): Nothing = refuse("$at: cannot read \"${line.text}\"")
            fun need(sound: Boolean) { if (!sound) wrong() }
            if (above.isNotEmpty() && word in setOf("app", "top", "version")) refuse("$at: a fragment says nothing about $word")
            when (word) {
                "app" -> { need(said.size == 1 && app == null); app = said[0] }
                "include" -> {
                    need(said.size == 1)
                    if (!checkout.isFile(said[0])) refuse("$at: no file ${said[0]}")
                    if (said[0] in above + file) refuse("$at: a circle through ${said[0]}")
                    read(said[0], above + file)
                }
                "base" -> { need(said.size in 1..2); parts += Part.Folder(said[0].removeSuffix("/"), said.getOrNull(1), at) }
                "parts" -> { need(said.size == 1); parts += Part.Optional(said[0].removeSuffix("/"), at) }
                "module" -> { need(said.size == 1); parts += Part.Module(if ('/' in said[0]) said[0].removeSuffix("/") else module(said[0], at), at) }
                "library" -> { need(said.size == 1); parts += Part.Library(said[0], at) }
                "file" -> { need(said.size == 2); if (said[0].endsWith("/menu.json")) refuse("$at: ${said[0]} is one layer of a menu. Take it with the word menu"); parts += Part.Single(said[0], inside(said[1]), at) }
                "menu" -> { need(said.size == 2); parts += Part.Menu(said[0], inside(said[1]), at) }
                "gen" -> {
                    need(said.size == 3)
                    // The numbers of the calls are those of the firmwares of this very model.
                    if (said[0] == HAL_CODES) { if (model == null) refuse("$at: $HAL_CODES needs a model, and this app is made for none"); nearest = 0 }
                    parts += Part.Made(said[0], said[1], inside(said[2]), at)
                }
                "patch" -> { need(said.size == 1); patches += Line(said[0], at) }
                "drop" -> { need(said.size == 1); drops += Line(said[0], at) }
                "top" -> { need(said.size == 1 && top == null); top = Line(said[0].removeSuffix("/"), at) }
                "skip" -> { need(said.isNotEmpty()); skips += said }
                "feature" -> { need(said.isNotEmpty() && said.all(FEATURE::matches)); features += said }
                "version" -> { need(said.size == 2 && said[0].isNotEmpty() && said[0].all { it in '0'..'9' } && version == null); version = BuildVersion(said[0], said[1]) }
                else -> wrong()
            }
        }

        private fun inside(name: String): String = name.also { require(plain(it)) { "$it is no plain name in an app" } }

        /** The folder of the module [name]: one of everybody, or one of a vendor. */
        private fun module(name: String, at: String): String {
            val found = (listOf("apps/core") + checkout.entries("vendors").map { "vendors/$it/modules" }).map { "$it/$name" }.filter(checkout::isFolder)
            if (found.size > 1) refuse("$at: the module $name is there more than once, in ${found.joinToString(" and ")}")
            return found.singleOrNull() ?: refuse("$at: no module $name in apps/core or vendors/*/modules")
        }
    }

    companion object {
        private const val CODENAME = "{codename}"
        private const val DEVICE = "{device}/"
        /** The generators: the class Target of the updater out of the data of a model, and the class HalCodes for its firmwares, see [HalClasses]. */
        const val UPDATER_TARGET = "updater-target"
        const val HAL_CODES = "hal-codes"
        val FEATURE = Regex("[a-z][a-z0-9-]*")

        fun plain(name: String): Boolean = name.split('/').none { it in setOf("", ".", "..") }
    }
}
