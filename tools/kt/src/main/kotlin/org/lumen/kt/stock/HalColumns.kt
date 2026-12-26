// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.stock

import org.lumen.kt.ToolError
import org.lumen.models.HalTable
import org.lumen.models.Table

/** The tables of a vendor service, codes.tsv and firmwares.tsv of [HalTable], and how a firmware comes into them. */
internal class HalColumns(private val codes: String, private val firmwares: String) {
    /** [what] are the cells that say which call it is: the service, its name, its arguments. */
    class Call(val what: List<String>, val number: Int)

    /** Both tables with the new firmware, and what somebody should look at. */
    class Answer(val codes: String, val firmwares: String, val said: List<String>)

    private val known = Table.read(HalTable.FIRMWARES, firmwares)
    private val table = Table.read(HalTable.CODES, codes)
    private val interfaces = known.rows.map { it["interface"] }.distinct()
    private val described = table.columns - interfaces.toSet()
    /** The numbers of an interface by the calls. */
    private val numbers = interfaces.associateWith { name -> table.rows.filter { it.said(name) != null }.associate { row -> described.map(row::get) to row[name] } }

    /** A firmware whose interface is there already gets a line, and any other one a column too. */
    fun with(name: String, read: String, answer: String, calls: List<Call>): Answer {
        if (known.rows.any { it["firmware"] == name } || name in table.columns) throw ToolError("$name is there already")
        if (!firmware.matches(name)) throw ToolError("$name is no line and version, as rs20-v1.6.60")
        if (read.isBlank() || '\t' in read) throw ToolError("say in one line where the files of $name are from")
        val now = calls.associate { it.what to "${it.number}" }
        fun line(of: String) = firmwares.trimEnd('\n') + "\n$name\t$of\t$answer\t$read\n"
        numbers.entries.firstOrNull { it.value == now }?.let { return Answer(codes, line(it.key), listOf("$name has the interface ${it.key}")) }
        val old = numbers.values.flatMapTo(HashSet()) { it.keys }
        val rows = table.rows.map { row -> described.map(row::get) to interfaces.map(row::get) } + (now.keys - old).map { it to interfaces.map { Table.EMPTY } }
        val text = codes.lines().takeWhile { it.startsWith("#") } + (described + interfaces + name).joinToString("\t") +
            rows.sortedWith { (one, _), (two, _) -> one.zip(two).firstNotNullOfOrNull { (a, b) -> a.compareTo(b).takeIf { it != 0 } } ?: 0 }.map { (what, own) -> (what + own + (now[what] ?: Table.EMPTY)).joinToString("\t") }
        return Answer(text.joinToString("") { "$it\n" }, line(name), said(name, now))
    }

    /** What is different from the interface that is nearest to it. */
    private fun said(name: String, now: Map<List<String>, String>): List<String> {
        val (nearest, then) = numbers.maxBy { (_, own) -> own.count { now[it.key] == it.value } }
        fun Collection<List<String>>.names() = map { "${it[0]}.${it[1]}" }.toSortedSet()
        val (more, less) = (now.keys - then.keys).names() to (then.keys - now.keys).names()
        fun line(what: String, names: Collection<String>) = if (names.isEmpty()) emptyList() else listOf("$what: ${names.joinToString(", ")}")
        return listOf("$name has an interface of its own, next to $nearest: ${now.count { then[it.key] == it.value }} calls are the same") + line("with other arguments", more intersect less) + line("new", more - less) + line("gone", less - more) +
            line("with another number", now.filter { (what, number) -> what in then && then[what] != number }.keys.names())
    }

    private companion object { val firmware = Regex("[a-z0-9]+(-[a-z0-9]+)*-v\\d+(\\.\\d+)+") }
}
