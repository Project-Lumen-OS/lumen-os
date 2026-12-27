// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

/** What is wrong in a table: the line to look at, and what belongs there. */
class TableRefused(at: String, what: String) : IllegalArgumentException("$at: $what")

/**
 * A table of the checkout (`*.tsv`), and the one reader of all of them: cells with a tab between them, `-` for an empty one. A line that begins with `#` is a note, the first other one has the names
 * of the [columns], and every one behind it has a cell for each of them. Whatever is wrong is said with the file, the line and what was wanted there.
 */
class Table private constructor(val name: String, val columns: List<String>, val rows: List<Row>) {
    /** One line. [at] is its place, the way a message begins. */
    class Row internal constructor(val at: String, private val cells: Map<String, String>) {
        operator fun get(column: String): String = cells[column] ?: throw TableRefused(at, "the table has no column $column")
        /** The same, null for an empty cell. */
        fun said(column: String): String? = get(column).takeIf { it != EMPTY }
        /** The words of a cell with several of them, none for an empty one. */
        fun list(column: String): List<String> = said(column)?.let(::words).orEmpty()
        fun number(column: String): Int = get(column).let { it.toIntOrNull() ?: refuse("$it in the column $column is no number") }
        fun refuse(what: String): Nothing = throw TableRefused(at, what)
    }

    /** The lines by their word in [column], which stands there once in the whole table. */
    fun by(column: String): Map<String, Row> {
        val found = LinkedHashMap<String, Row>()
        for (row in rows) found.put(row[column], row)?.let { row.refuse("$column ${row[column]} is there already, see ${it.at}") }
        return found
    }

    companion object {
        /** An empty cell. */
        const val EMPTY = "-"

        /** [name] is the one of the file in the checkout. With [columns] the table has to have exactly these. */
        fun read(name: String, text: String, vararg columns: String): Table {
            val lines = text.lines().withIndex().filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") }
            fun at(index: Int) = "$name:${index + 1}"
            val wanted = "the names of the columns" + if (columns.isEmpty()) "" else ": ${columns.joinToString(" ")}"
            val head = lines.firstOrNull() ?: throw TableRefused(name, "nothing is in it. Its first line has $wanted")
            val names = head.value.split('\t')
            if (if (columns.isEmpty()) names.any(String::isBlank) || names.toSet().size != names.size else names != columns.toList()) throw TableRefused(at(head.index), "the first line has $wanted, with a tab between them")
            return Table(name, names, lines.drop(1).map { (index, line) ->
                val cells = line.split('\t')
                if (cells.size != names.size) throw TableRefused(at(index), "${cells.size} cells, and the table has ${names.size} columns: ${names.joinToString(" ")}. An empty cell is $EMPTY")
                cells.indices.firstOrNull { cells[it].isBlank() }?.let { throw TableRefused(at(index), "nothing is in the column ${names[it]}. An empty cell is $EMPTY") }
                Row(at(index), names.zip(cells).toMap())
            })
        }
    }
}
