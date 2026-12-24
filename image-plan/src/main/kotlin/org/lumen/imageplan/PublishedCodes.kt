// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path

/**
 * The highest version code that each package went out with, in [TABLE]: `app line package code name release seen waits`. Android takes a package with a lower code as no update,
 * so no later one may have it. [Row.line] is a model, a line of models, or `*` for every model without a row of its own. [Row.seen] is `image` if the numbers were read out
 * of the package in the published image, and `source` if they were read out of the sources of that release only. It is `store` if Lumen Store has delivered the package:
 * Android goes on running that copy until an image brings a higher code, so an equal one is not enough. A package that never went out has `-` from its code on.
 * [Row.waits] is a lower code that goes in today and waits until somebody has decided about it. A checking build is made with it, and no image with the version of a release.
 */
internal class PublishedCodes(val rows: List<Row>) {
    data class Row(val app: String, val line: String, val owner: String, val code: Int?, val version: String?, val release: String?, val seen: String?, val waits: Int?) {
        /** The lowest code that the next image may have, null for a package that never went out. */
        val least: Int? = if (code != null && seen == STORE) code + 1 else code
    }

    private val known = rows.associateBy { it.app to it.line }

    /** The row for [app], a name with the prefix Lumen, in the images of [profile]. Null if nobody has said a word about it. */
    fun of(profile: Profile, app: String): Row? = listOfNotNull(profile.id, profile.hardware.line, EVERY).firstNotNullOfOrNull { known[app.removePrefix("Lumen") to it] }

    /** Why no release of [profile] may have the package [now] as its [app], null if nothing speaks against it. A row that waits is no permission here. */
    fun against(profile: Profile, app: String, now: PackageIdentity): String? {
        val row = of(profile, app) ?: return "$app of ${profile.id} has no row, and a package that never went out has one that says so"
        return if (row.least == null || (now.code ?: 0) >= row.least) null else "$app of ${profile.id} would be $now, and ${row.code} went out with ${row.release}"
    }

    companion object {
        const val TABLE = "published/codes.tsv"
        private const val EVERY = "*"
        private const val NONE = "-"
        private const val STORE = "store"
        val header = "app line package code name release seen waits".split(' ')
        private val sources = setOf("image", "source", STORE)
        private val word = Regex("[A-Za-z0-9]+")
        private val place = Regex("[*]|[a-z0-9-]+")
        private val owner = Regex("[a-z][a-z0-9_]*(?:[.][a-z][a-z0-9_]*)+")
        private val tag = Regex("[a-z0-9][a-z0-9.-]*")

        fun load(module: Path): PublishedCodes = parse(Files.readString(regular(module.resolve(TABLE))))

        fun parse(text: String): PublishedCodes {
            val lines = text.removeSuffix("\n").split('\n')
            require(lines.first() == header.joinToString("\t")) { "$TABLE needs the header ${header.joinToString(" ")}" }
            val seen = mutableSetOf<Pair<String, String>>()
            return PublishedCodes(lines.drop(1).mapIndexed { index, line ->
                atRow(TABLE, index + 2) { row(line.split('\t')).also { require(seen.add(it.app to it.line)) { "two rows for ${it.app} of ${it.line}" } } }
            })
        }

        private fun number(text: String): Int? = text.toIntOrNull()?.takeIf { it > 0 && "$it" == text }

        private fun row(cells: List<String>): Row {
            require(cells.size == header.size) { "${header.size} cells are needed" }
            val (app, line, name, code, version) = cells
            require(word.matches(app) && place.matches(line) && owner.matches(name)) { "no app, no line or no package" }
            if (code == NONE) {
                require(cells.drop(4).all { it == NONE }) { "a package that never went out has no version, release or fall" }
                return Row(app, line, name, null, null, null, null, null)
            }
            val (release, seen, waits) = cells.drop(5)
            val published = requireNotNull(number(code)) { "no version code" }
            require(version != NONE && version.isNotBlank() && tag.matches(release) && seen in sources) { "no version, no release, or nobody has said where they were read" }
            val lower = if (waits == NONE) null else requireNotNull(number(waits)?.takeIf { it < published }) { "what waits for the owner is no lower code" }
            return Row(app, line, name, published, version, release, seen, lower)
        }
    }
}
