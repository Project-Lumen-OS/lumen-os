// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.digest
import org.lumen.imageplan.packinputs.PackInputsIssue.*

/** Exact cause of a refusal. Tests compare it, so a case cannot pass because of an unrelated check. */
internal enum class PackInputsIssue {
    DIRECTORY, MISSING, UNKNOWN_FILE, NOT_A_FILE, LIMIT, TEXT, HEADER, UNKNOWN_COLUMN, ROWS, CELLS, DUPLICATE, ORDER, VALUE, PARENT, ORIGIN,
    SYSTEM_ROOT, NOT_A_DIRECTORY, APP_PLACE, APP_UNCHANGED,
    CAPABILITY_ROW_MISSING, CAPABILITY_NODE_MISSING, CAPABILITY_NODE_KIND, CAPABILITY_DIFFERENT, CAPABILITY_REPLACED,
    LIST_DIGEST, LIST_FORM, LIST_FIELD, LIST_END, LIST_NODE_MISSING, LIST_NODE_KIND, LIST_FILE_DIFFERENT, LIST_LINK_DIFFERENT, LIST_FILE_MISSING, LIST_NAME_MISSING,
    EVIDENCE_FILE_MISSING, EVIDENCE_FILE_LISTED, EVIDENCE_FILE_DIFFERENT, RULE_DIFFERENT,
    EVIDENCE_DOCUMENT, GROUND_MISSING, GROUND_EXTRA, GROUND_KIND, GROUND_COUNT, RUN_NAME, RESTORED_BASE, RESTORED_LIST, RESTORED_PACKING, RESTORED_LOST, RESTORED_PROOFS,
    DESTINATION, PAIR, CENSUS, CENSUS_IMAGE, CENSUS_NODE, TREE_EXTRA, TREE_MISSING, TREE_KIND, TREE_HARD_LINK, TREE_TARGET, TREE_CONTENT,
    IMAGE_NOT_COMPRESSED, IMAGE_TIMES, IMAGE_MODEL, PACKAGE_VERSION, LAYER_RULE,
    RELEASE, REVIEW, BASE_FIXES, BLANKED,
    /** Nobody can say how a file is signed. */ SIGNING, /** What came back is not the file that was sent with another signature. */ SIGNED,
}

/**
 * [where] is a document and its line, so the text alone leads to the place. A path can be sensitive: as in the audit it is
 * not in the default text, only in [relativePath].
 */
internal class PackInputsRefused(val issue: PackInputsIssue, val where: String, val relativePath: String? = null) :
    IllegalArgumentException("BLOCKED: pack inputs: $issue $where")

internal fun demand(ok: Boolean, issue: PackInputsIssue, where: String, path: String? = null) {
    if (!ok) throw PackInputsRefused(issue, where, path)
}

/** One line of a document. Every cell is read by its own function, and "-" stands for a column that does not apply. */
internal class PackRow(private val document: String, private val line: Int, private val header: List<String>, private val cells: List<String>) {
    private fun cell(column: String) = cells[header.indexOf(column)]
    fun refuse(issue: PackInputsIssue, column: String, why: String? = null): Nothing = throw PackInputsRefused(issue, listOfNotNull("$document line $line $column", why).joinToString(" "))

    fun text(column: String, shape: Regex): String = cell(column).also { if (!shape.matches(it)) refuse(VALUE, column) }
    fun number(column: String): Long = text(column, decimal).toLongOrNull() ?: refuse(VALUE, column)
    fun id(column: String): Int = number(column).takeIf { it <= Int.MAX_VALUE }?.toInt() ?: refuse(VALUE, column)
    fun optional(column: String, shape: Regex): String? = if (cell(column) == "-") null else text(column, shape)
    fun mask(column: String): ULong = text(column, hexadecimal).removePrefix("0x").toULong(16)
    /** The line as it is in the document. */
    fun whole() = cells.joinToString("\t")
    fun none(vararg columns: String) { for (column in columns) if (cell(column) != "-") refuse(VALUE, column) }

    private companion object {
        val decimal = Regex("0|[1-9][0-9]{0,18}")
        val hexadecimal = Regex("0x(0|[1-9a-f][0-9a-f]{0,15})")
    }
}

/**
 * One UTF-8 document of the records: a fixed header, then rows of tab separated cells, each line ended by one LF.
 * Nothing is trimmed, completed or converted. A document in any other form is refused.
 */
internal class PackTable(val name: String, private val rows: IntRange, vararg val header: String, /** The longest cell. */ private val longest: Int = MAX_CELL) {
    /** The rows in their order, and the digest of the bytes that they were read from. */
    fun read(directory: Path): Pair<List<PackRow>, String> {
        val (lines, sum) = text(directory, name, rows.last + 2)
        demand(lines.first().splitToSequence('\t').all { it in header }, UNKNOWN_COLUMN, name)
        demand(lines.first() == header.joinToString("\t"), HEADER, "$name needs ${header.joinToString(" ")}")
        demand(lines.size - 1 <= rows.last, LIMIT, "$name has more than ${rows.last} rows")
        demand(lines.size - 1 >= rows.first, ROWS, "$name needs ${rows.first} or more rows")
        val cells = lines.map { it.split('\t', limit = header.size + 1) } // one cell too many says enough as well
        for ((index, row) in cells.withIndex()) {
            demand(row.size == header.size && row.none { it.isEmpty() }, CELLS, "$name line ${index + 1}")
            demand(row.all { it.length <= longest }, LIMIT, "$name line ${index + 1} has a cell of more than $longest characters")
        }
        val seen = mutableSetOf<List<String>>()
        for ((index, row) in cells.withIndex()) demand(seen.add(row), DUPLICATE, "$name line ${index + 1}")
        return cells.drop(1).mapIndexed { index, row -> PackRow(name, index + 2, header.toList(), row) } to sum
    }

    /** The digest of a document that has only [some] of the rows. */
    fun sum(some: List<PackRow>) = digest((listOf(header.joinToString("\t")) + some.map { it.whole() }).joinToString("") { "$it\n" })

    /** [keys] of all rows in their order: none twice, each one after the one before it. */
    fun sorted(keys: List<String>, first: Int = 2) {
        val seen = mutableSetOf<String>()
        for ((index, key) in keys.withIndex()) demand(seen.add(key), DUPLICATE, "$name line ${index + first}", key)
        for ((index, pair) in keys.zipWithNext().withIndex()) demand(pair.first < pair.second, ORDER, "$name line ${index + first + 1}", pair.second)
    }

    companion object {
        /** Enough for [PackBase.MAX_NODES] rows with a path, a label and a digest. */
        const val MAX_BYTES = 32 shl 20
        const val MAX_CELL = 4096

        /** The lines of a document in [directory], no more than [most] of them, and the digest of its bytes. */
        private fun text(directory: Path, name: String, most: Int): Pair<List<String>, String> {
            val path = directory.resolve(name)
            demand(Files.exists(path, NOFOLLOW_LINKS), MISSING, name)
            demand(Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.getAttribute(path, "unix:nlink", NOFOLLOW_LINKS) == 1, NOT_A_FILE, name)
            val bytes = Files.newInputStream(path, NOFOLLOW_LINKS).use { it.readNBytes(MAX_BYTES + 1) }
            demand(bytes.size <= MAX_BYTES, LIMIT, "$name has more than $MAX_BYTES bytes")
            val text = try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                throw PackInputsRefused(TEXT, "$name is not UTF-8")
            }
            demand(text.endsWith('\n'), TEXT, "$name has no last line end")
            // One line more than there may be is enough to refuse the rest. 32 MiB of short lines would not fit as a list.
            val lines = text.dropLast(1).splitToSequence('\n').take(most).toList()
            for ((index, line) in lines.withIndex()) {
                demand(line.isNotEmpty() && line.none { it != '\t' && (Character.isISOControl(it) || it == '\uFFFD') }, TEXT, "$name line ${index + 1}")
            }
            return lines to digest(bytes)
        }

        /** A document without a header, one value in each line. */
        fun lines(directory: Path, name: String, most: Int): Pair<List<String>, String> =
            text(directory, name, most + 1).also { (lines, _) -> demand(lines.size <= most, LIMIT, "$name has more than $most lines") }
    }
}
