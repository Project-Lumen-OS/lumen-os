// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import org.lumen.imageplan.systemlayer.LayerEditors
import org.lumen.imageplan.systemlayer.LayerMoment
import org.lumen.imageplan.systemlayer.LayerOperation
import org.lumen.imageplan.systemlayer.LayerPlan
import org.lumen.imageplan.systemlayer.LayerRow

/** What works on a node that has to be there, or asks for one. */
private val standing = setOf(LayerOperation.APPEND, LayerOperation.LABEL, LayerOperation.EDIT, LayerOperation.PRESENT, LayerOperation.IS_DIRECTORY, LayerOperation.LINK, LayerOperation.LINE, LayerOperation.LINE_START)

/** Something that is wrong with [row], whatever the base has. [what] names another row the way that the reader knows it. */
internal class MatrixRow(val issue: MatrixIssue, val row: LayerRow, val what: ((LayerRow) -> String) -> String)

/**
 * What the rows of a plan say about each other and about the [packages] of the application plan, without a base. The layer refuses most
 * of it too when the base is there, one after the other. That a row undoes an earlier one is only seen here.
 */
internal fun matrixRows(plan: LayerPlan, packages: Set<String>): List<MatrixRow> {
    val above = packages.flatMap { path -> generateSequence(path) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() } }.toSet()
    // A name with "/" in front stands beside the system directory, and an editor of a whole directory says only later what it changes there.
    val rows = plan.rows.filter { it.operation.changes && it.path != null && it.path != "." && !it.path.startsWith("/") }
    fun LayerRow.places() = attributes != null && operation != LayerOperation.DIRECTORY
    val files = rows.filter { it.places() }.associateBy { it.path!! }
    val found = mutableListOf<MatrixRow>()
    for ((index, row) in rows.withIndex()) {
        val path = row.path!!
        val before = rows.subList(0, index)
        fun wrong(issue: MatrixIssue, what: ((LayerRow) -> String) -> String) { found += MatrixRow(issue, row, what) }
        if ((row.operation != LayerOperation.EDIT || row.places()) && path in above) wrong(MatrixIssue.PATH) { "$path is a package or a directory above one" }
        val parents = generateSequence(path.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() }.toList()
        parents.firstOrNull { it in files || it in packages }?.let { wrong(MatrixIssue.PATH) { _ -> "$path lies below $it, which is a file" } }
        if (row.operation == LayerOperation.REMOVE) before.firstOrNull { it.operation != LayerOperation.REMOVE && (it.path == path || it.path!!.startsWith("$path/")) }?.let { wrong(MatrixIssue.ORDER) { at -> "$path goes after ${at(it)} has worked on it" } }
        // The file of this row takes the place of what an append, an edit or a label has made. Only two whole files can say that they mean it.
        if (row.places()) before.firstOrNull { it.path == path && it.operation != LayerOperation.REMOVE && !it.places() }?.let { wrong(MatrixIssue.ORDER) { at -> "$path is placed over the work of ${at(it)}" } }
        // A directory that a row has removed has to be made again before something can lie in it.
        if (row.operation != LayerOperation.REMOVE) before.lastOrNull { it.operation == LayerOperation.REMOVE && it.path in parents }?.let { gone ->
            val again = before.drop(before.indexOf(gone) + 1).any { it.operation == LayerOperation.DIRECTORY && it.path == gone.path }
            if (!again) wrong(MatrixIssue.ORDER) { at -> "$path lies below ${gone.path}, which ${at(gone)} has removed" }
        }
    }
    // A row that works on a node, or asks for one, needs a node that no earlier row has removed. The files of an editor are asked by LayerContract.
    val all = plan.rows.filter { it.path != null && it.path != "." }
    for ((index, row) in all.withIndex()) {
        if (row.operation !in standing || row.moment == LayerMoment.BASE || row.moment == LayerMoment.FINAL && row.path in above) continue
        if (row.operation == LayerOperation.EDIT && (row.places() || row.editor?.let(LayerEditors::get)?.files?.invoke(row).orEmpty().any { it.path == row.path })) continue
        (if (row.moment == LayerMoment.FINAL) all else all.subList(0, index)).lastOrNull { it.path == row.path && it.operation.changes && (it.attributes != null || it.operation == LayerOperation.REMOVE) }
            ?.takeIf { it.operation == LayerOperation.REMOVE }?.let { found += MatrixRow(MatrixIssue.ORDER, row) { at -> "${row.path} was removed by ${at(it)}" } }
    }
    for (path in packages.sorted()) generateSequence(path.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() }.firstNotNullOfOrNull(files::get)
        ?.let { found += MatrixRow(MatrixIssue.PATH, it) { _ -> "$path is a package below ${it.path}, which is a file" } }
    return found
}
