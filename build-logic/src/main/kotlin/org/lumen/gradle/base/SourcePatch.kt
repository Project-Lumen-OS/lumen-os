// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

/** Why a patch does not belong on a file. */
class PatchRefused(message: String) : IllegalArgumentException(message)

/**
 * A unified diff that is applied exactly or not at all: every line that a hunk names has to be there, at the place that the
 * hunk names. The sources are pinned, so there is nothing to search for, and a patch that is one line off belongs to
 * other sources. Files are taken as bytes, one character each.
 */
class SourcePatch private constructor(val files: List<FilePatch>) {
    /** The changes of one file. [path] is its place in the source tree, [creates] says that the patch makes it. */
    class FilePatch(val path: String, val creates: Boolean, private val hunks: List<Hunk>) {
        fun apply(content: ByteArray): ByteArray {
            // every line keeps its line end, so the last one without an end is another line than the same one with it
            val before = lines(String(content, Charsets.ISO_8859_1))
            val after = ArrayList<String>(before.size)
            var next = 0
            for (hunk in hunks) {
                // a hunk that names no old line stands behind the line that it names
                val start = if (hunk.old.isEmpty()) hunk.oldStart else hunk.oldStart - 1
                if (start < next || start > before.size) throw PatchRefused("$path: the change at line ${hunk.oldStart} is outside of the file")
                after += before.subList(next, start)
                if (after.size != (if (hunk.new.isEmpty()) hunk.newStart else hunk.newStart - 1)) throw PatchRefused("$path: the change at line ${hunk.oldStart} lands at another line than ${hunk.newStart}")
                val there = before.subList(start, minOf(start + hunk.old.size, before.size))
                if (there != hunk.old) {
                    val at = hunk.old.indices.first { it >= there.size || there[it] != hunk.old[it] }
                    throw PatchRefused("$path: line ${start + at + 1} is another one than the patch expects")
                }
                after += hunk.new
                next = start + hunk.old.size
            }
            after += before.subList(next, before.size)
            return after.joinToString("").toByteArray(Charsets.ISO_8859_1)
        }
    }

    class Hunk(val oldStart: Int, val newStart: Int, val old: List<String>, val new: List<String>)

    companion object {
        private val HUNK = Regex("@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@.*\\n?")

        /** Text before, between and after the changes is a remark, as in a mail of git. */
        fun parse(bytes: ByteArray): SourcePatch {
            val text = lines(String(bytes, Charsets.ISO_8859_1))
            val files = ArrayList<FilePatch>()
            var at = 0
            while (at < text.size) {
                if (!(text[at].startsWith("--- ") && text.getOrNull(at + 1)?.startsWith("+++ ") == true)) {
                    if (HUNK.matches(text[at])) throw PatchRefused("line ${at + 1}: a change without the name of its file")
                    at++
                    continue
                }
                val path = text[at + 1].removePrefix("+++ ").trimEnd('\n').substringBefore('\t').trimEnd()
                if (!path.startsWith("b/") || ".." in path.split('/')) throw PatchRefused("line ${at + 2}: '$path' is no path below b/")
                at += 2
                val hunks = ArrayList<Hunk>()
                while (at < text.size) {
                    val (oldStart, oldSize, newStart, newSize) = HUNK.matchEntire(text[at])?.destructured ?: break
                    at++
                    val wanted = listOf(oldSize, newSize).map { it.ifEmpty { "1" }.toInt() }
                    val (old, new) = List(2) { ArrayList<String>() }
                    while (old.size < wanted[0] || new.size < wanted[1] || text.getOrNull(at)?.startsWith("\\") == true) {
                        val line = text.getOrNull(at) ?: throw PatchRefused("$path: the patch ends within a change")
                        val content = line.drop(1)
                        when (line[0]) {
                            ' ' -> { old += content; new += content }
                            '-' -> old += content
                            '+' -> new += content
                            '\n' -> { old += line; new += line } // some editors take the only blank of an empty line away
                            '\\' -> { // the line before has no end
                                val sign = text[at - 1][0]
                                if (sign != '+') old[old.lastIndex] = old.last().removeSuffix("\n")
                                if (sign != '-') new[new.lastIndex] = new.last().removeSuffix("\n")
                            }
                            else -> throw PatchRefused("$path: line ${at + 1} of the patch is no part of a change")
                        }
                        at++
                    }
                    if (old.size != wanted[0] || new.size != wanted[1]) throw PatchRefused("$path: a change has another length than it says")
                    hunks += Hunk(oldStart.toInt(), newStart.toInt(), old, new)
                }
                if (hunks.isEmpty()) throw PatchRefused("$path: no change")
                files += FilePatch(path.removePrefix("b/"), hunks.first().run { oldStart == 0 && old.isEmpty() }, hunks)
            }
            if (files.isEmpty()) throw PatchRefused("no change in this patch")
            return SourcePatch(files)
        }

        private fun lines(text: String): List<String> {
            val lines = ArrayList<String>()
            var start = 0
            while (start < text.length) {
                val end = text.indexOf('\n', start).let { if (it < 0) text.length else it + 1 }
                lines += text.substring(start, end)
                start = end
            }
            return lines
        }
    }
}
