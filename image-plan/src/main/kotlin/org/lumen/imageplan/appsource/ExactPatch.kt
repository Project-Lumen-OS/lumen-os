// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

/**
 * A unified diff that changes one file, `+++ b/<name>`, and fits exactly or not at all: every line that it keeps or takes away has to stand
 * at its place. So a change of the shared file under such a line is noticed, and somebody looks at it and makes the diff again.
 */
internal object ExactPatch {
    private val hunk = Regex("@@ -(\\d+)(?:,(\\d+))? \\+\\d+(?:,\\d+)? @@.*")

    fun target(diff: String): String? = diff.lineSequence().firstOrNull { it.startsWith("+++ b/") }?.removePrefix("+++ b/")?.substringBefore('\t')

    fun apply(base: String, diff: String): String {
        val old = base.split('\n')
        val new = mutableListOf<String>()
        var at = 0
        val lines = diff.split('\n').iterator()
        var line = if (lines.hasNext()) lines.next() else null
        while (line != null) {
            val (first, count) = hunk.matchEntire(line)?.destructured.let { found -> if (found == null) { line = if (lines.hasNext()) lines.next() else null; continue } else found }
            val start = first.toInt() - if (count == "0") 0 else 1
            require(start in at..old.size) { "the part for line ${start + 1} is out of order or behind the end" }
            while (at < start) new += old[at++]
            line = if (lines.hasNext()) lines.next() else null
            while (line != null && line.take(1) in setOf(" ", "-", "+", "\\")) {
                val text = line.drop(1)
                when (line[0]) {
                    '+' -> new += text
                    ' ', '-' -> {
                        require(old.getOrNull(at) == text) { "does not fit at line ${at + 1}. The shared file has changed: look at it, then make the diff again" }
                        if (line[0] == ' ') new += text
                        at++
                    }
                }
                line = if (lines.hasNext()) lines.next() else null
            }
        }
        return (new + old.drop(at)).joinToString("\n")
    }
}
