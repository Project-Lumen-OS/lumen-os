// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Table

/** What an image is planned with: the models, and where their apps lie in it. */
class Planner internal constructor(val registry: Registry, internal val places: AppPlaces) {
    companion object {
        /** [module] is the folder image-plan of a checkout, and the models lie beside it. */
        fun load(module: Path): Planner = Planner(Registry.load(module), AppPlaces.load(module))
    }
}

/**
 * Where each app lies below the system directory, the table [TABLE]: `app recipe path`. Most apps have one place. A row that names recipes, with commas, is for their models, and `*` is for all others.
 * Owner, mode and label are the same for every app, see [AppLayout].
 */
internal class AppPlaces(table: Table) {
    private val places = HashMap<Pair<String, String>, String>()

    init {
        for (row in table.rows) {
            if (!path.matches(row["path"])) row.refuse("${row["path"]} is no place of a package: app/<App>/<App>.apk, below priv-app or product too, or product/overlay/<App>.apk")
            for (recipe in row["recipe"].split(',')) places.put(row["app"] to recipe, row["path"])?.let { row.refuse("${row["app"]} has a place for $recipe already, $it") }
        }
    }

    fun of(app: String, recipe: String): String = requireNotNull(places[app to recipe] ?: places[app to EVERY]) { "image-plan/$TABLE has no place for $app" }

    companion object {
        const val TABLE = "apps/places.tsv"
        private const val EVERY = "*"
        private val path = Regex("(?:product/)?(?:priv-)?app/([A-Za-z0-9]+)/\\1[.]apk|product/overlay/[A-Za-z0-9]+[.]apk")

        fun load(module: Path): AppPlaces = AppPlaces(Table.read("image-plan/$TABLE", Files.readString(regular(module.toRealPath().resolve(TABLE))), "app", "recipe", "path"))
    }
}
