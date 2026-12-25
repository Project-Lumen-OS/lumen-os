// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/** The few Python text rules the readers of the descriptions of the models rely on, as tools/devices/layered.py has them. */
internal object PyText {
    private val WS = Regex("\\s+")

    /** `str.split()` without arguments: words separated by any whitespace, no empty words. */
    fun words(s: String): List<String> = s.split(WS).filter { it.isNotEmpty() }

    /** The lines of a text read through a Python text file: split at `\n`, no empty last line after a final `\n`. */
    fun lines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val parts = text.split('\n')
        return if (parts.last().isEmpty()) parts.dropLast(1) else parts
    }

    /** `repr(str)` for the printable text the descriptors hold (quotes and escapes as Python chooses them). */
    fun repr(s: String): String {
        val q = if ('\'' in s && '"' !in s) '"' else '\''
        val sb = StringBuilder().append(q)
        for (c in s) {
            when {
                c == '\\' -> sb.append("\\\\")
                c == q -> sb.append('\\').append(c)
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c < ' ' || c == '\u007f' -> sb.append("\\x%02x".format(c.code))
                else -> sb.append(c)
            }
        }
        return sb.append(q).toString()
    }

    /** `str.isdigit()` for the ASCII digits the planner meets: non-empty and only digits. */
    fun isDigits(s: String): Boolean = s.isNotEmpty() && s.all { it in '0'..'9' }

    /** `os.path.basename` */
    fun basename(p: String): String = p.substringAfterLast('/')

    /** `os.path.dirname` */
    fun dirname(p: String): String = if ('/' in p) p.substringBeforeLast('/') else ""

    fun join(a: String, b: String): String = if (a.isEmpty()) b else "$a/$b"
}
