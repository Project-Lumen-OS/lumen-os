// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.texts

/**
 * Every English text has its twin in all languages, with the same placeholders and the plural forms that Android asks for in that language. An alias and a text that is not to be
 * translated stand in values/ alone, and an alias names a text that exists.
 */
class Languages(private val files: List<TextFile>, private val rules: TextRules) {
    fun faults(): List<String> {
        val byPlace = files.associateBy { Triple(it.folder, it.language, it.name) }
        // What an app can name: its own texts and those of the shared modules.
        val named = files.filter { it.english }.groupBy { it.folder }.mapValues { (_, all) -> all.flatMap { it.texts.keys }.toSet() }
        val shared = named.filterKeys { it.startsWith("apps/core/") }.values.flatten().toSet()
        val ours = files.filter { "${it.folder}/values/${it.name}" !in rules.foreign }
        return ours.map { it.folder to it.name }.distinct().flatMap { (folder, name) ->
            val english = byPlace[Triple(folder, "", name)]
            val lost = english?.texts?.values.orEmpty().mapNotNull { text -> text.alias?.takeIf { !text.fixed && it !in named.getValue(folder) && it !in shared }?.let { "${english!!.path}: ${text.name}: there is no text $it" } }
            lost + quotes(english) + all.flatMap { language -> twin(english, folder, name, language, byPlace[Triple(folder, language, name)]) }
        } + ours.filter { !it.english && it.language !in all && it.texts.isNotEmpty() }.map { "${it.path}: no language of Lumen OS" } +
            rules.foreign.filter { path -> files.none { it.path == path } }.map { "${TextRules.RULES}: there is no $it" }
    }

    /** aapt2 drops a bare quotation mark without a word. */
    private fun quotes(file: TextFile?) = file?.own?.values.orEmpty().filter { text -> text.forms.values.any(quote::containsMatchIn) }.map { "${file!!.path}: ${it.name}: a quotation mark needs a backslash. Better take the ones of print" }

    private fun twin(english: TextFile?, folder: String, name: String, language: String, file: TextFile?): List<String> {
        val (want, have) = english?.own.orEmpty() to file?.texts.orEmpty()
        val missing = want.keys - have.keys
        val path = "$folder/values-$language/$name"
        return have.keys.filter { it !in want }.map { "$path: $it: ${if (it in english?.texts.orEmpty()) "an alias or a fixed text stands in values/ alone" else "there is no such English text"}" } + quotes(file) +
            want.filterKeys { it in have }.flatMap { (key, text) -> compare(text.forms, have.getValue(key).forms, language).map { "$path: $key: $it" } } +
            (if (missing.isEmpty()) emptyList() else listOf("$path: missing: ${missing.joinToString(" ")}"))
    }

    private fun compare(english: Map<String, String>, other: Map<String, String>, language: String): List<String> {
        val plural = "other" in english
        if (("" in english) != ("" in other)) return listOf("one text in one language and several in the other")
        if (plural && other.keys != plurals.getValue(language)) return listOf("has the plural forms ${other.keys.sorted().joinToString(" ")}, and the language needs ${plurals.getValue(language).joinToString(" ")}")
        if (!plural && other.keys != english.keys) return listOf("has ${other.size} items, the English ${english.size}")
        return other.mapNotNull { (form, text) ->
            when {
                text.isBlank() -> "is empty"
                places(text) == places(english[if (plural) "other" else form].orEmpty()) -> null
                // One day and two days have words of their own in Arabic.
                language == "ar" && form in setOf("one", "two") && places(text).isEmpty() -> null
                else -> "has other placeholders than the English: ${text.trim()}"
            }
        }
    }

    private fun places(text: String): List<String> = place.findAll(text).filter { it.groupValues[2] != "%" }.map { it.groupValues[1] + it.groupValues[2] }.sorted().toList()

    companion object {
        private val quote = Regex("(?<!\\\\)\"")
        private val place = Regex("%(?:(\\d+)\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?([sdfxXc%])")
        /** The plural forms of CLDR for whole and broken numbers, as Android 14 asks for them. */
        private val plurals: Map<String, Set<String>> = mapOf("ru uk be pl" to "one few many other", "kk de tr" to "one other", "fr es it pt pt-rBR" to "one many other", "zh-rCN zh-rTW ja ko" to "other", "ar" to "zero one two few many other")
            .flatMap { (languages, forms) -> languages.split(' ').map { it to forms.split(' ').toSet() } }.toMap()
        /** The languages of Lumen OS beside English. */
        val all = plurals.keys.sorted()
    }
}
