// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/** A TOML text the planner does not read: a syntax of TOML outside the subset below, or a broken file. */
class TomlException(message: String) : Exception(message)

/** One value of the TOML subset: a literal string, an inline table of strings or an array of strings. */
sealed interface TomlValue {
    data class Str(val value: String) : TomlValue
    data class Inline(val entries: Map<String, String>) : TomlValue
    data class Strings(val items: List<String>) : TomlValue
}

/** [top] holds the keys before the first table, [tables] each `[name]` table in file order. */
class TomlDoc(val top: Map<String, TomlValue>, val tables: Map<String, Map<String, TomlValue>>)

/**
 * The subset of TOML the model files of the tree are written in (devices/<code>/model.toml and the family files
 * vendors/<vendor>/<axis>/<family>/<family>.toml): comments, `[table]` headers, bare or 'literal' keys, 'literal'
 * strings, inline tables and arrays of 'literal' strings, which may go over several lines with a comment behind each. Anything
 * else is refused with its line, never skipped: a descriptor read half would plan the wrong image. Key order is file order.
 */
object Toml {
    private val BARE = Regex("[A-Za-z0-9_-]+")
    private val HEADER = Regex("\\[([A-Za-z0-9_-]+)\\]\\s*(#.*)?")

    fun parse(text: String, path: String): TomlDoc {
        val top = LinkedHashMap<String, TomlValue>()
        val tables = LinkedHashMap<String, LinkedHashMap<String, TomlValue>>()
        var current: LinkedHashMap<String, TomlValue> = top
        val lines = PyText.lines(text)
        var next = 0
        while (next < lines.size) {
            val line = lines[next++].trim()
            val where = "$path:$next"
            if (line.isEmpty() || line.startsWith("#")) continue
            if (line.startsWith("[")) {
                val m = HEADER.matchEntire(line) ?: throw TomlException("$where: a table header outside the subset: $line")
                val name = m.groupValues[1]
                if (name in tables) throw TomlException("$where: table [$name] twice")
                current = LinkedHashMap()
                tables[name] = current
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
        return TomlDoc(top, tables)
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

        fun literal(): String {
            expect('\'')
            val end = s.indexOf('\'', i)
            if (end < 0) throw TomlException("$where: a literal string is not closed")
            val v = s.substring(i, end)
            i = end + 1
            return v
        }

        fun key(): String {
            if (!atEnd() && peek() == '\'') return literal()
            val m = BARE.matchAt(s, i) ?: throw TomlException("$where: a key outside the subset: $s")
            i += m.value.length
            return m.value
        }

        fun value(): TomlValue {
            if (atEnd()) throw TomlException("$where: no value")
            return when (peek()) {
                '\'' -> TomlValue.Str(literal())
                '{' -> inlineTable()
                '[' -> stringArray()
                else -> throw TomlException("$where: a value outside the subset (literal strings only): ${rest()}")
            }
        }

        private fun inlineTable(): TomlValue {
            expect('{')
            val out = LinkedHashMap<String, String>()
            skipSpace()
            while (true) {
                val k = key()
                skipSpace()
                expect('=')
                skipSpace()
                if (out.put(k, literal()) != null) throw TomlException("$where: inline key $k twice")
                skipSpace()
                if (!atEnd() && peek() == ',') {
                    i++
                    skipSpace()
                    continue
                }
                expect('}')
                return TomlValue.Inline(out)
            }
        }

        private fun stringArray(): TomlValue {
            expect('[')
            val items = ArrayList<String>()
            skipLines()
            while (peek() != ']') {
                items.add(literal())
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
