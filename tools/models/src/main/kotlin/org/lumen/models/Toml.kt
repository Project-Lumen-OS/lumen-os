// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

/** A TOML text that nobody here reads: a syntax of TOML outside the subset below, or a broken file. */
class TomlException(message: String) : IllegalArgumentException(message)

private val blanks = Regex("\\s+")

/** The words of [text], whatever blanks stand between them. Many keys have a list in this form. */
fun words(text: String): List<String> = text.split(blanks).filter { it.isNotEmpty() }

/** One value of the TOML subset: a string or an array of strings. */
sealed interface TomlValue {
    data class Str(val value: String) : TomlValue
    data class Strings(val items: List<String>) : TomlValue
}

/** [top] holds the keys before the first table, [tables] each `[name]` table in file order, and [rows] every `[[name]]` in the order of the file. */
class TomlDoc(val top: Map<String, TomlValue>, val tables: Map<String, Map<String, TomlValue>>, val rows: Map<String, List<Map<String, TomlValue>>>)

/**
 * The subset of TOML the model files of the tree are written in (devices/<code>/model.toml and the family files
 * vendors/<vendor>/<axis>/<family>/<family>.toml), and changes/notes.toml: comments, `[table]` and `[[row]]` headers, bare or quoted keys, strings
 * in single quotes, or in double ones if nothing in them is escaped, and arrays of strings, which may go over several lines with a comment behind each. Anything
 * else is refused with its line, never skipped: a descriptor read half would plan the wrong image. Key order is file order.
 */
object Toml {
    private val BARE = Regex("[A-Za-z0-9_-]+")
    private val HEADER = Regex("(?:\\[([A-Za-z0-9_-]+)\\]|\\[\\[([A-Za-z0-9_-]+)\\]\\])\\s*(#.*)?")

    /** [lists] says that the reader of the text knows [TomlDoc.rows]. For everybody else such a header is one outside the subset. */
    fun parse(text: String, path: String, lists: Boolean = false): TomlDoc {
        val top = LinkedHashMap<String, TomlValue>()
        val tables = LinkedHashMap<String, LinkedHashMap<String, TomlValue>>()
        val rows = LinkedHashMap<String, MutableList<Map<String, TomlValue>>>()
        var current: LinkedHashMap<String, TomlValue> = top
        val lines = text.split('\n')
        var next = 0
        while (next < lines.size) {
            val line = lines[next++].trim()
            val where = "$path:$next"
            if (line.isEmpty() || line.startsWith("#")) continue
            if (line.startsWith("[")) {
                val (name, row) = HEADER.matchEntire(line)?.takeIf { lists || it.groupValues[1].isNotEmpty() }?.destructured ?: throw TomlException("$where: a table header outside the subset: $line")
                current = LinkedHashMap()
                if (row.isNotEmpty()) rows.getOrPut(row, ::mutableListOf) += current
                else if (tables.put(name, current) != null) throw TomlException("$where: table [$name] twice")
                continue
            }
            val cur = Cursor(line, where) { lines.getOrNull(next)?.trim()?.also { next++ } }
            val key = cur.key()
            cur.skipSpace()
            cur.expect('=')
            cur.skipSpace()
            val value = cur.value()
            cur.skipSpace()
            if (!cur.atEnd() && cur.peek() != '#') throw TomlException("$where: text after the value: ${cur.rest()}")
            if (key in current) throw TomlException("$where: key $key twice")
            current[key] = value
        }
        return TomlDoc(top, tables, rows)
    }

    /** [more] gives the line below, for an array that is not closed yet. */
    private class Cursor(var s: String, val where: String, val more: () -> String?) {
        var i = 0

        fun atEnd() = i >= s.length
        fun peek() = s[i]
        fun rest() = s.substring(i)
        fun skipSpace() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\t')) i++
        }

        fun expect(c: Char) {
            if (atEnd() || s[i] != c) throw TomlException("$where: expected '$c' at column ${i + 1}")
            i++
        }

        private fun quoted() = !atEnd() && (peek() == '\'' || peek() == '"')

        fun string(): String {
            if (!quoted()) throw TomlException("$where: expected a string at column ${i + 1}")
            val quote = peek()
            val end = s.indexOf(quote, i + 1)
            if (end < 0) throw TomlException("$where: a string is not closed")
            val v = s.substring(i + 1, end)
            if (quote == '"' && '\\' in v) throw TomlException("$where: an escaped sign, which only a string in single quotes can have as it is")
            i = end + 1
            return v
        }

        fun key(): String {
            if (quoted()) return string()
            val m = BARE.matchAt(s, i) ?: throw TomlException("$where: a key outside the subset: $s")
            i += m.value.length
            return m.value
        }

        fun value(): TomlValue {
            if (atEnd()) throw TomlException("$where: no value")
            return when (peek()) {
                '\'', '"' -> TomlValue.Str(string())
                '[' -> stringArray()
                else -> throw TomlException("$where: a value outside the subset (strings only): ${rest()}")
            }
        }

        private fun stringArray(): TomlValue {
            expect('[')
            val items = ArrayList<String>()
            skipLines()
            while (peek() != ']') {
                items.add(string())
                skipLines()
                if (peek() != ',') break
                i++
                skipLines()
            }
            expect(']')
            return TomlValue.Strings(items)
        }

        /** To the next character of an array, which can stand in a line below. */
        private fun skipLines() {
            skipSpace()
            while (atEnd() || peek() == '#') {
                s = more() ?: throw TomlException("$where: an array is not closed")
                i = 0
                skipSpace()
            }
        }
    }
}
