// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.form

private val hexPattern = Regex("[0-9a-fA-F]{4}")
// Contract-specific JSON decoder: one flat object, string keys, string or boolean values.
// A duplicate (even if escaped differently) is rejected before resolving fields.
private class Rejected(val reason: String) : RuntimeException()
private fun reject(reason: String): Nothing = throw Rejected(reason)

internal class FlatJson(private val input: String) {
    private var offset = 0
    private fun bad(): Nothing = reject("invalid_json_input")
    private fun whitespace() {
        while (true) {
            when (peek()) {
                ' ', '\n', '\r', '\t' -> offset++
                else -> return
            }
        }
    }
    private fun peek(): Char? = input.getOrNull(offset)
    private fun take(c: Char): Boolean {
        if (peek() != c) return false
        offset++
        return true
    }
    private fun literal(s: String, value: Boolean): Boolean {
        if (!input.startsWith(s, offset)) bad()
        offset += s.length
        return value
    }
    private fun string(): String {
        if (!take('"')) bad()
        return buildString {
            while (true) {
                val c = peek() ?: bad()
                offset++
                when {
                    c == '"' -> break
                    c == '\\' -> {
                        val esc = peek() ?: bad()
                        offset++
                        append(when (esc) {
                            '"', '\\', '/' -> esc
                            'b' -> '\b'
                            'f' -> '\u000c'
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            'u' -> {
                                if (offset + 4 > input.length) bad()
                                val hex = input.substring(offset, offset + 4)
                                if (!hexPattern.matches(hex)) bad()
                                offset += 4
                                hex.toInt(16).toChar()
                            }
                            else -> bad()
                        })
                    }
                    c < ' ' -> bad()
                    else -> append(c)
                }
            }
        }
    }
    fun parse(): Map<String, Any> {
        whitespace()
        if (!take('{')) bad()
        whitespace()
        val data = mutableMapOf<String, Any>()
        if (!take('}')) {
            while (true) {
                val key = string()
                if (key in data) reject("duplicate_input_key")
                whitespace()
                if (!take(':')) bad()
                whitespace()
                data[key] = when (peek()) {
                    '"' -> string()
                    't' -> literal("true", true)
                    'f' -> literal("false", false)
                    else -> bad()
                }
                whitespace()
                if (take('}')) break
                if (!take(',')) bad()
                whitespace()
            }
        }
        whitespace()
        if (offset != input.length) bad()
        return data
    }
}
