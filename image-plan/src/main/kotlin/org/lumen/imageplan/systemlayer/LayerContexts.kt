// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/** The kinds of node that a system image has, with the mark of a rule that is only for one of them. */
internal enum class LayerNodeKind(val mark: String) { FILE("--"), DIRECTORY("-d"), LINK("-l") }

/**
 * The label of a path as the file contexts of an image give it, by the rules of libselinux in Android 14: a rule without a pattern wins
 * over all patterns, and of the rest the last one that matches. For a model with `labels contexts` every label comes from there, none from the base.
 */
internal class LayerContexts private constructor(private val rules: List<Rule>) {
    private class Rule(val path: Regex?, val exact: String?, val mark: String?, val label: String?) {
        fun matches(kind: LayerNodeKind, at: String) = (mark == null || mark == kind.mark) && (exact?.let { it == at } ?: path!!.matches(at))
    }

    val size get() = rules.size

    /** [path] is absolute, "/" is the root. Null if no rule matches or the rule says that there is no label. */
    fun label(path: String, kind: LayerNodeKind): String? = rules.lastOrNull { it.matches(kind, path) }?.label

    companion object {
        private const val META = ".^$?*+|[({"
        private val marks = setOf("-b", "-c", "-d", "-p", "-l", "-s", "--")
        private val labelShape = Regex("u:object_r:[a-z0-9_]+:s0")
        private val blanks = Regex("[ \t]+")

        /** [files] in the order in which an Android build joins them. */
        fun read(files: List<Pair<String, ByteArray>>): LayerContexts {
            val rules = files.flatMap { (name, bytes) ->
                val text = layerText(name, bytes)
                layerDemand(text.isEmpty() || text.endsWith("\n")) { "$name: no last line end, so its last rule would run into the next file" }
                text.split('\n').mapIndexedNotNull { index, line ->
                    val cells = line.trim().split(blanks)
                    if (cells[0].isEmpty() || cells[0].startsWith("#")) null else rule("$name line ${index + 1}", cells)
                }
            }
            layerDemand(rules.isNotEmpty()) { "file contexts: no rule" }
            val (patterns, exact) = rules.partition { it.exact == null }
            return LayerContexts(patterns + exact)
        }

        private fun rule(where: String, cells: List<String>): Rule {
            layerDemand(cells.size == 2 || cells.size == 3 && cells[1] in marks) { "$where: no rule" }
            val label = cells.last().takeIf { it != "<<none>>" }
            layerDemand(label == null || labelShape.matches(label)) { "$where: no label" }
            val mark = cells[1].takeIf { cells.size == 3 }
            val plain = plain(cells[0])
            if (plain != null) return Rule(null, plain, mark, label)
            return try {
                Rule(Regex(cells[0]), null, mark, label)
            } catch (_: IllegalArgumentException) {
                layerRefuse("$where: no pattern")
            }
        }

        /** The path of a rule without a pattern. A backslash takes the meaning from the next character. */
        private fun plain(text: String): String? {
            val path = StringBuilder()
            var at = 0
            while (at < text.length) {
                if (text[at] in META) return null
                if (text[at] == '\\' && ++at == text.length) return null
                path.append(text[at++])
            }
            return path.toString()
        }
    }
}
