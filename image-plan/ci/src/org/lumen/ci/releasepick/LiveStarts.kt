// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.releasepick

import java.nio.file.Files
import java.nio.file.Path
import java.time.DateTimeException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Registry
import org.lumen.imageplan.atRow
import org.lumen.imageplan.imageanswers.RecordVersion
import org.lumen.models.Decision
import org.lumen.models.InstallFlow
import org.lumen.models.ReleaseVersion

/** Who says that a stock may be started with Lumen Live. There are these two forms and no other one, so that a word alone opens nothing. */
internal sealed interface StartSource {
    /** The published catalog of Lumen Live with this [serial] offers [version] for the stock. */
    data class Catalog(val serial: Long, val version: ReleaseVersion) : StartSource

    /** The owner has decided it on this [day], and [written] says where that can be read. */
    data class Owner(val day: LocalDate, val written: String) : StartSource

    companion object {
        private val catalog = Regex("catalog ([1-9][0-9]{0,17}), (.+)")
        private val owner = Regex("owner ([0-9]{2}[.][0-9]{2}[.][0-9]{4}), (.+)")
        private val days = DateTimeFormatter.ofPattern("dd.MM.uuuu", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)

        /** Refuses every other [text], with what is wrong with it. */
        fun read(text: String): StartSource {
            catalog.matchEntire(text)?.destructured?.let { (serial, version) ->
                return Catalog(serial.toLong(), requireNotNull(ReleaseVersion.read(version)) { "\"$version\" in the catalog is no version of a release" })
            }
            val (day, written) = requireNotNull(owner.matchEntire(text)) {
                "the source \"$text\" is neither \"catalog SERIAL, VERSION\" nor \"owner DD.MM.YYYY, WHERE IT IS WRITTEN\""
            }.destructured
            require(RecordVersion.stated(written)) { "the decision of the owner of $day does not say where it is written" }
            return Owner(try { LocalDate.parse(day, days) } catch (_: DateTimeException) { throw IllegalArgumentException("$day is no day") }, written)
        }
    }
}

/**
 * The stocks that may be started with Lumen Live. Each row of ci/live-starts.tsv is one model code and stock with its [StartSource]. A start writes
 * nothing for good. What may be written for good is the question of revisions.tsv, and neither of the two answers follows from the other.
 */
class LiveStarts private constructor(private val sources: Map<ModelStock, StartSource>) {
    fun open(pair: ModelStock) = pair in sources

    /** What has opened it, null if it is closed. */
    internal fun source(pair: ModelStock): StartSource? = sources[pair]

    /** Why this stock is closed, null if it is open. A pair without a row, as that of a new model, gets to hear what is missing. */
    internal fun closed(profile: Profile, stock: String): String? = if (open(ModelStock(profile.id, stock))) null
        else never(profile) ?: "$TABLE has no record that this stock was ever started on a projector, or that the owner accepts a beta without that"

    companion object {
        private const val TABLE = "live-starts.tsv"
        internal const val HEAD = "model\tstock\tsource"
        /** Said by the model itself. How many slots it has decides nothing here: a trial lies in /data and needs no second one, only the installation for good does. */
        private val CLOSED = InstallFlow.NONE.word

        /** The table of the module that has this registry.toml. */
        fun load(registryFile: Path, registry: Registry): LiveStarts = parse(Files.readString(registryFile.resolveSibling("ci/$TABLE")), registry)

        internal fun parse(text: String, registry: Registry): LiveStarts {
            val lines = text.removeSuffix("\n").lines()
            val sources = mutableMapOf<ModelStock, StartSource>()
            val head = lines.indexOfFirst { !it.startsWith('#') }
            for ((index, line) in lines.withIndex()) if (index >= head) atRow(TABLE, index + 1) {
                if (index == head) return@atRow require(line == HEAD) { "another head than ${HEAD.replace('\t', ' ')}" }
                val cells = line.split('\t')
                require(cells.size == 3) { "3 cells are needed" }
                val (model, stock, source) = cells
                val profile = requireNotNull(registry.profiles.values.singleOrNull { model in it.members && stock in it.versions }) { "$model $stock is not declared" }
                never(profile)?.let { throw IllegalArgumentException("$model $stock: $it") }
                require(RecordVersion.stated(source)) { "$model $stock has no source" }
                val read = try { StartSource.read(source) } catch (wrong: IllegalArgumentException) { throw IllegalArgumentException("$model $stock: ${wrong.message}") }
                require(sources.put(ModelStock(model, stock), read) == null) { "$model $stock is there twice" }
            }
            return LiveStarts(sources)
        }

        /** What no row opens. */
        private fun never(profile: Profile): String? = when (profile.decision) {
            Decision.HOLD -> "the model is on hold"
            Decision.NEVER_PUBLISHED -> "the model is never published"
            Decision.OPEN, Decision.LIVE_ONLY, Decision.OUTSIDE_WAVE -> if (profile.routes.flow != CLOSED) null else "no way onto this projector is open, install_flow in its model.toml is $CLOSED"
        }
    }
}
