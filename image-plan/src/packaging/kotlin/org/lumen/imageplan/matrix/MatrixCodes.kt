// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Path
import org.lumen.imageplan.AppAssignment
import org.lumen.imageplan.Declaration
import org.lumen.imageplan.PublishedCodes
import org.lumen.imageplan.RowRefused

/**
 * Every package of every pair in [assigned] against the version code that it went out with. A lower one is a problem, or if its row in [PublishedCodes] states it, one line of
 * the answer about what waits for the owner. A row that waits for a fall that is no longer there is a problem too. [whole] says that no pair is left out, so that a row
 * without a taker is one of nobody.
 */
internal fun matrixCodes(module: Path, assigned: AppAssignment, whole: Boolean, report: MatrixReport): List<String> {
    fun say(issue: MatrixIssue, pair: Declaration?, line: Int?, what: String) = report.add(MatrixProblem(issue, pair?.profile?.id, pair?.stock, PublishedCodes.TABLE, line, what))
    val codes = try {
        PublishedCodes.load(module)
    } catch (refused: RowRefused) {
        say(MatrixIssue.ROW, null, refused.line, refused.what)
        return emptyList()
    } catch (failure: Exception) {
        say(MatrixIssue.FAILED, null, null, "${failure.javaClass.simpleName}: ${failure.message}")
        return emptyList()
    }
    val lines = codes.rows.withIndex().associate { (index, row) -> row to index + 2 }
    val taken = mutableSetOf<PublishedCodes.Row>()
    val waiting = sortedMapOf<String, MutableSet<String>>()
    for (own in assigned.pairs.values) {
        val pair = own.layout.declaration
        for ((app, producer) in own.layout.required.zip(own.producers)) {
            val row = codes.of(pair.profile, app)
            if (row == null) {
                say(MatrixIssue.NO_ROW, pair, null, "no word about the version that $app went out with. A package that never did has a row that says so")
                continue
            }
            taken += row
            val now = assigned.identity(producer)
            val code = now.code ?: 0
            val before = "$app has the version code $code, and ${row.code} went out with ${row.release}"
            when {
                now.owner != row.owner -> say(MatrixIssue.CODE, pair, lines[row], "$app is the package ${now.owner}, and it went out as ${row.owner}")
                row.least == null || code >= row.least -> if (row.waits != null) say(MatrixIssue.CODE, pair, lines[row], "$app has the version code $code, so nothing waits for the owner any more")
                code == row.waits -> waiting.getOrPut(before) { sortedSetOf() } += pair.profile.id
                else -> say(MatrixIssue.CODE, pair, lines[row], before)
            }
        }
    }
    if (whole) for (row in codes.rows - taken) say(MatrixIssue.NOT_DECLARED, null, lines[row], "no pair takes the row about ${row.app} of ${row.line}")
    return waiting.map { (what, models) -> "$what: ${models.joinToString(",")}" }
}
