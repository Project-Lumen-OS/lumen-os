// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import java.nio.file.Files
import java.nio.file.Path

/** What the next release brings, one file for each change (changes/README.md). [root] is the checkout. */
class Changes(private val root: Path) {
    private val folder = root.resolve(FOLDER)
    /** The names of the files. */
    val names: List<String> = Files.list(folder).use { all -> all.map { "${it.fileName}" }.filter { it.endsWith(".md") && it != "README.md" }.sorted().toList() }

    private fun text(name: String) = Files.readString(folder.resolve(name))

    /** Every file is a list: items with `- `, and lines that go on with one are indented. */
    fun problems(): List<String> = names.flatMap { name ->
        val lines = text(name).lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) listOf("$FOLDER/$name is empty") else lines.filter { !it.startsWith("- ") && !it.startsWith("  ") }.map { "$FOLDER/$name has a line that is no item of a list: ${it.take(80)}" }
    }

    /** Moves [which] of them to the top of the first list in [NEXT], the newest first, and deletes the files. Returns how many there were. */
    fun fold(which: Collection<String> = names): Int {
        val file = root.resolve(NEXT)
        val lines = Files.readString(file).split('\n')
        val heading = lines.indexOfFirst { it.startsWith("## ") }.coerceAtLeast(0)
        val at = (heading until lines.size).firstOrNull { lines[it].startsWith("- ") } ?: lines.size
        val days = days()
        val items = which.sortedByDescending { days["$FOLDER/$it"] ?: Long.MAX_VALUE }.flatMap { name -> text(name).trimEnd('\n').split('\n').filter { it.isNotBlank() } }
        Files.writeString(file, (lines.take(at) + items + lines.drop(at)).joinToString("\n"))
        which.forEach { Files.delete(folder.resolve(it)) }
        return which.size
    }

    /** When Git got each file, the last time if that was more than once. */
    private fun days(): Map<String, Long> {
        val git = ProcessBuilder("git", "log", "--diff-filter=A", "--no-renames", "--format=@%ct", "--name-only", "--", FOLDER).directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val said = git.inputReader().readLines()
        require(git.waitFor() == 0) { "Git does not say when the files of $FOLDER came" }
        var day = 0L
        return buildMap { for (line in said) if (line.startsWith("@")) day = line.drop(1).toLong() else if (line.isNotEmpty()) putIfAbsent(line, day) }
    }

    companion object {
        const val FOLDER = "changes"
        const val NEXT = "CHANGELOG-next.md"
    }
}
