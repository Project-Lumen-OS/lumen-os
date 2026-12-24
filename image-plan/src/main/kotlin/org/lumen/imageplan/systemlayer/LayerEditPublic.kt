// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.util.regex.PatternSyntaxException

/** What a question sees at one path. */
internal enum class LayerSight { FILE, LINK, DIRECTORY }

/** The finished tree below the system directory, with the packages and the directories above them. */
internal class LayerFinished(val paths: Map<String, LayerSight>, /** The content of a file. */ val bytes: (String) -> ByteArray)

/**
 * What a public image may not have in it, asked as a table of the recipe says it: no key, no app of another image, the name of this
 * model only, no open door for the network. The table stays data, one question in a row with its condition, operation and arguments.
 * An operation, a word or a flag that nothing here knows is refused.
 */
internal object LayerEditPublic {
    private const val NAME = "public rows"

    /** The name of every question of [table] that the [tree] fails. [given] are the words of the row that starts it, [lists] the files that the table names. */
    fun problems(table: ByteArray, lists: Map<String, ByteArray>, given: Map<String, String>, tree: LayerFinished): List<String> {
        val flags = mutableMapOf<String, Boolean>()
        val problems = mutableListOf<String>()
        var asked = 0
        for ((number, line) in layerRows(NAME, table)) {
            fun refuse(what: String): Nothing = layerRefuse("$NAME line $number: $what")
            val cells = line.split('\t')
            val operation = cells.getOrNull(1) ?: refuse("no operation")
            val question = LayerPublicQuestion.of(operation) ?: refuse("unknown operation $operation")
            layerDemand(cells.size - 2 in question.arguments) { "$NAME line $number: another number of arguments" }
            val holds = cells[0] == "*" || cells[0].split(',').map { term -> (flags[term.removePrefix("!")] ?: refuse("no flag $term")) != term.startsWith("!") }.all { it }
            if (!holds) continue
            val a = cells.drop(2).map { cell -> layerPut(cell) { given[it] ?: refuse("no word {$it}") } }
            fun shape(text: String, vararg options: RegexOption) = try { Regex(text, options.toSet() + RegexOption.UNIX_LINES) } catch (_: PatternSyntaxException) { refuse("no pattern $text") }
            fun ask(ok: Boolean, what: String = a[0]) { asked++; if (!ok) problems += what }
            /** No directory of this name down to a depth. A link counts too, because it can lead to one. */
            fun noDirectory(name: String, depth: String) = (depth.toIntOrNull() ?: refuse("no depth $depth")).let { deep ->
                ask(tree.paths.none { (path, sight) -> sight != LayerSight.FILE && name(path) == name && path.count { it == '/' } < deep }, a[0].replace("@0@", name))
            }
            when (question) {
                LayerPublicQuestion.NEED -> (a - given.keys).firstOrNull()?.let { refuse("no word $it") }
                LayerPublicQuestion.FLAG -> flags[a[0]] = flags[a[0]] == true || shape(a[2]).matches(given[a[1]] ?: refuse("no word ${a[1]}"))
                LayerPublicQuestion.GREP_NONE -> shape(a[1]).let { found -> ask(files(tree) { path -> a.drop(2).any { path.startsWith("$it/") } }.none { found.containsMatchIn(String(tree.bytes(it), Charsets.ISO_8859_1)) }) }
                LayerPublicQuestion.NONE_NAMED -> a.drop(2).map { shape(it) }.let { shapes -> ask(tree.paths.keys.none { path -> (a[1] == "." || path.startsWith("${a[1]}/")) && shapes.any { it.matches(name(path)) } }) }
                LayerPublicQuestion.NO_DIR -> for (name in a.drop(2)) noDirectory(name, a[1])
                LayerPublicQuestion.NO_APP_DIR -> {
                    val rows = layerRows(a[2], lists[a[2]] ?: refuse("no list ${a[2]}")).map { it.second.split('\t') }
                    val names = rows.filter { it.size >= 2 && it[1] in a.drop(4) && it[0] != a[3] }.map { it[0] }.toSortedSet()
                    layerDemand(names.isNotEmpty()) { "$NAME line $number: ${a[2]} names no app of ${a.drop(4)}" }
                    for (name in names) noDirectory(name, a[1])
                }
                LayerPublicQuestion.NONEMPTY -> for (path in a.drop(1)) ask(tree.paths[path] == LayerSight.FILE && tree.bytes(path).isNotEmpty(), a[0].replace("@0@", path))
                LayerPublicQuestion.IDENTITY -> ask(tree.paths.none { (path, sight) -> sight == LayerSight.LINK && name(path) == "build.prop" } && files(tree) { name(it) == "build.prop" }.flatMap { path -> lines(tree, path).filter { it.startsWith("${a[1]}=") } }.toSet() == setOf("${a[1]}=${a[2]}"))
                LayerPublicQuestion.ZIP_WORD_NONE -> ask(a[1] !in tree.paths || layerZip(a[1], tree.bytes(a[1])).none { a[2] in it.name })
                LayerPublicQuestion.LAST_PROP -> lines(tree, a[1]).let { lines ->
                    ask(a.drop(2).all { text ->
                        if (text.startsWith("+")) lines.any { it.startsWith("${text.drop(1)}=") }
                        else lines.lastOrNull { it.startsWith("${text.substringBefore(':')}=") }?.substringAfter('=').orEmpty() == text.substringAfter(':', "")
                    })
                }
                LayerPublicQuestion.NO_LINE_RE -> shape(a[1], RegexOption.MULTILINE).let { found -> ask(a.drop(2).none { it in tree.paths && found.containsMatchIn(lines(tree, it).joinToString("\n")) }) }
                LayerPublicQuestion.PROP_FILES_NONE -> {
                    val (file, key) = a.drop(1).map { shape(it) }
                    ask(files(tree) { file.matches(name(it)) }.none { path -> lines(tree, path).map { it.trim() }.any { '=' in it && !it.startsWith("#") && key.matches(it.substringBefore('=').trim()) } })
                }
            }
        }
        layerDemand(asked > 0) { "$NAME: nothing is asked" }
        return problems
    }

    private fun name(path: String) = path.substringAfterLast('/')
    private fun files(tree: LayerFinished, wanted: (String) -> Boolean) = tree.paths.filter { (path, sight) -> sight == LayerSight.FILE && wanted(path) }.keys
    /** A carriage return ends a line too. */
    private fun lines(tree: LayerFinished, path: String): List<String> = tree.bytes(path).decodeToString().replace("\r\n", "\n").replace('\r', '\n').split('\n')
}
