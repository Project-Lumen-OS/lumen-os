// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.AppAssignment
import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.AppRows
import org.lumen.imageplan.LivePolicy
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Registry
import org.lumen.imageplan.RowRefused
import org.lumen.imageplan.Rule
import org.lumen.imageplan.digest
import org.lumen.imageplan.packinputs.PackRegistry

/**
 * The registry and the tables beside it, for a check that goes on. A build stops at the first table that is
 * not the reviewed one, that has a wrong row or that lacks a model. Here each of these is a problem in [report], and [known] and [packages] have the
 * models that every table knows. They are null if there is not even that.
 */
internal class MatrixRegistry(private val module: Path, /** Which package each model gets, see [AppRows]. */ rows: Path) {
    private val early = mutableListOf<MatrixProblem>()
    /** Null if nobody can read it. */ val registry = pinned(REGISTRY, early::add, Registry::load, Registry::parse)
    val declared: List<Profile> = registry?.profiles?.values.orEmpty().toList()
    val report = MatrixReport(declared).also { early.forEach(it::add) }
    /** What was not asked, because it rests on something that is wrong already. */
    val unasked = mutableListOf<String>()
    /** Those of them that may be built. */
    val open: List<Profile> = registry?.planned().orEmpty()
    private val left = mutableSetOf<String>()
    /** The stocks of a model whose row nobody can read. That is the problem, and not that no row is about them. */
    private val unread = mutableSetOf<Pair<String, String?>>()
    val known: PackRegistry?
    val packages: AppAssignment?

    init {
        val policy = pinned(LivePolicy.TABLE, report::add, LivePolicy::load, sound(LivePolicy.TABLE, LivePolicy::parse) { row, _ -> judged(row) })
        if (registry != null) policy?.let(::revisions)
        val rules = pinned(Planner.TABLE, report::add, Planner::operations, sound<List<Rule>>(Planner.TABLE, Planner::rules) { row, all -> open.filter { row[0] in Planner.recipes(it, all) }.map { it.id to null } })
        known = if (registry == null || policy == null || rules == null || open.all { it.id in left }) null else asked("the application plan") {
            val rest = registry.without(left)
            val members = rest.profiles.values.flatMap { p -> p.members.map { p.routes.revision to it } }.toSet()
            PackRegistry(Planner(rest, policy.only(members), rules))
        }
        val table = asked("the packages") { AppRows.parse("${rows.fileName}", Files.readString(rows)) }
        packages = if (known == null || table == null) null.also { unasked += "which package each model gets" } else asked("the packages of all models") {
            AppAssignment(known.planner, table) { model, failure -> report.add(MatrixProblem(MatrixIssue.APPS, model.id, null, null, null, "its packages: ${failure.message}")) }
        }
        // A model that is left out has its problem already and is no stranger.
        for (model in packages?.strangers.orEmpty() - declared.map { it.id }.toSet()) report.add(MatrixProblem(MatrixIssue.NOT_DECLARED, null, null, null, null, "${rows.fileName}: packages for $model, which is no model"))
    }

    /** The layout of one model whose packages all get their label, or null if it is known already why there is none. */
    fun layout(model: Profile): AppLayout? = known?.takeIf { model.id !in left }?.let { AppLayout.resolve(it.planner, model.id).also(AppLabels.every::attributes) }

    /** Line by line, with the number in the module. */
    private fun rows(table: String) = Files.readAllLines(module.resolve(table)).mapIndexed { index, line -> MatrixCopy.Line(index + 1, line) }
    private fun <T : Any> asked(what: String, ask: () -> T): T? = try { ask() } catch (failure: Exception) {
        report.add(MatrixProblem(MatrixIssue.APPS, null, null, null, null, "$what: ${if (failure is RuntimeException) failure.message else failure}"))
        null
    }

    /**
     * What [parse] makes of a table without the rows that it refuses. Each of them is a problem of the models that [takers] names. Nobody asks for those any more, but for one
     * with a stock behind its name: that row says where an image may be installed, and the image itself is the same.
     */
    private fun <T : Any> sound(table: String, parse: (String) -> T, takers: (List<String>, T) -> List<Pair<String, String?>>): (String) -> T = { text ->
        val refused = mutableListOf<Pair<MatrixCopy.Line, String>>()
        fun ask(rows: List<MatrixCopy.Line>): T = try { parse(rows.joinToString("\n") { it.text }) } catch (wrong: RowRefused) {
            val row = rows[wrong.line - 1]
            refused += row to wrong.what
            ask(rows - row)
        }
        ask(text.split('\n').mapIndexed { index, line -> MatrixCopy.Line(index + 1, line) }).also { made ->
            for ((row, what) in refused) {
                val own = takers(row.cells, made)
                left += own.filter { it.second == null }.map { it.first }
                unread += own
                for ((model, stock) in own.ifEmpty { listOf(null to null) }) report.add(MatrixProblem(MatrixIssue.ROW, model, stock, table, row.number, what))
            }
        }
    }

    /** The models, each with its stock, about which a row of revisions.tsv says something. */
    private fun judged(row: List<String>): List<Pair<String, String?>> = open.filter { it.routes.revision == row[0] && row.getOrNull(1) in it.members }
        .flatMap { model -> model.versions.filter { stock -> LivePolicy.version(stock).let { it != null && it == row.getOrNull(2) } }.map { model.id to it } }

    /** What [load] gives, or what [parse] makes of a text whose reviewed digest was not renewed. */
    private fun <T : Any> pinned(table: String, say: (MatrixProblem) -> Unit, load: (Path) -> T, parse: (String) -> T): T? {
        val file = module.resolve(table)
        val refused = try { return load(file) } catch (failure: RuntimeException) { failure }
        return try {
            val text = Files.readString(file)
            // A wrong row in a table with the reviewed digest is no question of the digest.
            parse(text).also { if (refused !is RowRefused) say(MatrixProblem(MatrixIssue.PIN, null, null, table, null, "${refused.message.orEmpty().substringBefore(", see ")}, its SHA-256 is ${digest(text)}. reviewedReport writes it")) }
        } catch (failure: Exception) {
            say(MatrixProblem(MatrixIssue.FAILED, null, null, table, null, "${failure.javaClass.simpleName}: ${failure.message}"))
            null
        }
    }

    /** Every member of a model with a profile of revisions has rows there, and nobody else. */
    private fun revisions(policy: LivePolicy) {
        val wanted = declared.filter { it.routes.revision !in setOf("refused", "unmapped") }.flatMap { p -> p.members.map { (p.routes.revision to it) to p } }.toMap()
        val there = policy.rows.map { it.profile to it.member }.toSet()
        for ((member, profile) in wanted) if (member !in there) {
            report.add(MatrixProblem(MatrixIssue.NO_ROW, profile.id, null, LivePolicy.TABLE, null, "no row for ${member.second} in the profile ${member.first}"))
            left += profile.id
        }
        for (member in there - wanted.keys) report.add(MatrixProblem(MatrixIssue.NOT_DECLARED, null, null, LivePolicy.TABLE, rows(LivePolicy.TABLE).first { it.cells[0] to it.cells.getOrNull(1) == member }.number, "the registry has no ${member.second} in the profile ${member.first}"))
        for (model in declared.filter { it.id !in left }) for ((stock, row) in policy.refused(model)) if (model.id to stock !in unread) {
            report.add(MatrixProblem(MatrixIssue.NO_ROW, model.id, stock, LivePolicy.TABLE, row?.let { rows(LivePolicy.TABLE).first { line -> line.cells.take(3) == listOf(it.profile, it.member, it.version) }.number },
                if (row == null) "no row about this stock, so nobody may install it" else "the registry has this stock, and its row refuses it"))
        }
    }

    companion object {
        const val REGISTRY = "registry.toml"
    }
}
