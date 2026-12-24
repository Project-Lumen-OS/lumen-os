// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** What is wrong with the sources of an app, one line for each problem. A line begins with the file and the line to look at, if there is one. */
internal class SourcesRefused(val problems: List<String>) : IllegalArgumentException(problems.joinToString("\n"))

internal fun refuse(problem: String): Nothing = throw SourcesRefused(listOf(problem))

/** What [read] makes of the line [at] of a file. A refusal without a place of its own gets that one. */
internal fun <T> atLine(at: String, read: () -> T): T =
    try { read() } catch (wrong: SourcesRefused) { throw wrong } catch (wrong: IllegalArgumentException) { refuse("$at: ${wrong.message}") }

/**
 * The files of the checkout that an app may be made of, by their names relative to its root. They are those below [places] and not below
 * [without], which is what the task assembleApps declares as its input. Whatever else a recipe names is refused, so no app is made of a
 * file that Gradle does not know. A folder `build` holds outputs and is never looked at. A link is refused, but for the tests with [links]: they
 * make a second checkout out of links and a few changed files.
 */
internal class Checkout(root: Path, private val places: List<String>, private val without: List<String> = emptyList(), private val links: Boolean = false) {
    private val root: Path = root.toRealPath()
    private val texts = HashMap<String, String>()
    private val folders = HashMap<String, Map<String, String>>()

    private fun String.isBelow(folders: List<String>) = folders.any { this == it || startsWith("$it/") }

    private fun place(name: String): Path {
        val path = name.removeSuffix("/")
        if (path.split('/').any { it in setOf("", ".", "..") }) refuse("$name: no plain name below the checkout")
        if (!path.isBelow(places) || path.isBelow(without)) refuse("$name: an app is made of files below ${places.joinToString(" ")} only" + if (without.isEmpty()) "" else ", not below ${without.joinToString(" ")}")
        return root.resolve(path)
    }

    private val how = if (links) emptyArray() else arrayOf(NOFOLLOW_LINKS)

    fun isFolder(name: String): Boolean = Files.isDirectory(place(name), *how)

    /** Also says no for something that is there and no plain file. */
    fun isFile(name: String): Boolean = place(name).let { file ->
        if (!links && Files.isSymbolicLink(file)) refuse("$name: a link")
        Files.isRegularFile(file, *how)
    }

    fun bytes(name: String): ByteArray {
        if (!isFile(name)) refuse("$name: no such file")
        return Files.readAllBytes(place(name))
    }

    fun text(name: String): String = texts.getOrPut(name) { atLine(name) { utf8(bytes(name)) } }

    /** The lines of a table or a recipe without comments and blank ones, each one with its place. */
    fun lines(name: String): List<Line> = text(name).lineSequence().mapIndexed { index, line -> Line(line.substringBefore('#').trim(), "$name:${index + 1}") }.filter { it.text.isNotEmpty() }.toList()

    /** The names of what an app may take directly out of the folder [name], in order. Empty if there is no such folder. */
    fun entries(name: String): List<String> = if (!isFolder(name)) emptyList() else Files.list(place(name)).use { all -> all.map { "${it.fileName}" }.toList() }
        .filter { it != OUTPUTS && !"${name.removeSuffix("/")}/$it".isBelow(without) }.sorted()

    /** Every file below the folder [name]: its name there with the name in the checkout. */
    fun files(name: String): Map<String, String> = folders.getOrPut(name.removeSuffix("/")) {
        sortedMapOf<String, String>().also { found -> collect(name.removeSuffix("/"), "", found) }
    }

    private fun collect(folder: String, prefix: String, found: MutableMap<String, String>) {
        for (entry in entries(folder)) {
            val name = "$folder/$entry"
            if (isFile(name)) found["$prefix$entry"] = name
            else collect(name, "$prefix$entry/", found)
        }
    }

    private companion object { const val OUTPUTS = "build" }
}

/** One line of a file, and [at], its place for a message. */
internal class Line(val text: String, val at: String) {
    val words: List<String> get() = text.split(' ', '\t').filter { it.isNotEmpty() }
}

internal fun utf8(bytes: ByteArray): String =
    try { bytes.decodeToString(throwOnInvalidSequence = true) } catch (_: CharacterCodingException) { throw IllegalArgumentException("no UTF-8") }
