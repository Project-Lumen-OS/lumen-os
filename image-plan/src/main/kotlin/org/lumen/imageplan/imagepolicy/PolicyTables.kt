// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.imagepolicy

import java.util.regex.PatternSyntaxException
import org.lumen.imageplan.SHA256
import org.lumen.imageplan.digest
import org.lumen.imageplan.imagepolicy.ImagePolicy.Companion.DIRECTORY
import org.lumen.imageplan.imagepolicy.ImagePolicy.Companion.EXCEPTIONS
import org.lumen.imageplan.imagepolicy.ImagePolicy.Companion.RULES

/** Reads the tables of the policy. [read] gives a file by its place in the checkout. */
internal class PolicyTables(private val read: (String) -> ByteArray) {
    private val sources = sortedMapOf<String, String>()
    private val owners = PolicyCache<String>()

    fun policy(): ImagePolicy {
        val rows = table("$DIRECTORY/$RULES", "image-policy", "rule", "kind", "subject", "want", "write", "why").map(::rule)
        requireOnce(RULES, rows.map { it.line to it.name }) { "$it is" }
        val rules = rows.map { rule(it, rows) }
        val excuses = table("$DIRECTORY/$EXCEPTIONS", "image-policy-exceptions", "rule", "scope", "path", "match", "want", "reason").map { excuse(it, rules) }
        requireOnce(EXCEPTIONS, excuses.map { it.line to listOf(it.rule, it.scope, it.path, it.match, it.want) }) { "is" }
        return ImagePolicy(rules, excuses, sources)
    }

    /** One line of a table. [at] names it in a refusal. */
    private class Line(val number: Int, private val table: String, val cells: List<String>) {
        fun refuse(what: String): Nothing = throw PolicyRefused("$table line $number: $what")
    }

    private fun file(path: String): String = read(path).also { sources[path] = digest(it) }.decodeToString()

    private fun table(path: String, kind: String, vararg header: String): List<Line> {
        val at = path.substringAfterLast('/')
        val text = file(path)
        if (!text.endsWith("\n")) throw PolicyRefused("$at has no last line end")
        val lines = text.dropLast(1).split('\n').mapIndexed { index, line -> Line(index + 1, at, line.split('\t')) }
        if (lines[0].cells != listOf(kind, FORMAT)) lines[0].refuse("not $kind $FORMAT")
        if (lines.getOrNull(1)?.cells != header.toList()) throw PolicyRefused("$at line 2: not ${header.joinToString(" ")}")
        return lines.drop(2).onEach { if (it.cells.size != header.size || it.cells.any { cell -> cell.isBlank() || cell.trim() != cell }) it.refuse("not ${header.size} cells") }
    }

    private fun <T> requireOnce(table: String, rows: List<Pair<Int, T>>, what: (T) -> String) {
        rows.groupBy { it.second }.values.firstOrNull { it.size > 1 }?.let { (_, again) -> throw PolicyRefused("$table line ${again.first}: ${what(again.second)} there twice") }
    }

    private fun rule(line: Line): PolicyRule.Row {
        val (name, kind, subject, want, write) = line.cells
        if (kind !in kinds) line.refuse("no kind $kind")
        if ((want != EMPTY) != (kind in wanting)) line.refuse(if (kind in wanting) "says not what it wants" else "a rule of the kind $kind wants nothing")
        if (write != EMPTY && (write != "yes" || kind != STATE)) line.refuse("write is $write")
        if ((subject == EMPTY) != (kind == NO_IMPORT)) line.refuse("the subject is $subject")
        if (line.cells[5] == EMPTY) line.refuse("no reason")
        if (kind == VERSION && !VersionRule.isForm(want)) line.refuse("no such value $want")
        return PolicyRule.Row(line.number, name, kind, subject, want, write == "yes", line.cells[5])
    }

    private fun rule(row: PolicyRule.Row, all: List<PolicyRule.Row>): PolicyRule {
        fun refuse(what: String): Nothing = throw PolicyRefused("$RULES line ${row.line}: $what")
        fun pattern() = try { Regex(row.subject) } catch (_: PatternSyntaxException) { refuse("no pattern ${row.subject}") }
        /** What another rule says about a property, as a pattern. */
        fun key(name: String) = all.singleOrNull { it.name == name }?.let { if (it.kind == NO_KEY) it.subject else Regex.escape(it.subject).takeIf { _ -> it.kind == STATE } } ?: refuse("$name is no rule about a property")
        return when (row.kind) {
            STATE -> ValueRule(row, needed = true)
            VALUE -> ValueRule(row, needed = false)
            VERSION -> VersionRule(row)
            NO_KEY -> pattern().let { shape -> LineRule(row) { shape.matches(it.key) } }
            // As init takes it, without the blanks around the key and the value.
            NO_LINE -> pattern().let { shape -> LineRule(row) { it.value != null && shape.matches("${it.key}=${it.value}") } }
            NO_IMPORT -> LineRule(row) { it.import != null }
            NO_SET -> SetRule(row, row.subject.split(' ').map(::key))
            NO_NAME -> NameRule(row)
            NO_TEXT -> TextRule(row, pattern())
            NO_PACKAGE -> PackageRule(row, packages(row.subject), owners)
            else -> FileRule(row, deviceFiles(row.subject))
        }
    }

    /** A command is named by its file, by what it stands under and by what it sets. Any other rule wants something else, for a whole image. */
    private fun excuse(line: Line, rules: List<PolicyRule>): PolicyExcuse {
        val (name, scope, path, match, want) = line.cells
        val rule = rules.singleOrNull { it.name == name } ?: line.refuse("no rule $name")
        if (rule !is WantingRule && rule !is SetRule) line.refuse("$name has no exceptions")
        if (!PolicyExcuse.shape.matches(scope)) line.refuse("no scope $scope")
        if (listOf(path, match).any { (it == EMPTY) == (rule is SetRule) } || want == EMPTY) line.refuse("not the cells of a rule of the kind ${rule.kind}")
        if (rule is WantingRule && want == rule.want) line.refuse("wants the same as the rule")
        if (line.cells[5] == EMPTY) line.refuse("no reason")
        return PolicyExcuse(line.number, name, scope, path, match, want)
    }

    /** The names in a table of packages. That of the Store has a head of its own and comments. In both the second cell is the package. */
    private fun packages(path: String): List<Regex> {
        val rows = if (path.startsWith("$DIRECTORY/")) table(path, "image-policy-packages", "kind", "package", "why").map { it.cells } else file(path).lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        return rows.map { glob(it.getOrNull(1) ?: throw PolicyRefused("$path: a row without a package")) }.ifEmpty { throw PolicyRefused("$path names no package") }
    }

    private fun deviceFiles(path: String): FileRule.DeviceFiles {
        val (digests, places) = linkedMapOf<String, String>() to linkedMapOf<String, String>()
        val empty = mutableSetOf<String>()
        for (line in table(path, "image-policy-device-files", "kind", "what", "why")) {
            val (kind, what, why) = line.cells
            when (kind) {
                // Each digest in a row of a list, that of the file and those that it is made of.
                "list" -> file(what).lines().filter { !it.startsWith("#") }.flatMap { SHA256.findAll(it).map { hit -> hit.value } }.ifEmpty { line.refuse("$what has no digest") }.forEach { digests.putIfAbsent(it, "a file of $what") }
                "sha256" -> if (SHA256.matches(what)) digests.putIfAbsent(what, why) else line.refuse("no digest $what")
                "path" -> places[what] = why
                "empty" -> empty += what
                else -> line.refuse("no kind $kind")
            }
        }
        return FileRule.DeviceFiles(digests, places, empty)
    }

    private companion object {
        const val FORMAT = "1"
        const val EMPTY = "-"
        const val STATE = "state"
        const val VALUE = "value"
        const val VERSION = "version"
        const val NO_KEY = "no-key"
        const val NO_LINE = "no-line"
        const val NO_IMPORT = "no-import"
        const val NO_SET = "no-set"
        const val NO_NAME = "no-name"
        const val NO_TEXT = "no-text"
        const val NO_PACKAGE = "no-package"
        const val NO_FILE = "no-file"
        val wanting = setOf(STATE, VALUE, VERSION)
        val kinds = wanting + setOf(NO_KEY, NO_LINE, NO_IMPORT, NO_SET, NO_NAME, NO_TEXT, NO_PACKAGE, NO_FILE)
    }
}
