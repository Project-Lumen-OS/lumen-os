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
    fun texts(releases: List<NextRelease>): Map<Language, String> = Language.entries.associateWith { text(releases, it) }

    private fun text(releases: List<NextRelease>, language: Language): String {
        fun name(release: NextRelease) = models[release.model].label().replace(CODES, "")
        val news = LinkedHashMap<Note, MutableList<NextRelease>>()
        for (release in releases) for (note in notes.of(release)) news.getOrPut(note) { mutableListOf() } += release
        val parts = news.entries.groupBy({ it.value.toList() }, { it.key }).entries.sortedByDescending { it.key.size }
        fun filled(line: String, whom: List<NextRelease>) = line.replace("{maker}", whom.map { models[it.model].name.substringBefore(' ') }.distinct().singleOrNull() ?: "XGIMI")
        return listOf(language.announced(releases.any { it.next.mark == Mark.BETA }), releases.joinToString("\n") { "* ${language.row(name(it), it.next, it.way)}" }).plus(parts.map { (whom, own) ->
            (if (whom.size == releases.size) language.forAll else language.only(whom.joinToString(", ", transform = ::name))) + "\n" + own.joinToString("\n") { "* ${filled(it.text.getValue(language), whom)}" }
        }).plus(listOf(language.get, language.tested)).joinToString("\n\n", postfix = "\n")
    }

    /** The codes behind a name, which nobody says. */
    private companion object { val CODES = Regex(" \\([^)]*\\)") }
}
