// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate

import java.io.File

/** The first line of a source of our own. */
const val LICENCE = "SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0"

/** The files of a checkout by their names there. */
class Tree(private val root: File) {
    fun find(name: String): String? = File(root, name).takeIf { it.isFile }?.readText()
    fun text(name: String): String = find(name) ?: throw Refused("there is no $name")

    /** What lies in the folder [name], sorted. */
    fun names(name: String): List<String> = File(root, name).list().orEmpty().sorted()

    /** Every file below the folders [tops], sorted, without what a build or a test leaves there. */
    fun below(vararg tops: String): List<String> = tops.flatMap { top -> File(root, top).walkTopDown().onEnter { it.name !in outside }.filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath } }.sorted()

    fun put(name: String, text: String?) = File(root, name).let { file ->
        if (text == null) file.delete() else { file.parentFile.mkdirs(); file.writeText(text) }
    }

    /** The rows of the table [name], whose first line without # has the names of the [columns]. */
    fun table(name: String, vararg columns: String): List<Row> {
        val lines = text(name).lines().withIndex().filter { (_, line) -> line.isNotEmpty() && !line.startsWith("#") }
        if (lines.firstOrNull()?.value?.split('\t') != columns.toList()) throw Refused("$name: the columns are ${columns.joinToString(" ")}")
        return lines.drop(1).map { (index, line) ->
            val cells = line.split('\t')
            if (cells.size != columns.size) throw Refused("$name:${index + 1}: ${cells.size} cells in place of ${columns.size}")
            Row("$name:${index + 1}", columns.zip(cells).toMap())
        }
    }

    private companion object { val outside = setOf("build", "test", ".git") }
}

/** One row of a table, [at] its place. */
class Row(val at: String, private val cells: Map<String, String>) {
    operator fun get(column: String): String = cells.getValue(column)
    /** The same, null for the `-` of an empty cell. */
    fun said(column: String): String? = this[column].takeIf { it != "-" }
    fun refuse(why: String): Nothing = throw Refused("$at: $why")
}

/** A text of Java, with its quotes. */
fun java(text: String): String = text.map { if (it == '"' || it == '\\') "\\$it" else if (it in ' '..'~') "$it" else "\\u%04x".format(it.code) }.joinToString("", "\"", "\"")
