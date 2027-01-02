// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import java.time.Instant
import org.lumen.models.Mark
import org.lumen.models.Models
import org.lumen.release.Guides
import org.lumen.release.NextRelease
import org.lumen.release.Way
import org.lumen.release.need
import org.lumen.release.pageAddress

/** A release on the page of its wave, out since [published]: its [row] and the [notes] that it has, both out of the commit that it was made from, and the [address] of its image with the [size] in bytes. */
class Member(val tag: String, val row: NextRelease, val notes: List<Note>, val published: Instant, val address: String, val size: Long)

/**
 * The page of a wave, for everybody who looks at what has come out: what is new for all of its projectors, then what is new for some of them, the first betas, a table with every version, and how to get it. Russian, a
 * line, English. Its last line, which nobody sees there, has the tags of its releases: the page is always made anew out of them, see Waves.
 */
class WavePage(private val models: Models, private val guides: Guides) {
    fun text(members: List<Member>): String {
        val all = members.sortedBy { models[it.row.model].name }
        // A note can have got better words since the commit of an older release.
        val parts = Parts(models, all.associate { it.row to it.notes }, all.sortedBy { it.published }.flatMap { it.notes }.associateBy { it.id })
        val text = "${page(all, parts, Language.RU)}\n\n---\n\n${page(all, parts, Language.EN)}\n\n$BEGIN${all.joinToString(" ") { it.tag }}$END\n"
        need(text.length <= MOST) { "the page of the wave has ${text.length} characters, and GitHub takes 125000: make the notes of ${all.size} releases shorter" }
        return text
    }

    private fun page(all: List<Member>, parts: Parts, language: Language): String {
        fun name(release: NextRelease) = models.spoken(release).replace("XGIMI ", "")
        fun part(title: String, lines: List<String>) = "$title\n${lines.joinToString("\n") { "* $it" }}"
        val first = all.map { it.row }.filter { it.last == null }
        val (common, some) = parts.of(language, ::name).partition { it.first == null }
        return listOf(language.announced(all.any { it.row.next.mark == Mark.BETA }))
            .plus(common.map { part("### ${language.forAll}", it.second) })
            // The names can be thirty, too many for a title.
            .plus(if (some.isEmpty()) emptyList() else listOf("### ${language.forSome}") + some.map { (whom, lines) -> part("$whom:", lines) })
            .plus(if (first.isEmpty()) emptyList() else listOf(part("### " + language.firstOf(first.joinToString(", ", transform = ::name)), language.inside.map { models.filled(it, first, language) })))
            .plus("### ${language.versions}\n${table(all, language)}")
            .plus(listOf("### ${language.how}\n${language.get}", language.app(Notes.APP), language.tested)).joinToString("\n\n")
    }

    private fun table(all: List<Member>, language: Language): String = (listOf(language.columns, language.columns.map { "---" }) + all.map { one ->
        val model = models[one.row.model]
        listOf(model.label(), "[${one.row.next}](${pageAddress(one.tag)})" + if (one.row.way == Way.LIVE) ", ${language.liveOnly}" else "",
            // GitHub counts a megabyte like this too.
            "[${(one.size + 524_288) / 1_048_576} ${language.megabytes}](${one.address})", "[${language.columns.last().lowercase()}](${guides.address(model, language.name.lowercase())})")
    }).joinToString("\n") { it.joinToString(" | ", "| ", " |") }

    companion object {
        /** GitHub takes 125000 characters. */
        private const val MOST = 120_000
        private const val BEGIN = "<!-- wave: "
        private const val END = " -->"

        /** The tags of the releases on the page [text], none if somebody has taken its last line away. */
        fun tags(text: String): List<String> = text.trim().lines().last().takeIf { it.startsWith(BEGIN) && it.endsWith(END) }?.removeSurrounding(BEGIN, END)?.split(' ')?.filter { it.isNotEmpty() }.orEmpty()
    }
}
