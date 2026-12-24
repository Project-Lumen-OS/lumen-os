// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.systemlayer.LayerRefused

/**
 * A copy of layer/ from which a refused line can be taken out. The loader stops at the first thing that is wrong, as a build has
 * to. Here it goes on without that line and names the next one, so nobody else has to know what a right table is.
 * A line keeps the number that it has in the module.
 */
internal class MatrixCopy private constructor(val directory: Path, private val tables: MutableMap<String, List<Line>>) {
    class Line(val number: Int, val text: String) { val cells get() = text.split('\t') }

    /** Paths below layer/. */
    val names get() = tables.keys.toList()
    fun lines(table: String): List<Line> = tables[table].orEmpty()
    fun line(table: String, now: Int): Line? = lines(table).getOrNull(now - 1)

    fun fork(to: Path) = MatrixCopy(Files.createDirectory(to), mutableMapOf()).also { other -> for ((name, lines) in tables) other.write(name, lines) }

    /** Takes lines away and says how many there were. */
    fun drop(table: String, which: (Line) -> Boolean): Int = lines(table).partition(which).let { (gone, left) -> if (gone.isNotEmpty()) write(table, left); gone.size }

    fun delete(table: String) { tables -= table; Files.delete(directory.resolve(table)) }

    private fun write(table: String, lines: List<Line>) {
        tables[table] = lines
        val file = directory.resolve(table)
        Files.createDirectories(file.parent)
        Files.writeString(file, lines.joinToString("") { "${it.text}\n" })
    }

    companion object {
        fun of(layer: Path, to: Path) = MatrixCopy(Files.createDirectory(to), mutableMapOf()).also { copy ->
            for (file in Files.walk(layer).use { all -> all.filter { Files.isRegularFile(it) }.sorted().toList() })
                copy.write(layer.relativize(file).toString(), Files.readAllLines(file).mapIndexed { index, text -> Line(index + 1, text) })
        }

        /** Asks until nothing is refused any more. [heal] takes the refused part away, or says that nobody can go on without it. Then there is no answer. */
        fun <T : Any> asked(heal: (LayerRefused) -> Boolean, ask: () -> T): T? {
            while (true) try { return ask() } catch (refused: LayerRefused) { if (!heal(refused)) return null }
        }
    }
}
