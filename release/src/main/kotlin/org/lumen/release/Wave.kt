// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.lumen.models.ReleaseVersion

/** How a version goes out: with updates over the air, or as one of Lumen OS Live alone, which nobody installs for good. */
enum class Way { OTA, LIVE }

/** The release that a model gets next. [last] and its [day] are null for a model that has none yet, [decision] as long as somebody holds it back. */
class NextRelease(val model: String, val last: ReleaseVersion?, val day: LocalDate?, val next: ReleaseVersion, val way: Way, val group: Int, val decision: String?)

/** The next releases of all models that get one, in the order of the table. Its head has the words. */
class Wave(val rows: List<NextRelease>) {
    private val known = rows.associateBy { it.model }

    operator fun get(model: String): NextRelease? = known[model]

    companion object {
        const val FILE = "tools/release/wave.tsv"
        private const val NONE = "-"

        fun read(text: String): Wave {
            val seen = HashSet<String>()
            return Wave(text.lines().withIndex().filter { (_, line) -> line.isNotEmpty() && !line.startsWith("#") }.map { (index, line) ->
                val at = "$FILE:${index + 1}"
                val cells = line.split('\t')
                require(cells.size == 7 && cells.none { it.isEmpty() }) { "$at: model, last, day, next, way, group and decision" }
                val (model, last, day, next, way) = cells
                require(seen.add(model)) { "$at: $model is there twice" }
                fun version(said: String) = requireNotNull(ReleaseVersion.read(said)) { "$at: $said is no version" }
                require((last == NONE) == (day == NONE)) { "$at: last and day belong together" }
                NextRelease(model, last.takeIf { it != NONE }?.let(::version), day.takeIf { it != NONE }?.let { day("$at: $it", it) }, version(next),
                    requireNotNull(Way.entries.singleOrNull { it.name.lowercase() == way }) { "$at: way is ota or live, not $way" },
                    requireNotNull(cells[5].toIntOrNull()) { "$at: group ${cells[5]} is no number" }, cells[6].takeIf { it != "open" })
            })
        }
    }
}

/** The day [said], or a refusal that begins with [what]. */
internal fun day(what: String, said: String): LocalDate = try { LocalDate.parse(said) } catch (_: DateTimeParseException) { throw IllegalArgumentException("$what is no day") }
