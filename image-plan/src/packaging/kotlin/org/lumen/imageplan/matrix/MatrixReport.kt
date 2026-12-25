// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Declaration
import org.lumen.imageplan.packinputs.PackInputsRefused
import org.lumen.imageplan.receiptbind.ReceiptBindRefused
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerRow
import org.lumen.imageplan.treebind.TreeBindRejected

/** What the matrix asks beside the loaders and the layer. Those have causes of their own, LayerIssue and PackInputsIssue. */
internal enum class MatrixIssue {
    /** The registry has a model that may be built, and the tables have none of it. */ NO_TABLES,
    /** The tables have a model or a pair that the registry does not declare. */ NOT_DECLARED,
    /** A table is not the reviewed one, or a digest that rests on it was not renewed. */ PIN,
    /** A table that has a row for every pair or model lacks one. */ NO_ROW,
    /** A row of such a table that nobody can read, or that does not fit the others. */ ROW,
    /** The packages of a pair, their places, owners or labels. */ APPS,
    /** A package with a lower version code than the one that went out, or with another name. */ CODE,
    /** A condition that can never hold. */ CONDITION,
    /** A place that two rows want, or one below something that is no directory. */ PATH,
    /** A row that comes too late, so that it undoes the work of an earlier one. */ ORDER,
    /** What models.tsv has to say about the image of a model and does not. */ FACT,
    /** A word that nobody gives a value. */ WORD,
    /** The programs of the vendor are others than those of the base. */ ABI,
    /** The base is compiled for another kernel than the one of the model. */ KERNEL,
    /** The documents in the records do not allow an image of this base. */ DOCUMENTS,
    /** The description of the finished tree does not hold together. */ TREE,
    /** Something that no loader has a cause for. */ FAILED,
}

/** One thing that is wrong. [table] is a path below the module, [line] the one in it. Without [stock] it is about every stock of the model. */
internal data class MatrixProblem(val issue: Enum<*>, val model: String?, val stock: String?, val table: String?, val line: Int?, val what: String)

/** Everything that was found, from any thread. The same line that is wrong for several of the [pairs] is one row for the reader. */
internal class MatrixReport(pairs: List<Declaration>) {
    private val stocks = pairs.filter { it.boundary != Boundary.HOLD }.groupBy({ it.profile.id }) { it.stock }
    private val found = linkedSetOf<MatrixProblem>()

    val problems: List<MatrixProblem> get() = synchronized(found) { found.toList() }

    fun add(problem: MatrixProblem) { synchronized(found) { found += problem } }

    /** A refusal of a loader or of the layer. The path of the base stays out of the text, as there. */
    fun add(failure: Exception, model: String?, stock: String?, place: Pair<String?, Int?> = null to null) {
        fun say(issue: Enum<*>, what: String) = add(MatrixProblem(issue, model, stock, place.first, place.second, what))
        when (failure) {
            // The policy says all that is wrong with a tree at once, each in a line of its own.
            is LayerRefused -> failure.where.split("\n${failure.issue} ").forEach { say(failure.issue, it) }
            is PackInputsRefused -> say(failure.issue, failure.where)
            is ReceiptBindRefused -> say(MatrixIssue.DOCUMENTS, failure.message.orEmpty())
            is TreeBindRejected -> say(MatrixIssue.TREE, listOfNotNull(failure.message, failure.relativePath).joinToString(" "))
            else -> say(MatrixIssue.FAILED, "${failure.javaClass.simpleName}: ${failure.message}")
        }
    }

    /** In the order of the tables and their lines, whichever thread was first. */
    fun rows(): List<String> = problems.groupBy { it.copy(model = null, stock = null) }.entries.sortedWith(compareBy({ it.key.table.orEmpty() }, { it.key.line ?: 0 }, { it.key.what })).map { (one, all) ->
        val pairs = all.groupBy({ it.model.orEmpty() }) { it.stock }.toSortedMap().map { (model, stocks) -> if (model.isEmpty()) "-" else if (null in stocks || stocks.toSet() == this.stocks[model]?.toSet()) model else stocks.filterNotNull().sorted().joinToString(",") { "$model-$it" } }
        listOf(one.issue.name, pairs.joinToString(","), one.table ?: "-", one.line ?: "-", one.what).joinToString("\t")
    }

    /** Ends the process with every problem, or gives [good]. */
    fun answer(good: String): String {
        val rows = rows()
        check(rows.isEmpty()) { "BLOCKED: matrix: ${rows.size} problems\nissue\tmodels\ttable\tline\twhat\n${rows.joinToString("\n")}" }
        return good
    }
}

internal val Declaration.pair get() = "${profile.id}-$stock"

/** The table of a row below the module, and its line there. */
internal val LayerRow.place: Pair<String, Int> get() = "layer/$table" to line

/** Whether a refusal is about this row. */
internal fun LayerRefused.names(row: LayerRow) = where == row.where || where.startsWith("${row.where} ") || where.startsWith("${row.where}:")
