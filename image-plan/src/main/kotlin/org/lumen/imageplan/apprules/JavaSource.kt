// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

/** One Java source as far as the rules read it: the constants of its enums and whether a word is used. The compiler has the last word about everything else. */
internal class JavaSource(val name: String, val text: String) {
    /** One constant of an enum with its arguments as they are written. */
    class Constant(val name: String, val arguments: List<String>, val at: String)

    /** [text] with blanks in the place of every comment and of all that stands in quotes, so a place is the same in both. */
    val code: String = blank(text)

    fun at(place: Int): String = "$name:${1 + (0 until place).count { text[it] == '\n' }}"

    /** Where the bracket at [open] ends. */
    private fun end(open: Int): Int {
        var depth = 0
        for (place in open until code.length) when (code[place]) {
            '(', '{', '[' -> depth++
            ')', '}', ']' -> if (--depth == 0) return place
        }
        throw RuleRefused("${at(open)}: a bracket without an end")
    }

    /** What stands in the brackets at [open], cut at its own commas. */
    fun arguments(open: Int): List<String> {
        val end = end(open)
        val cuts = mutableListOf(open)
        var depth = 0
        for (place in open + 1 until end) when (code[place]) {
            '(', '{', '[' -> depth++
            ')', '}', ']' -> depth--
            ',' -> if (depth == 0) cuts += place
        }
        return (cuts + end).zipWithNext { from, to -> text.substring(from + 1, to).trim() }.takeUnless { it == listOf("") }.orEmpty()
    }

    /** The constants of the enum [type]. */
    fun constants(type: String): List<Constant> {
        val head = Regex("\\benum\\s+$type\\b[^{]*\\{").find(code) ?: throw RuleRefused("$name: no enum $type")
        val found = mutableListOf<Constant>()
        var place = head.range.last + 1
        while (true) {
            while (code[place].isWhitespace() || code[place] == ',') place++
            if (code[place] == ';' || code[place] == '}') return found
            val word = identifier.matchAt(code, place) ?: throw RuleRefused("${at(place)}: no constant of $type")
            val at = at(place)
            place = word.range.last + 1
            while (code[place].isWhitespace()) place++
            val arguments = if (code[place] == '(') arguments(place).also { place = end(place) + 1 } else emptyList()
            while (code[place].isWhitespace()) place++
            if (code[place] == '{') place = end(place) + 1
            found += Constant(word.value, arguments, at)
        }
    }

    /** The places where [word] is used and not only written about. */
    fun uses(word: Regex): List<String> = word.findAll(code).map { at(it.range.first) }.toList()

    /** What stands in quotes, each with its place, without the comments. */
    fun quotes(): List<Pair<String, String>> = quote.findAll(code).map { at(it.range.first) to text.substring(it.range.first + 1, it.range.last) }.toList()

    companion object {
        private val quote = Regex("\"[^\"\n]*\"")
        private val identifier = Regex("[A-Za-z_][A-Za-z0-9_]*")

        /** The word in the quotes of an argument, null for `null`. */
        fun quoted(argument: String): String? = when {
            argument == "null" -> null
            argument.length > 1 && argument.first() == '"' && argument.last() == '"' && '\\' !in argument && argument.count { it == '"' } == 2 -> argument.drop(1).dropLast(1)
            else -> throw RuleRefused("no plain text: $argument")
        }

        fun number(argument: String): Int? = if (argument.startsWith("0x")) argument.drop(2).toIntOrNull(16) else argument.toIntOrNull()

        private fun blank(text: String): String {
            val out = StringBuilder(text)
            var place = 0
            fun until(end: Int, from: Int = place) { for (at in from until end) if (text[at] != '\n') out[at] = ' ' }
            while (place < text.length) {
                val next = when {
                    text.startsWith("//", place) -> text.indexOf('\n', place).let { if (it < 0) text.length else it }.also { until(it) }
                    text.startsWith("/*", place) -> text.indexOf("*/", place + 2).let { if (it < 0) text.length else it + 2 }.also { until(it) }
                    text.startsWith("\"\"\"", place) -> text.indexOf("\"\"\"", place + 3).let { if (it < 0) text.length else it }.also { until(it, place + 3) } + 3
                    text[place] == '"' || text[place] == '\'' -> {
                        var end = place + 1
                        while (end < text.length && text[end] != text[place] && text[end] != '\n') end += if (text[end] == '\\') 2 else 1
                        until(minOf(end, text.length), place + 1)
                        end + 1
                    }
                    else -> place + 1
                }
                place = next
            }
            return out.toString()
        }
    }
}
