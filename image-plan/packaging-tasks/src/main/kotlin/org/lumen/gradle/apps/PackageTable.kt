// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import org.gradle.api.GradleException
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.Table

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

/** The table apps/packages.tsv. Which Projectors share their code is said by `projector` in the table image of their [models], and each package is held to it, see AppPackage. */
class PackageTable(text: String, models: Models) {
    val rows: List<PackageRow> = Table.read("apps/packages.tsv", text, "key", "app", "model").by("key").values.map { row ->
        val (key, app, model) = listOf("key", "app", "model").map(row::get)
        if (!word.matches(key) || !word.matches(app)) row.refuse("the key and the app are names of letters and digits")
        val build = if (models.isModel(model)) models[model].image("projector") else null
        PackageRow(key, app, model, if (app == PROJECTOR) "Projector-" + (build ?: row.refuse("$model has no projector in [${Model.IMAGE}]")) else key)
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
