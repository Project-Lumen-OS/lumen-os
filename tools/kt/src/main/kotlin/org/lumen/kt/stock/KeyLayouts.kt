// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.stock

import java.io.File
import org.lumen.kt.Io
import org.lumen.kt.ToolError
import org.lumen.kt.UsageError

/**
 * kt key-layouts VENDOR LABELS OUT [MAP]: the key layouts of the remotes of a stock vendor for our image, whose Android does not know the labels of the vendor and refuses a whole file for one of them.
 * [VENDOR] is its unpacked vendor partition, LABELS a file with every label that the base knows, one in a line. MAP has rows of a label of the vendor, a tab and the label with the same action
 * (vendors/jmgo/keylayout_map.tsv, the flag WAKE may follow it). A line with any other label of the vendor is dropped, and the head of the file in OUT names it.
 */
object KeyLayouts {
    private const val USAGE = "usage: kt key-layouts VENDOR LABELS OUT [MAP]"

    fun main(args: List<String>, io: Io): Int {
        if (args.size !in 3..4) throw UsageError(USAGE, "a vendor, the labels and a folder are needed")
        val known = File(args[1]).readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val map = args.getOrNull(3)?.let { map(it, File(it).readLines(), known) }.orEmpty()
        val layouts = File(args[0], "usr/keylayout").listFiles { file -> file.name.endsWith(".kl") }.orEmpty().sorted()
        if (layouts.isEmpty()) throw ToolError("${args[0]} has no usr/keylayout/*.kl")
        for (file in layouts) File(args[2]).also { it.mkdirs() }.resolve("jmgo_${file.name}").writeText(ours(file.name, file.readLines(), known, map))
        io.out.println("${layouts.size} key layouts")
        return 0
    }

    private fun map(name: String, lines: List<String>, known: Set<String>): Map<String, String> {
        val rows = lines.withIndex().filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") }.map { (index, line) ->
            val cells = line.split('\t').map { it.trim() }
            if (cells.size < 2 || cells[1].removeSuffix(" WAKE") !in known) throw ToolError("$name:${index + 1}: a row is a label of the vendor and one that the base knows")
            cells[0] to cells[1]
        }
        rows.groupBy { it.first }.values.firstOrNull { it.size > 1 }?.let { throw ToolError("$name: ${it[0].first} is there twice") }
        return rows.toMap()
    }

    /** The layout [name] with the [lines] of the stock. */
    fun ours(name: String, lines: List<String>, known: Set<String>, map: Map<String, String>): String {
        val (dropped, mapped) = sortedSetOf<String>() to sortedSetOf<String>()
        val kept = lines.mapNotNull { line ->
            val words = line.trim().split(Regex("\\s+"))
            val label = words.getOrNull(if (words.size > 3 && words[1] == "usage") 3 else 2).orEmpty()
            when {
                words[0] != "key" || label in known -> line
                label in map -> line.replaceFirst(Regex("(?<=\\s)${Regex.escape(label)}(?=\\s|$)"), map.getValue(label)).also { mapped += "$label=${map.getValue(label)}" }
                else -> null.also { dropped += label }
            }
        }
        return (listOf("# $name of the stock JMGO vendor (kt key-layouts): the lines whose key label the Lumen", "# system knows; dropped: ${dropped.joinToString(" ").ifEmpty { "none" }}") +
            (if (mapped.isEmpty()) emptyList() else listOf("# JMGO keys under the Lumen label of their stock action (vendors/jmgo/keylayout_map.tsv): ${mapped.joinToString(" ")}")) + kept).joinToString("") { "$it\n" }
    }
}
