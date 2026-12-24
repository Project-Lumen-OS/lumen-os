// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import org.gradle.api.GradleException
import org.lumen.imageplan.Toml
import org.lumen.imageplan.TomlValue

/** The Projector is the one app whose packages differ only in their data for many models. */
private const val PROJECTOR = "LumenProjector"

/**
 * One package that is built. [key] is its name in the build, [app] that of its file on a projector, and the recipe of [model] stands for every model that
 * gets it. It is `-` for an app that no image has. Packages with the same [code] have the same classes and resources and differ only in their assets.
 */
data class PackageRow(val key: String, val app: String, val model: String, val code: String) {
    /** The others are for the Store. */
    val inImages: Boolean get() = model != "-"
}

/** The table apps/packages.tsv. Which Projectors share their code is said by `projector` in registry.toml, and each package is held to it, see AppPackage. */
class PackageTable(text: String, registry: String) {
    val rows: List<PackageRow>

    init {
        val lines = text.removeSuffix("\n").split('\n').map { it.split('\t') }
        fun wrong(line: Int, what: String): Nothing = throw GradleException("apps/packages.tsv:$line: $what")
        if (lines.first() != listOf("key", "app", "model")) wrong(1, "the columns are key, app and model")
        val builds = ProjectorBuilds(registry)
        rows = lines.drop(1).mapIndexed { index, cells ->
            if (cells.size != 3 || !cells.take(2).all(word::matches) || cells[2].isEmpty()) wrong(index + 2, "a row is a key, an app and a model")
            val (key, app, model) = cells
            PackageRow(key, app, model, if (app == PROJECTOR) "Projector-" + (builds.of(model) ?: wrong(index + 2, "registry.toml names no projector for $model")) else key)
        }
        val twice = rows.groupBy { it.key }.values.firstOrNull { it.size > 1 }
        if (twice != null) wrong(rows.indexOf(twice.last()) + 2, "the key ${twice.first().key} is there twice")
    }

    /** What `-Papp=` asks for: keys, or apps with all of their packages. */
    fun asked(words: String): List<PackageRow> {
        val names = words.split(',').map(String::trim).filter(String::isNotEmpty).toSet()
        val unknown = names.filter { name -> rows.none { it.key == name || it.app == name } }
        if (names.isEmpty() || unknown.isNotEmpty()) throw GradleException((if (names.isEmpty()) "Name an app with -Papp=" else "There is no app ${unknown.joinToString(", ")}") +
            ". The apps are ${rows.map { it.app }.distinct().sorted().joinToString(", ")}. One of several packages of an app has its own key in apps/packages.tsv.")
        return rows.filter { it.key in names || it.app in names }
    }

    private companion object { val word = Regex("[A-Za-z][A-Za-z0-9_-]*") }
}

/** The build of the Projector that each model has. A model has the value of the nearest layer above it. */
private class ProjectorBuilds(registry: String) {
    private val tables = Toml.parse(registry, "registry.toml").tables

    private fun value(table: String, key: String) = (tables[table]?.get(key) as? TomlValue.Str)?.value

    fun of(model: String): String? = generateSequence("model_$model") { value(it, "parent") }.take(tables.size + 1).firstNotNullOfOrNull { value(it, "projector") }
}
