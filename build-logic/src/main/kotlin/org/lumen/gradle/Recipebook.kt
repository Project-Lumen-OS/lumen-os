// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.Project
import org.lumen.imageplan.appsource.AppModule
import org.lumen.imageplan.appsource.Checkout
import org.lumen.imageplan.appsource.ModelFolders
import org.lumen.imageplan.appsource.Part
import org.lumen.imageplan.appsource.Recipe
import org.lumen.imageplan.appsource.Recipes

/** What an app or a module is made of, by names of the checkout: [folders] with `src` and `res`, single [files], the [libraries] of others, and [said], the files that say so. [made] has a source that a generator writes. */
internal class Ingredients(val folders: List<String>, val files: List<String>, val libraries: List<String>, val said: List<String>, val made: Boolean = false)

/**
 * The recipes of the apps and the module.conf of the shared modules (image-plan/README-apps.md), for the tests. It is the reader that makes the packages, so a test is compiled of what its app is made of, and nobody
 * writes that down a second time.
 */
internal class Recipebook(root: File) {
    private val checkout = Checkout(root.toPath(), listOf("apps", "devices", "keys/public", "vendors"), listOf("apps/sdk"))
    private val models = ModelFolders(checkout)
    private val recipes = Recipes(checkout, models)

    /** The app [name] as [model] gets it: the recipe in the nearest folder of the model, else the one beside the sources of the app. */
    fun app(name: String, model: String?): Ingredients {
        val folders = model?.let(models::of).orEmpty()
        val nearest = folders.map { "$it/app/$name.layers" }.firstOrNull(checkout::isFile)
        return of(recipes.read(nearest ?: own.firstOrNull { recipes.appOf(it) == name } ?: throw IllegalArgumentException("$name of $model has no recipe"), model),
            folders.map { if (it == "devices/$model") "$it/model.toml" else "$it/${it.substringAfterLast('/')}.toml" })
    }

    /** What lies in [folder]: an app with its app.layers, or a module with everything that it depends on. Null for a folder that has neither. */
    fun beside(folder: String): Ingredients? = when {
        checkout.isFile("$folder/app.layers") -> of(recipes.read("$folder/app.layers", null))
        checkout.isFile("$folder/module.conf") -> closure(folder).let { all -> Ingredients(all, emptyList(), librariesOf(all), all.map { "$it/module.conf" }) }
        else -> null
    }

    /** The folder of the module [name], or [name] itself if it is a folder of the checkout. */
    fun folder(name: String): String = (if ('/' in name) listOf(name) else (listOf("apps/core") + checkout.entries("vendors").map { "vendors/$it/modules" }).map { "$it/$name" })
        .firstOrNull(checkout::isFolder) ?: throw IllegalArgumentException("there is no module $name")

    private val own by lazy { listOf("apps", "apps/overlays").flatMap { place -> checkout.entries(place).map { "$place/$it/app.layers" } }.filter(checkout::isFile) }

    private fun closure(folder: String, found: LinkedHashSet<String> = linkedSetOf()): List<String> {
        if (found.add(folder)) AppModule.read(checkout, folder).depends.forEach { closure(folder(it), found) }
        return found.toList()
    }

    private fun librariesOf(modules: List<String>) = modules.flatMap { AppModule.read(checkout, it).libraries }

    private fun of(recipe: Recipe, families: List<String> = emptyList()): Ingredients {
        val folders = recipe.parts.flatMap { part ->
            when (part) {
                is Part.Folder -> listOf(part.from)
                is Part.Module -> listOf(part.from)
                is Part.Optional -> recipe.features.map { "${part.from}/$it" }.filter(checkout::isFolder)
                else -> emptyList()
            }
        } + listOfNotNull(recipe.top?.text)
        val files = recipe.parts.filterIsInstance<Part.Single>().map { it.from }.filter { it.endsWith(".java") }
        val libraries = recipe.parts.filterIsInstance<Part.Library>().map { it.name } + librariesOf(recipe.parts.filterIsInstance<Part.Module>().map { it.from })
        // a line of a recipe knows its place, FILE:LINE, so this has the fragments too
        val said = listOf(recipe.path) + recipe.parts.map { it.at.substringBeforeLast(':') } + families
        return Ingredients(folders.distinct(), files, libraries.distinct(), said.distinct(), recipe.parts.any { it is Part.Made && it.to.endsWith(".java") })
    }

    companion object {
        private const val KEY = "lumenRecipebook"

        /** One for the whole build. */
        fun of(p: Project): Recipebook = p.rootProject.extensions.run { findByName(KEY) as Recipebook? ?: Recipebook(p.rootDir).also { add(Recipebook::class.java, KEY, it) } }
    }
}
