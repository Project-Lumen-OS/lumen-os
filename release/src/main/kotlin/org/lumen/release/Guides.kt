// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Model
import org.lumen.models.Slots

/** The guides below docs/install, which are about the projectors of XGIMI. Such a model has the one of its kind of system or of its interface to the hardware, never one after its own name. [pages] are those that are there in every language. */
class Guides(private val pages: Set<String>) {
    /** Null for a model without such a guide. It has the overview. */
    fun of(model: Model): String? = (if (model.slots == Slots.SINGLE) "play6" else model.device("hal_family").removeSuffix("-gmpf")).takeIf { it in pages && model.name.startsWith("XGIMI ") }

    /** Where somebody reads how to install [model], in the [language] `en` or `ru`. */
    fun address(model: Model, language: String): String = "https://github.com/$REPOSITORY/blob/main/$FOLDER/${listOfNotNull(of(model), language).joinToString("/")}.md"

    companion object {
        const val FOLDER = "docs/install"
        fun of(root: Path): Guides = Files.list(root.resolve(FOLDER)).use { all -> Guides(all.filter { page -> listOf("en", "ru").all { Files.isRegularFile(page.resolve("$it.md")) } }.map { "${it.fileName}" }.toList().toSet()) }
    }
}
