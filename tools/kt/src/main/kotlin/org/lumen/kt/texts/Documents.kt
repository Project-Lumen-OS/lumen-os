// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.texts

import java.io.File
import org.lumen.kt.Tree

/**
 * What a document names is there: a file or a folder of the tree, and a task behind `./gradlew`. A document is every .md file and every comment line of a source, a script or a table.
 * So is the file that a line of a program names, or the head of one in Python: whoever moves a file moves its callers with it.
 *
 * A path begins with a folder of the root and is looked for from there and from each folder above the document. `<code>`, `{device}`, `*` and a word in capitals stand for any name, `...` for any
 * folders, `{a,b}` for both, and `0002` for the patch that begins so. A link of a .md file goes from its own folder. What a build or a person makes later is ignored by Git and may be named. A path that a document invents has a row `example` in
 * tools/i18n/rules.tsv.
 *
 * Nobody is asked about history and evidence: the changelogs, the folders `research`, and a document whose head says "A record of". Tests have trees of their own, and the parts in docs/repo/licences
 * are read in other places.
 */
class Documents(private val files: Set<String>, private val rules: TextRules, private val read: (String) -> String, private val ignored: (List<String>) -> Set<String>) {
    private val folders = files.flatMap { file -> file.indices.filter { file[it] == '/' }.map { file.take(it) } }.toSet()
    private val known = files + folders
    private val tops = folders.filter { '/' !in it }
    private val path = Regex("(?<![\\w./<>{}$*@+:=~-])(?:${tops.joinToString("|") { Regex.escape(it) }})/(?:\\{[\\w./<>*,-]+\\}|[\\w./<>*$@+=-])+")
    /** A file as a program names it: with its ending, whole, and maybe behind the variable that holds the checkout. */
    private val called = Regex("(?<![\\w./<>{}$*@+:=~%-])(?:\\$\\{?(?:G|GSI|REPO|ROOT|TREE)\\}?/|\\./)?((?:${tops.joinToString("|") { Regex.escape(it) }})/[\\w./+-]+\\.(?:conf|jar|java|json|kt|kts|md|ps1|py|rc|sh|toml|tsv|txt|xml))(?![\\w/<>{}$*%+-])")
    private val tasks: Set<String> by lazy {
        files.filter { builds.matches(it) }.flatMap { file -> quoted.findAll(read(file)).map { it.groupValues[1] } }.toSet() + OWN +
            (if (SUITES in files) read(SUITES).lines().filter { it.isNotEmpty() && it[0] != '#' }.map { "suite-" + it.substringBefore('\t') } else emptyList())
    }

    fun faults(): List<String> {
        val examples = HashSet<String>()
        val missing = ArrayList<Triple<String, String, List<String>>>()
        val found = ArrayList<String>()
        for (file in files.filter { !apart.containsMatchIn(it) && it.substringAfterLast('.') in marks }.sorted()) {
            val text = read(file)
            if (file.endsWith(".md") && RECORD in text.lineSequence().take(8).joinToString("\n")) continue
            text.lineSequence().forEachIndexed { at, line ->
                fun wanted(word: String) {
                    val example = rules.examples.firstOrNull { word == it || word.startsWith("$it/") }
                    if (example != null) examples += example
                    val places = above(file).map { Tree.normpath(Tree.join(it, word)) }
                    if (example == null && places.none(::isThere)) missing += Triple("$file:${at + 1}", word, places)
                }
                val ending = file.substringAfterLast('.')
                val said = if (ending == "md") line else line.trim().takeIf { own -> marks.getValue(ending).any(own::startsWith) }
                if (said == null) {
                    if (ending in programs) called.findAll(if (marks.getValue(ending) == hash) line.substringBefore(" #") else line).forEach { wanted(it.groupValues[1]) }
                    return@forEachIndexed
                }
                path.findAll(said).flatMap { both(it.value) }.map { it.trimEnd('.', '/', '-', '=') }.forEach(::wanted)
                if (file.endsWith(".md")) for (to in link.findAll(line).map { it.groupValues[1] }) {
                    val place = Tree.normpath(Tree.join(file.substringBeforeLast('/', ""), to))
                    if (place != "." && !isThere(place)) missing += Triple("$file:${at + 1}", to, listOf(place))
                }
                for (task in named(said)) if (!isTask(task)) found += "$file:${at + 1}: there is no task $task"
            }
        }
        val later = ignored(missing.flatMap { it.third }.distinct())
        return missing.filter { (_, _, places) -> places.none { it in later } }.map { (at, word, _) -> "$at: there is no $word" } + found +
            (rules.examples - examples).map { "${TextRules.RULES}: no document invents $it any more" } + rules.examples.filter { it in known }.map { "${TextRules.RULES}: $it is there, so it is no example" }
    }

    /** The root, then every folder that the document is in. */
    private fun above(file: String) = listOf("") + file.indices.filter { file[it] == '/' }.map { file.take(it) }

    private fun both(word: String): List<String> = choice.find(word)?.let { found -> found.groupValues[1].split(',').flatMap { both(word.replaceRange(found.range, it)) } } ?: listOf(word)

    private fun isThere(place: String): Boolean {
        if (place in known) return true
        if (patch.containsMatchIn(place)) return files.any { it.startsWith("$place-") }
        if (!open.containsMatchIn(place)) return false
        val any = Regex(place.split('/').joinToString("/") { part -> if (part == "...") ".+" else open.split(part).joinToString("[^/]*") { Regex.escape(it) } })
        return known.any(any::matches)
    }

    /** The tasks of a command. One that is not set apart from its sentence, with a ` or by a line of its own, is the first word alone. */
    private fun named(line: String): List<String> = command.findAll(line.trimStart()).flatMap { found ->
        val apart = found.range.first == 0 || line.trimStart()[found.range.first - 1] == '`'
        found.groupValues[1].replace(value) { it.value.replace(' ', '_') }.split(' ').filter { it.isNotEmpty() && it[0] != '-' }.takeWhile(task::matches).let { if (apart) it else it.take(1) }
    }.toList()

    /** A project is named after its folder, or settings.gradle.kts gives it a name of its own. */
    private fun isTask(name: String): Boolean {
        if (name.split('-', ':').any { it.length > 1 && it.all(Char::isUpperCase) }) return true
        val parts = name.trim(':').split(':')
        return parts.last() in tasks && parts.dropLast(1).all { project -> project in tasks || folders.any { it.substringAfterLast('/') == project || it.split('/').takeLast(2).joinToString("-") == project } }
    }

    companion object {
        private const val RECORD = "A record of "
        private const val SUITES = "tools/suites.tsv"
        /** Tasks that Gradle and its plugins bring along. */
        private val OWN = setOf("assemble", "build", "check", "clean", "dependencies", "help", "installDist", "jar", "projects", "tasks", "test")
        private val apart = Regex("(^|/)(CHANGELOG[^/]*$|changes/|docs/repo/licences/|research/|LICENSES/|tests?/|fixtures/|\\w*Tests?/|contracts/)")
        private val builds = Regex("(.*/)?[^/]*\\.gradle\\.kts|(build-logic|image-plan)/(?!.*[tT]est/).*\\.kts?")
        private val quoted = Regex("\"([A-Za-z][\\w-]*)\"")
        private val choice = Regex("\\{([^{}]*,[^{}]*)\\}")
        /** What stands for any name: <code>, {device}, *, $x, and NAME as a whole part of the path. */
        private val open = Regex("<[^<>/]*>|\\{[^{}/]*\\}|\\*+|\\$\\w+|\\.\\.\\.|(?<![^/])[A-Z][A-Z0-9_]*(?![^/])")
        private val link = Regex("\\]\\(([^)#:\\s]+)(?:#[^)]*)?\\)")
        private val patch = Regex("/\\d{4}$")
        private val command = Regex("\\./gradlew ([^`),;|&\"'#]*)")
        private val value = Regex("<[^<>]*>")
        private val task = Regex(":?[A-Za-z][\\w-]*(:[A-Za-z][\\w-]*)*")
        private val hash = listOf("#")
        private val slashes = listOf("//", "*", "/*")
        private val programs = setOf("java", "kt", "kts", "py", "sh", "yml")
        /** How a comment line begins, by the end of the name of the file. */
        private val marks: Map<String, List<String>> = listOf("conf", "features", "layers", "modules", "prop", "py", "rc", "sh", "toml", "tsv", "txt", "yml").associateWith { hash } +
            listOf("c", "cpp", "h", "java", "js", "kt", "kts").associateWith { slashes } + mapOf("xml" to listOf("<!--"), "md" to emptyList())

        fun of(root: File, rules: TextRules): Documents {
            // Git gives the sources of others as a name without files, and a rule for a folder only for a name that ends like one.
            val files = Tree.tracked(root).filter { it.isNotEmpty() }.toSet()
            return Documents(files, rules, { File(root, it).takeIf(File::isFile)?.readText().orEmpty() }) { places ->
                places.flatMap { listOf(it, "$it/") }.chunked(500).flatMap { Tree.gitLoose(root, "check-ignore", "--no-index", "--", *it.toTypedArray()).lines() }.map { it.removeSuffix("/") }.toSet()
            }
        }
    }
}
