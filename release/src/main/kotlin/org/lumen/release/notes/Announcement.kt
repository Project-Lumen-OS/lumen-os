// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import org.lumen.models.Mark
import org.lumen.models.Models
import org.lumen.release.NextRelease

/**
 * The draft of the announcement of several releases at once, out of the notes that their pages have. What is new for all of them comes first, then what is new for a part of them, the largest part
 * first. A person reads it, makes it shorter and sends it. Nothing here does.
 */
class Announcement(private val models: Models, private val notes: Notes) {
    /** [page] is the address of the page of the wave, null if it has none. */
    fun texts(releases: List<NextRelease>, page: String? = null): Map<Language, String> = Language.entries.associateWith { text(releases, page, it) }

    private fun text(releases: List<NextRelease>, page: String?, language: Language): String =
        listOf(language.announced(releases.any { it.next.mark == Mark.BETA }), releases.joinToString("\n") { "* ${language.row(models.spoken(it), it.next, it.way)}" })
            .plus(Parts(models, releases.associateWith(notes::of)).of(language, models::spoken).map { (title, lines) -> "$title\n" + lines.joinToString("\n") { "* $it" } })
            .plus(listOfNotNull(page?.let(language::wave), language.get, language.tested)).joinToString("\n\n", postfix = "\n")
}

/**
 * What several releases tell their users, each note once: what all of them have comes first, then what a part of them has, the largest part first. The releases can be of several commits, and a note is the
 * same one in all of them by its id, with the [words] of one. A first beta stands with the others where a note is about its model too, though nothing is new there.
 */
internal class Parts(private val models: Models, private val notes: Map<NextRelease, List<Note>>, private val words: Map<String, Note> = notes.values.flatten().associateBy { it.id }) {
    private val parts = notes.values.flatten().map { it.id }.distinct().groupBy { id -> notes.filter { (release, own) -> own.any { it.id == id } || words.getValue(id).isIn(release) }.keys }.entries.sortedByDescending { it.key.size }

    /** The title of each part, which says whose it is, with its lines. */
    fun of(language: Language, name: (NextRelease) -> String): List<Pair<String, List<String>>> = parts.map { (whom, ids) ->
        val others = notes.keys - whom
        fun names(of: Set<NextRelease>) = of.joinToString(", ", transform = name)
        val title = if (others.isEmpty()) language.forAll else if (others.size < whom.size) language.allBut(names(others)) else language.only(names(whom))
        title to ids.map { models.filled(words.getValue(it).text.getValue(language), whom, language) }
    }
}

/** What people call the projector of a [release]: its name without the codes behind it. */
internal fun Models.spoken(release: NextRelease): String = this[release.model].label().replace(CODES, "")

/** A [line] with the makers of these projectors. */
internal fun Models.filled(line: String, whom: Collection<NextRelease>, language: Language): String = line.replace("{maker}", whom.map { this[it.model].name.substringBefore(' ') }.distinct().joinToString(language.or))

private val CODES = Regex(" \\([^)]*\\)")
