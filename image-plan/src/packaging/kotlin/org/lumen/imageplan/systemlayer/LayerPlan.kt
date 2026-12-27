// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.systemlayer.LayerIssue.*

/**
 * What a row does. All of them speak about one path below the system directory, or about all of it.
 * From PRESENT on they change nothing. They only ask, and CHECK is a question that needs a function of its own.
 */
internal enum class LayerOperation(/** It gives a node its owner, mode and label. */ val placed: Boolean = false, /** It takes a file. */ val sourced: Boolean = false, /** It needs a value. */ val valued: Boolean = false) {
    DIRECTORY(placed = true), FILE(placed = true, sourced = true), EMPTY(placed = true), REMOVE, APPEND(sourced = true), EDIT,
    PRESENT, ABSENT, LINK(valued = true), LINE(valued = true), LINE_START(valued = true), NO_LINE(valued = true), NO_NAME(valued = true), CHECK;

    val word = name.lowercase().replace('_', '-')
    val changes get() = this < PRESENT
    /** A function of its own does the work, see [LayerEditors], and says what its row needs. */
    val edits get() = this == EDIT || this == CHECK
}

/** The tree that a condition speaks about: as the rows before it left it, the one of the base, or the finished one with the packages. */
internal enum class LayerMoment { NOW, BASE, FINAL; val word = if (ordinal == 0) "-" else name.lowercase() }

/** One file that a row takes from outside of the base. [file] is its path as [LayerFiles] knows it, [name] the one that a text knows it by. */
internal data class LayerInput(val file: String) { val name = file.substringAfterLast('/') }

/** [table] is the one in which it stands, as recipes/x50.tsv, and [line] its line there. [editor] is a word of [LayerEditors]. */
internal data class LayerRow(
    val table: String, val line: Int, val operation: LayerOperation, val editor: String?, val moment: LayerMoment, /** "." is the system directory. */ val path: String,
    val inputs: List<LayerInput>, val value: String?, /** A file that takes the place of one from an earlier row. */ val over: Boolean, /** The label is null where the table gives none and an existing node keeps its own. */ val attributes: ImageAttributes?,
) {
    val input get() = inputs.single()
    /** The inputs behind the first one, by the name that a text knows them by. */
    val further get() = inputs.drop(1).associateBy { it.name }
    val where get() = "${table.substringAfterLast('/')} line $line"
}

/** A question, which is the word of an editor that only asks, and how many rows of a [recipe] ask it. A row of layer/questions.tsv. Several rows about one question that hold for a model add up. */
internal class LayerDuty(val line: Int, val question: String, val recipe: String, val condition: String, val times: Int)

/** Why something is left. The answer about every image counts the facts of each kind. */
internal enum class LayerState {
    /** It needs the platform key, and nothing here has a key. */ KEY,
    /** It is about files of a device or of its stock firmware, and the build has none. */ STOCK_DATA,
    /** It needs a file that nobody recorded. */ INPUT_MISSING,
    /** A row of the recipe does the other part of it. */ IN_PART,
    /** Nobody does it yet. */ OPEN;

    val word = name.lowercase().replace('_', '-')
}

/** Something that an image of a [recipe] does not have or was not asked, in one sentence for the person who decides about a release. A row of layer/left.tsv. */
internal class LayerLeft(val line: Int, val recipe: String, val condition: String, val state: LayerState, val what: String)

/** The rows of one system layer for one model, in the order of the tables that they come from. See layer/FORMAT.md. The packages are not among them, they come from the application plan. */
internal class LayerPlan(val model: LayerModel, val types: Set<String>, /** The recipe and every part that it includes for the model, as recipes/x50.tsv. */ val tables: List<String>,
    val rows: List<LayerRow>, /** What the texts among the inputs say. */ private val readings: LayerReadings,
    /** The rows of questions.tsv that hold for the model. */ val duties: List<LayerDuty>, /** Those of left.tsv. */ val left: List<LayerLeft>) {
    val recipe get() = model.recipe
    val flags get() = model.flags

    /** The same plan with other [rows]. */
    fun with(rows: List<LayerRow>) = LayerPlan(model, types, tables, rows, readings, duties, left)

    /** What each text among the inputs takes from outside, by its file. */
    val uses get() = readings.uses
    /** Why nobody can read a text among them, by its file. */
    val unread get() = readings.wrong

    /** Every input by its name. */
    val inputs: Map<String, LayerInput> = rows.flatMap { it.inputs }.associateBy { it.name }

    /** Everything that was resolved, one fact or row in a line, as plans/<model>.tsv has it for the review. It names every input and says nothing about its content. */
    val text: String = lines(model.facts.map { listOf(it.first, it.second) } + types.sorted().map { listOf("type", it) } + listOf(header) + rows.map { row ->
        fun Any?.cell() = this?.toString() ?: "-"
        listOf(row.operation.word, row.editor ?: if (row.over) OVER else row.moment.word, row.path, row.inputs.joinToString(",") { it.file }.ifEmpty { "-" }, row.value?.let(::quoted).cell()) +
            row.attributes.let { listOf(it?.mode.cell(), it?.uid.cell(), it?.gid.cell(), it?.label.cell()) }
    })

    companion object {
        const val OVER = "over"
        /** The columns of a row in [text]: those of the tables without the condition, which holds. */
        private val header = "operation by path source value mode uid gid label".split(' ')
        private fun lines(rows: List<List<String>>) = rows.joinToString("") { it.joinToString("\t", postfix = "\n") }
        /** As a table has it: a text that somebody could misread stands between two quotation marks. */
        private fun quoted(value: String) = if (value != value.trim() || value.isEmpty() || value.startsWith('"')) "\"$value\"" else value
        val name = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
        val path = Regex("[!-~&&[^#\\\\/,{}]]+(/[!-~&&[^#\\\\/,{}]]+)*")
        val sha = Regex("[0-9a-f]{64}")
        val label = Regex("u:object_r:[a-z0-9_]+:s0")
        fun direct(path: String) = LayerPlan.path.matches(path) && path.split('/').none { it == "." || it == ".." }

        /** The plan of one model as the review in plans/ has it. */
        fun load(directory: Path, model: String): LayerPlan = LayerTables.load(directory).plan(model)

        /** The type in a label. */
        fun type(label: String): String = label.split(':')[2]
        fun type(attributes: ImageAttributes): String = type(attributes.label!!)
    }
}

/** The cells of a table of the module: UTF-8, every line ended by one LF, no empty cell. */
internal fun layerCells(file: Path, at: String = file.fileName.toString()): List<List<String>> {
    layerNeed(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) in 1L..(1L shl 20), FILE, at)
    val bytes = Files.readAllBytes(file)
    val text = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        throw LayerRefused(TEXT, "$at is not UTF-8")
    }
    layerNeed(text.endsWith('\n'), TEXT, "$at has no last line end")
    val lines = text.dropLast(1).split('\n')
    for ((index, line) in lines.withIndex()) layerNeed(line.none { it != '\t' && (Character.isISOControl(it) || it == '\uFFFD') }, TEXT, "$at line ${index + 1}")
    val cells = lines.map { it.split('\t') }
    for ((index, row) in cells.withIndex()) layerNeed(row.none { it.isEmpty() || it.trim() != it }, CELLS, "$at line ${index + 1}")
    return cells
}
