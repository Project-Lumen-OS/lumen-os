// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.time.LocalDate
import java.time.ZoneOffset
import org.lumen.ci.imagerun.KnownRelease
import org.lumen.ci.imagerun.triedVersion
import org.lumen.imageplan.Registry
import org.lumen.models.Models
import org.lumen.release.NextRelease
import org.lumen.release.ReleaseTags
import org.lumen.release.Wave

/**
 * The table of the next releases behind what is out, so that nobody types it. A row whose version is out moves on: what is out becomes `last`, its day becomes `day`, and `next` is the version that a
 * trial of this model would try, by the one rule for that. The way and the group of a model stay. What moves on gets the word [PRESS]: the next press of the button may take it, and nobody has to write
 * anything before. A row whose version is not out yet stays as it is.
 *
 * Whether a model gets a beta, that it gets its first one, and that it is held back is the word of a person: no row comes or goes here, and one that says [OPEN] goes on saying it.
 */
internal class NextWave(private val wave: Wave, private val models: Models, private val registry: Registry, releases: List<HubRelease>, tags: Collection<String>) {
    private val names = ReleaseTags(models.all)
    private val out = releases.filter { !it.draft }.associateBy { it.tag }
    /** Also those that were taken back: their numbers are used up. */
    private val known = (out.keys + tags).mapNotNull(names::of)

    fun rows(): List<NextRelease> = wave.rows.map { row ->
        val own = known.filter { it.model.id == row.model }
        val newest = own.maxOfOrNull { it.version } ?: return@map row
        if (newest < row.next) return@map row
        val next = triedVersion(own.map { KnownRelease(it.tag, row.model, "${it.version}", it.tag in out) }, registry.model(row.model), null)
        // Whoever has taken a beta back has the one before it, and is told everything since that day.
        val day = own.filter { it.tag in out }.maxByOrNull { it.version }?.let { out.getValue(it.tag).published }?.let { LocalDate.ofInstant(it, ZoneOffset.UTC) } ?: row.day
        NextRelease(row.model, newest, day, next, row.way, row.group, row.decision?.let { PRESS })
    }

    /** The same rows with the word of the [decision] for these [chosen] models, or for all. */
    fun decided(rows: List<NextRelease>, decision: String, chosen: Collection<String>): List<NextRelease> {
        require(decision.matches(Regex("[a-z0-9][a-z0-9-]{2,40}")) && decision != OPEN) { "the word of a decision is one word such as $PRESS or owner-20261225" }
        val unknown = chosen.filter { name -> rows.none { it.model == name } }
        require(unknown.isEmpty()) { "no row in ${Wave.FILE} for ${unknown.joinToString(" ")}" }
        return rows.map { row -> if (chosen.isEmpty() || row.model in chosen) NextRelease(row.model, row.last, row.day, row.next, row.way, row.group, decision) else row }
    }

    companion object {
        /** Somebody holds the model back, until a person writes another word. */
        private const val OPEN = "open"
        const val PRESS = "press"
        private val CANDIDATES = Regex("(?m)^candidates = \\[[^\\]]*]$")

        /** [text] with [rows] in the place of its own. What it says above them stays. */
        fun text(text: String, rows: List<NextRelease>): String = text.lines().takeWhile { it.isEmpty() || it.startsWith("#") }.joinToString("") { "$it\n" } +
            rows.joinToString("") { row -> listOf(row.model, row.last ?: "-", row.day ?: "-", row.next, row.way.name.lowercase(), row.group, row.decision ?: OPEN).joinToString("\t", postfix = "\n") }

        /** The file of a model with the version of its [row] and the decision about it as the one that may be built. */
        fun allowed(file: String, row: NextRelease): String {
            require(CANDIDATES.findAll(file).count() == 1) { "devices/${row.model}/model.toml has not the one line candidates = [...]" }
            return CANDIDATES.replace(file) { "candidates = ['${row.next} ${requireNotNull(row.decision)}']" }
        }

        /** One line for each row that is another one than in [before]. */
        fun changed(before: Wave, rows: List<NextRelease>): List<String> = rows.filter { row -> before[row.model]!!.let { it.next != row.next || it.decision != row.decision } }.map { row ->
            "${row.model}: ${row.last ?: "nothing"} is out since ${row.day ?: "no day"}, next is ${row.next}, ${row.decision ?: "held back"}"
        }
    }
}
