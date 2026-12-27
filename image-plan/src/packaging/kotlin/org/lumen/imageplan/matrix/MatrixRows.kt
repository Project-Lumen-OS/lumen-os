// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import org.lumen.imageplan.above
import org.lumen.imageplan.systemlayer.LayerEditors
import org.lumen.imageplan.systemlayer.LayerMoment
import org.lumen.imageplan.systemlayer.LayerOperation
import org.lumen.imageplan.systemlayer.LayerPlan
import org.lumen.imageplan.systemlayer.LayerRow

/** What works on a node that has to be there, or asks for one. */
private val standing = setOf(LayerOperation.APPEND, LayerOperation.EDIT, LayerOperation.PRESENT, LayerOperation.LINK, LayerOperation.LINE, LayerOperation.LINE_START)

/** Something that is wrong with [row], whatever the base has. [what] names another row the way that the reader knows it. */
internal class MatrixRow(val issue: MatrixIssue, val row: LayerRow, val what: ((LayerRow) -> String) -> String)

/**
 * What the rows of a plan say about each other and about the [packages] of the application plan, without a base. The layer refuses most
 * of it too when the base is there, one after the other. That a row undoes an earlier one is only seen here.
 */
internal fun matrixRows(plan: LayerPlan, packages: Set<String>): List<MatrixRow> = MatrixRows(plan, packages).problems()

private class MatrixRows(private val plan: LayerPlan, private val packages: Set<String>) {
    /** The packages and every directory above one. */
    private val taken = packages + packages.flatMap(::above)
    /** The rows that change something. A name with "/" in front stands beside the system directory, and an editor of a whole directory says only later what it changes there. */
    private val rows = plan.rows.filter { it.operation.changes && it.path != "." && !it.path.startsWith("/") }
    private val files = rows.filter { it.places }.associateBy { it.path }

    /** It puts a whole file in its place. */
    private val LayerRow.places get() = attributes != null && operation != LayerOperation.DIRECTORY
    private val LayerRow.removes get() = operation == LayerOperation.REMOVE

    fun problems(): List<MatrixRow> = rows.flatMapIndexed { index, row -> change(row, rows.subList(0, index)) } + removed() +
        packages.sorted().mapNotNull { path -> above(path).firstNotNullOfOrNull(files::get)?.let { MatrixRow(MatrixIssue.PATH, it) { _ -> "$path is a package below ${it.path}, which is a file" } } }

    /** What is wrong with a [row] that changes something, behind those [before] it. */
    private fun change(row: LayerRow, before: List<LayerRow>): List<MatrixRow> {
        val path = row.path
        fun wrong(issue: MatrixIssue, what: ((LayerRow) -> String) -> String) = MatrixRow(issue, row, what)
        val file = above(path).firstOrNull { it in files || it in packages }
        val worked = before.firstOrNull { row.removes && !it.removes && (it.path == path || it.path.startsWith("$path/")) }
        // The file of this row takes the place of what an append, an edit or a label has made. Only two whole files can say that they mean it.
        val covered = before.firstOrNull { row.places && it.path == path && !it.removes && !it.places }
        // A directory that a row has removed has to be made again before something can lie in it.
        val gone = before.indexOfLast { !row.removes && it.removes && it.path in above(path) }.takeIf { it >= 0 }?.let { at -> before[at].takeIf { gone -> before.drop(at + 1).none { it.operation == LayerOperation.DIRECTORY && it.path == gone.path } } }
        return listOfNotNull(
            if ((row.operation != LayerOperation.EDIT || row.places) && path in taken) wrong(MatrixIssue.PATH) { "$path is a package or a directory above one" } else null,
            file?.let { wrong(MatrixIssue.PATH) { _ -> "$path lies below $it, which is a file" } },
            worked?.let { wrong(MatrixIssue.ORDER) { at -> "$path goes after ${at(it)} has worked on it" } },
            covered?.let { wrong(MatrixIssue.ORDER) { at -> "$path is placed over the work of ${at(it)}" } },
            gone?.let { wrong(MatrixIssue.ORDER) { at -> "$path lies below ${it.path}, which ${at(it)} has removed" } },
        )
    }

    /** A row that works on a node, or asks for one, needs a node that no earlier row has removed. The files of an editor are asked by LayerContract. */
    private fun removed(): List<MatrixRow> {
        val all = plan.rows.filter { it.path != "." }
        return all.withIndex().filter { (_, row) -> needsNode(row) }.mapNotNull { (index, row) ->
            val last = (if (row.moment == LayerMoment.FINAL) all else all.subList(0, index)).lastOrNull { it.path == row.path && it.operation.changes && (it.attributes != null || it.removes) }
            last?.takeIf { it.removes }?.let { MatrixRow(MatrixIssue.ORDER, row) { at -> "${row.path} was removed by ${at(it)}" } }
        }
    }

    private fun needsNode(row: LayerRow) = row.operation in standing && row.moment != LayerMoment.BASE && !(row.moment == LayerMoment.FINAL && row.path in taken) &&
        !(row.operation == LayerOperation.EDIT && (row.places || row.editor?.let(LayerEditors::get)?.files?.invoke(row).orEmpty().any { it.path == row.path }))
}
