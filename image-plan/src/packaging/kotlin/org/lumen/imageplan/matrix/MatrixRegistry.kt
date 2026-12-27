// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.AppAssignment
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.AppPlaces
import org.lumen.imageplan.AppRows
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Registry
import org.lumen.imageplan.checkout
import org.lumen.models.Models

/**
 * The models and their packages, for a check that goes on. A build stops at the first model that is wrong. Here each of them is a problem in [report], and [known] and [packages] have the others. They are null if
 * there is not even that.
 */
internal class MatrixRegistry(module: Path, /** Which package each model gets, see [AppRows]. */ rows: Path, /** The models that somebody asks for, null for all of them. The packages of the others need not be there. */ only: Set<String>? = null) {
    private val early = mutableListOf<MatrixProblem>()
    /** Null if nobody can read it. */
    val registry: Registry? = try {
        Registry.of(Models.of(checkout(module))) { model, refused -> early += MatrixProblem(MatrixIssue.MODEL, model, null, null, null, refused.message.orEmpty()) }
    } catch (refused: IllegalArgumentException) { early += MatrixProblem(MatrixIssue.MODEL, null, null, null, null, refused.message.orEmpty()); null }
    val declared: List<Profile> = registry?.profiles?.values.orEmpty().toList()
    val report = MatrixReport(declared).also { early.forEach(it::add) }
    /** Whether every model can be read. */
    val whole: Boolean get() = early.isEmpty()
    /** What was not asked, because it rests on something that is wrong already. */
    val unasked = mutableListOf<String>()
    /** Those of them that may be built. */
    val open: List<Profile> = registry?.planned().orEmpty()
    val known: Planner? = registry?.let { all -> asked(AppPlaces.TABLE) { Planner(all, AppPlaces.load(module)) } }
    val packages: AppAssignment?

    init {
        val table = asked("the packages") { AppRows.parse("${rows.fileName}", Files.readString(rows)) }
        packages = if (known == null || table == null) null.also { unasked += "which package each model gets" } else asked("the packages of all models") {
            AppAssignment(known, table) { model, failure -> if (only == null || model.id in only) report.add(MatrixProblem(MatrixIssue.APPS, model.id, null, null, null, "its packages: ${failure.message}")) }
        }
        // A model that is left out has its problem already and is no stranger.
        for (model in packages?.strangers.orEmpty() - declared.map { it.id }.toSet() - early.mapNotNull { it.model }.toSet()) report.add(MatrixProblem(MatrixIssue.NOT_DECLARED, null, null, null, null, "${rows.fileName}: packages for $model, which is no model"))
    }

    /** The layout of one model, or null if it is known already why there is none. */
    fun layout(model: Profile): AppLayout? = known?.let { AppLayout.resolve(it, model.id) }

    private fun <T : Any> asked(what: String, ask: () -> T): T? = try { ask() } catch (failure: Exception) {
        report.add(MatrixProblem(MatrixIssue.APPS, null, null, null, null, "$what: ${if (failure is RuntimeException) failure.message else failure}"))
        null
    }
}
