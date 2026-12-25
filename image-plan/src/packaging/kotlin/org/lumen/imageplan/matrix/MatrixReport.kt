// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Profile
import org.lumen.imageplan.packinputs.PackInputsRefused
import org.lumen.imageplan.receiptbind.ReceiptBindRefused
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerRow
import org.lumen.imageplan.treebind.TreeBindRejected

/** What the matrix asks beside the loaders and the layer. Those have causes of their own, LayerIssue and PackInputsIssue. */
internal enum class MatrixIssue {
    /** The registry has a model that may be built, and the tables have none of it. */ NO_TABLES,
    /** The tables have a model or a stock that the registry does not declare. */ NOT_DECLARED,
    /** A table is not the reviewed one, or a digest that rests on it was not renewed. */ PIN,
    /** A table that has a row for every model or stock lacks one. */ NO_ROW,
    /** A row of such a table that nobody can read, or that does not fit the others. */ ROW,
    /** The packages of a model, their places, owners or labels. */ APPS,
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

/** One thing that is wrong. [table] is a path below the module, [line] the one in it. Only a row about an installation has a [stock]. Anything else is about the one image of the model. */
internal data class MatrixProblem(val issue: Enum<*>, val model: String?, val stock: String?, val table: String?, val line: Int?, val what: String)

/** Everything that was found, from any thread. The same line that is wrong for several of the [models] is one row for the reader. */
internal class MatrixReport(models: List<Profile>) {
    private val stocks = models.filter { it.boundary != Boundary.HOLD }.associate { it.id to it.versions }
    private val found = linkedSetOf<MatrixProblem>()

    val problems: List<MatrixProblem> get() = synchronized(found) { found.toList() }

    fun add(problem: MatrixProblem) { synchronized(found) { found += problem } }

    /** A refusal of a loader or of the layer. The path of the base stays out of the text, as there. */
    fun add(failure: Exception, model: String?, place: Pair<String?, Int?> = null to null) {
        fun say(issue: Enum<*>, what: String) = add(MatrixProblem(issue, model, null, place.first, place.second, what))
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
        val models = all.groupBy({ it.model.orEmpty() }) { it.stock }.toSortedMap().map { (model, stocks) -> if (model.isEmpty()) "-" else if (null in stocks || stocks.toSet() == this.stocks[model]?.toSet()) model else stocks.filterNotNull().sorted().joinToString(",") { "$model-$it" } }
        listOf(one.issue.name, models.joinToString(","), one.table ?: "-", one.line ?: "-", one.what).joinToString("\t")
    }

    /** Ends the process with every problem, or gives [good]. */
    fun answer(good: String): String {
        val rows = rows()
        check(rows.isEmpty()) { "BLOCKED: matrix: ${rows.size} problems\nissue\tmodels\ttable\tline\twhat\n${rows.joinToString("\n")}" }
        return good
    }
}

/** The table of a row below the module, and its line there. */
internal val LayerRow.place: Pair<String, Int> get() = "layer/$table" to line

/** Whether a refusal is about this row. */
internal fun LayerRefused.names(row: LayerRow) = where == row.where || where.startsWith("${row.where} ") || where.startsWith("${row.where}:")
