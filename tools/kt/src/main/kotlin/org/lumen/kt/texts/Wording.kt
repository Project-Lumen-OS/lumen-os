// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.texts

/**
 * How a text is written.
 *
 * 1. In every language: no word of the machinery behind an installation, no long dash, and no character that stands in for an icon (apps/core/lumen-icons has the icons).
 * 2. In English: American spelling, and a word in capitals is a known abbreviation.
 * 3. An English label, at most [LABEL] words without a mark at the end, has one capital at its beginning. Every other one belongs to a name.
 */
class Wording(private val rules: TextRules) {
    fun faults(files: List<TextFile>): List<String> = files.filter { "${it.folder}/values/${it.name}" !in rules.foreign }.flatMap { file ->
        file.texts.values.filter { it.alias == null }.flatMap { text -> text.forms.values.flatMap { said -> plain(said) + if (file.english && !text.fixed) english(said) else emptyList() }.map { "${file.path}: ${text.name}: $it" } }
    }

    private fun plain(text: String): List<String> = rules.jargon.filter { it.first.containsMatchIn(text) }.map { (_, what) -> "$what, a word that nobody shall have to know: ${text.trim()}" } +
        icon.findAll(text).map { "the character ${it.value} in the place of an icon" } + (if ('—' in text) listOf("a long dash: ${text.trim()}") else emptyList())

    internal fun english(text: String): List<String> {
        val shown = rules.phrases.fold(noWords.fold(text) { left, rest -> rest.replace(left, " ") }) { left, name -> left.replace(name, name.substringBefore(' ') + " x".repeat(name.count { it == ' ' })) }
        val words = word.findAll(shown).toList()
        val label = words.size <= LABEL && !end.containsMatchIn(text)
        return letters.findAll(shown).mapNotNull { found -> rules.spelling[found.value.lowercase()]?.let { "British spelling \"${found.value}\", American is $it" } }.toList() + words.withIndex().flatMap { (at, found) ->
            val whole = found.value.trim('\'', '’', '-')
            val parts = whole.split('-').filter { it.isNotEmpty() }
            when {
                whole.length < 2 || whole.all(Char::isDigit) -> emptyList()
                parts.all { part -> part.none(Char::isLowerCase) } -> parts.filter { part -> part.length > 1 && part.all(Char::isUpperCase) && part !in rules.names }.map { "\"$it\" in capitals is no known abbreviation" }
                !label || at == 0 || !whole[0].isUpperCase() || whole.any(Char::isDigit) || begin.containsMatchIn(shown.take(found.range.first)) || whole in rules.names || parts[0] in rules.names -> emptyList()
                else -> listOf("\"$whole\": a label has one capital, at its beginning. A name belongs into ${TextRules.NAMES}")
            }
        }
    }

    companion object {
        const val LABEL = 7
        private val word = Regex("[A-Za-z0-9][A-Za-z0-9+'’-]*")
        private val letters = Regex("[A-Za-z]+")
        private val end = Regex("[.?!…]\\s*$")
        /** A new sentence, a quotation, a part behind a colon, a path. */
        private val begin = Regex("[.:?!(“\"«»·>/]\\s*$")
        /** Placeholders, escaped characters, addresses. */
        private val noWords = listOf(Regex("%(\\d+\\$)?[sdf]"), Regex("\\\\[nt'\"]"), Regex("https?://\\S+|[\\w.-]+\\.(com|org|io|ru)(/\\S*)?"))
        /** Ticks, stars, marks, buttons of a player, arrows of a keyboard, and every emoji. The arrows of the remote are drawn as keys by IconText. */
        private val icon = Regex("[✓✔✗✘✕✖☐☑☒○●◉◯◌★☆⚙⏻⏼⏽⭘⏸⏯⏹⏺⏏❚▌♪♫ⓘℹ⚠↻↺⟳⟲⌫⇧⌨✎✏►◄▸◂▴▾△▽⇣⇡⇦⇨⇩⬅➡⬆⬇\\x{2600}-\\x{27BF}\\x{1F300}-\\x{1FAFF}]")
    }
}
