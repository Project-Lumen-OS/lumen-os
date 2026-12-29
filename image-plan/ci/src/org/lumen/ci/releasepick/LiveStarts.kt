// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.releasepick

import java.time.DateTimeException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Registry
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
 * The stocks that may be started with Lumen Live: those that `starts` in the table release of a model names, each with its [StartSource]. A start writes nothing for good. What may be written for good
 * is said by `install` there, see [Profile.verdict], and neither of the two answers follows from the other.
 */
class LiveStarts private constructor(private val sources: Map<ModelStock, StartSource>) {
    fun open(pair: ModelStock) = pair in sources

    /** On any code of the model: one image serves all of them, and a stock can be that of a sister alone. */
    fun open(profile: Profile, stock: String) = profile.members.any { open(ModelStock(it, stock)) }

    /** What has opened it, null if it is closed. */
    internal fun source(pair: ModelStock): StartSource? = sources[pair]

    /** Why this stock is closed, null if it is open. A pair without a line, as that of a new model, gets to hear what is missing. */
    internal fun closed(profile: Profile, stock: String): String? = if (open(profile, stock)) null
        else never(profile) ?: "${place(profile)} has no record that this stock was ever started on a projector, or that the owner accepts a beta without that"

    companion object {
        /** Said by the model itself. How many slots it has decides nothing here: a trial lies in /data and needs no second one, only the installation for good does. */
        private val CLOSED = InstallFlow.NONE.word
        private fun place(profile: Profile) = "starts in devices/${profile.id}/model.toml"

        fun of(registry: Registry): LiveStarts = LiveStarts(registry.profiles.values.flatMap { profile -> profile.starts.map { line ->
            fun wrong(what: String): Nothing = throw IllegalArgumentException("${place(profile)}: ${line.code} ${line.stock}: $what")
            never(profile)?.let(::wrong)
            ModelStock(line.code.lowercase(), line.stock) to try { StartSource.read(line.word) } catch (refused: IllegalArgumentException) { wrong("${refused.message}") }
        } }.toMap())

        /** What no line opens. */
        private fun never(profile: Profile): String? = when (profile.decision) {
            Decision.HOLD -> "the model is on hold"
            Decision.NEVER_PUBLISHED -> "the model is never published"
            Decision.OPEN, Decision.LIVE_ONLY, Decision.OUTSIDE_WAVE -> if (profile.routes.flow != CLOSED) null else "no way onto this projector is open, install_flow in its model.toml is $CLOSED"
        }
    }
}
