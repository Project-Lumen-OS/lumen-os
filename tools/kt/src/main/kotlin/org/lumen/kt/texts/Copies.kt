// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.texts

/**
 * A text that several places show is one text. A second one with the same words in every language would stay behind when somebody corrects the first. The same English with another
 * translation is another text: a word can have two meanings, and a language one word for each.
 */
class Copies(private val files: List<TextFile>, private val rules: TextRules) {
    private class Said(val place: String, val english: String, val others: Map<String, Map<String, String>>)

    private val texts: List<Said> by lazy {
        val byFile = files.filter { !it.english }.groupBy { it.folder to it.name }
        files.filter { it.english && it.path !in rules.foreign && it.folder.removeSuffix("/res") !in rules.alone }.flatMap { file ->
            val twins = byFile[file.folder to file.name].orEmpty()
            file.own.values.filter { "" in it.forms }.map { text -> Said("${file.folder.removeSuffix("/res")}:${text.name}", text.forms.getValue("").trim(), twins.mapNotNull { twin -> twin.texts[text.name]?.let { twin.language to it.forms.mapValues { (_, said) -> said.trim() } } }.toMap()) }
        }
    }

    fun faults(): List<String> = texts.groupBy { it.english to it.others }.values.filter { it.size > 1 }.map { all -> "\"${all[0].english}\" stands ${all.size} times with the same translations: ${all.joinToString(" ") { it.place }}. " +
        "Keep one, in $SHARED if they are of several modules, and let the others name it: @string/..." }

    /** One line for each English text with several translations in a language. */
    fun others(): List<String> = texts.groupBy { it.english }.filterValues { it.size > 1 }.toSortedMap().map { (english, all) ->
        "$english\t${all.joinToString(" ") { it.place }}\t${Languages.all.filter { language -> all.map { it.others[language] }.distinct().size > 1 }.joinToString(" ")}"
    }

    private companion object { const val SHARED = "apps/core/lumen-common-strings" }
}
