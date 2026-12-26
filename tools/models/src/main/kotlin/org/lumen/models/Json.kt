// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

/** A value of a JSON text. Two are equal if they say the same, in whatever order of the keys. */
sealed interface Json {
    /** Keeps the order of the text. */
    data class Table(val of: Map<String, Json>) : Json {
        operator fun get(key: String): Json? = of[key]
        fun text(key: String): String = (of[key] as? Text ?: wrong(key, "text")).of
        fun number(key: String): Long = (of[key] as? Word)?.of?.toLongOrNull() ?: wrong(key, "number")
        fun flag(key: String): Boolean = (of[key] as? Word)?.of?.toBooleanStrictOrNull() ?: wrong(key, "true or false")
        fun table(key: String): Table = of[key] as? Table ?: wrong(key, "table")
        fun row(key: String): List<Json> = (of[key] as? Row ?: wrong(key, "list")).of
        /** The same with another value for [key], in its place or at the end. */
        fun with(key: String, value: Any?): Table = Table(of + (key to of(value)))
        private fun wrong(key: String, what: String): Nothing = throw IllegalArgumentException("$key is no $what but ${of[key]?.line() ?: "missing"}")
    }
    data class Row(val of: List<Json>) : Json
    data class Text(val of: String) : Json

    /** A whole number, true, false or null. */
    data class Word(val of: String) : Json

    /** On one line, byte for byte as json.dumps of Python writes it with ensure_ascii off. */
    fun line(): String = StringBuilder().also { write(it) }.toString()

    /** On many lines, each level [indent] signs further in, byte for byte as json.dumps writes it: what the channels of the updates have, and the lists of Lumen OS Live. */
    fun pretty(indent: Int): String = pretty(" ".repeat(indent), "\n")

    private fun pretty(step: String, end: String): String = when {
        this is Table && of.isNotEmpty() -> of.entries.joinToString(",", "{", "$end}") { (key, value) -> "$end$step${Text(key).line()}: ${value.pretty(step, end + step)}" }
        this is Row && of.isNotEmpty() -> of.joinToString(",", "[", "$end]") { "$end$step${it.pretty(step, end + step)}" }
        else -> line()
    }

    private fun write(out: StringBuilder) {
        when (this) {
            is Table -> {
                out.append('{')
                of.entries.forEachIndexed { index, (key, value) ->
                    if (index > 0) out.append(", ")
                    quote(key, out)
                    out.append(": ")
                    value.write(out)
                }
                out.append('}')
            }
            is Row -> {
                out.append('[')
                of.forEachIndexed { index, value ->
                    if (index > 0) out.append(", ")
                    value.write(out)
                }
                out.append(']')
            }
            is Text -> quote(of, out)
            is Word -> out.append(of)
        }
    }

    companion object {
        private val short = mapOf('"' to "\\\"", '\\' to "\\\\", '\n' to "\\n", '\r' to "\\r", '\t' to "\\t", '\b' to "\\b", '\u000c' to "\\f")

        private fun quote(text: String, out: StringBuilder) {
            out.append('"')
            for (c in text) out.append(short[c] ?: if (c < ' ') "\\u%04x".format(c.code) else "$c")
            out.append('"')
        }

        fun table(vararg pairs: Pair<String, Any?>): Table = Table(pairs.associate { (key, value) -> key to of(value) })

        /** A value of Kotlin. */
        fun of(value: Any?): Json = when (value) {
            is Json -> value
            is String -> Text(value)
            is Boolean, is Int, is Long, null -> Word("$value")
            is Iterable<*> -> Row(value.map(::of))
            else -> throw IllegalArgumentException("no value of JSON: $value")
        }

        /** Refuses a key that is there twice and a number that json.dumps would write in another way. */
        fun parse(bytes: ByteArray): Json = Reader(bytes.decodeToString(throwOnInvalidSequence = true)).whole()
    }

    private class Reader(private val text: String) {
        private var at = 0

        fun whole(): Json = value().also { space(); need(at == text.length) { "something behind the end" } }

        private fun need(sound: Boolean, what: () -> String) = require(sound) { "${what()} in line ${text.take(at).count { it == '\n' } + 1}" }
        private fun space() { while (at < text.length && text[at] in " \t\r\n") at++ }
        private fun next(): Char { space(); need(at < text.length) { "no end" }; return text[at] }
        private fun take(c: Char) { need(next() == c) { "no $c" }; at++ }

        private fun value(): Json = when (next()) {
            '{' -> Table(linkedMapOf<String, Json>().also { all -> list('{', '}') {
                val key = string()
                take(':')
                need(all.put(key, value()) == null) { "the key $key twice" }
            } })
            '[' -> Row(mutableListOf<Json>().also { all -> list('[', ']') { all += value() } })
            '"' -> Text(string())
            else -> {
                val word = WORD.matchAt(text, at)?.value.orEmpty()
                need(word.isNotEmpty()) { "no value" }
                at += word.length
                Word(word)
            }
        }

        private fun list(open: Char, close: Char, item: () -> Unit) {
            take(open)
            if (next() == close) { at++; return }
            while (true) {
                item()
                if (next() == close) { at++; return }
                take(',')
            }
        }

        private fun string(): String {
            val out = StringBuilder()
            take('"')
            while (true) {
                need(at < text.length && text[at] >= ' ') { "no end of a string" }
                when (val c = text[at++]) {
                    '"' -> return out.toString()
                    '\\' -> out.append(escaped())
                    else -> out.append(c)
                }
            }
        }

        private fun escaped(): Char {
            need(at < text.length) { "no end of a string" }
            val c = text[at++]
            if (c == 'u') {
                val code = text.substring(at, minOf(at + 4, text.length))
                need(code.matches(HEX)) { "no character" }
                at += 4
                return code.toInt(16).toChar()
            }
            val plain = ESCAPED.indexOf(c)
            need(plain >= 0) { "no character" }
            return MEANT[plain]
        }

        private companion object {
            /** A fraction or an exponent has no single way to be written, and no menu has one. */
            val WORD = Regex("(?:true|false|null|0|-?[1-9][0-9]*)(?![0-9A-Za-z.+-])")
            val HEX = Regex("[0-9A-Fa-f]{4}")
            const val ESCAPED = "\"\\/nrtbf"
            const val MEANT = "\"\\/\n\r\t\b\u000c"
        }
    }
}
