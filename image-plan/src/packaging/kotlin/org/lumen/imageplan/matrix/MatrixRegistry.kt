// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.AppAssignment
import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.AppRows
import org.lumen.imageplan.Declaration
import org.lumen.imageplan.LivePolicy
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Registry
import org.lumen.imageplan.RowRefused
import org.lumen.imageplan.Rule
import org.lumen.imageplan.digest
import org.lumen.imageplan.packinputs.PackRegistry

/**
 * The registry and the tables beside it that have a row for every pair, for a check that goes on. A build stops at the first table that is
 * not the reviewed one, that has a wrong row or that lacks a pair. Here each of these is a problem in [report], and [known] and [packages] have the
 * pairs that every table knows. They are null if there is not even that.
 */
internal class MatrixRegistry(private val module: Path, /** Which package each model gets, see [AppRows]. */ rows: Path) {
    private val early = mutableListOf<MatrixProblem>()
    /** Null if nobody can read it. */ val registry = pinned(REGISTRY, early::add, Registry::load, Registry::parse)
    val declared: List<Declaration> = registry?.matrix().orEmpty()
    val report = MatrixReport(declared).also { early.forEach(it::add) }
    /** What was not asked, because it rests on something that is wrong already. */
    val unasked = mutableListOf<String>()
    /** Those of them that may be built. */
    val open: List<Declaration> = registry?.planned().orEmpty()
    private val left = mutableSetOf<Pair<String, String>>()
    /** Profiles and members in revisions.tsv without a sound row for any stock. */
    private val unfinished = mutableSetOf<List<String>>()
    val known: PackRegistry?
    val packages: AppAssignment?

    init {
        val policy = pinned(LivePolicy.TABLE, report::add, LivePolicy::load, sound(LivePolicy.TABLE, LivePolicy::parse, ::refusing) { row, _ -> judged(row) })
        if (registry != null) policy?.let(::revisions)
        val rules = pinned(Planner.TABLE, report::add, Planner::operations, sound<List<Rule>>(Planner.TABLE, Planner::rules) { row, all -> open.filter { row[0] in Planner.recipes(it.profile, all) } })
        val labels = pinned(AppLabels.TABLE, report::add, AppLabels::read, sound(AppLabels.TABLE, AppLabels::rows) { row, _ -> open.filter { it.key == row[0] to row.getOrNull(1) } })
        if (registry != null && labels != null) labelRows()
        known = if (registry == null || policy == null || rules == null || labels == null || open.all { it.key in left }) null else asked("the application plan") {
            val rest = registry.without(left)
            val members = rest.profiles.values.flatMap { p -> p.members.map { p.routes.revision to it } }.toSet()
            val names = rest.planned().map { it.key }.toSet()
            val planner = Planner(rest, policy.only(members), rules)
            AppLabels.of(rest, labels.filterKeys { it in names }).let { PackRegistry(planner) { it } }
        }
        val table = asked("the packages") { AppRows.parse("${rows.fileName}", Files.readString(rows)) }
        packages = if (known == null || table == null) null.also { unasked += "which package each pair gets" } else asked("the packages of all pairs") {
            AppAssignment(known.planner, table) { row, failure -> report.add(MatrixProblem(MatrixIssue.APPS, row.profile.id, row.stock, null, null, "its packages: ${failure.message}")) }
        }
        // A pair that is left out has its problem already, and its model is no stranger.
        for (model in packages?.strangers.orEmpty() - declared.map { it.profile.id }.toSet()) report.add(MatrixProblem(MatrixIssue.NOT_DECLARED, null, null, null, null, "${rows.fileName}: packages for $model, which is no model"))
    }

    /** The layout of one pair with its labels, or null if it is known already why there is none. */
    fun layout(row: Declaration): AppLayout? = known?.takeIf { row.key !in left }?.let { AppLayout.resolve(it.planner, row.profile.id, row.stock).also(it.labels::attributes) }

    private val Declaration.key get() = profile.id to stock
    /** Line by line, with the number in the module. */
    private fun rows(table: String) = Files.readAllLines(module.resolve(table)).mapIndexed { index, line -> MatrixCopy.Line(index + 1, line) }
    private fun <T : Any> asked(what: String, ask: () -> T): T? = try { ask() } catch (failure: Exception) {
        report.add(MatrixProblem(MatrixIssue.APPS, null, null, null, null, "$what: ${if (failure is RuntimeException) failure.message else failure}"))
        null
    }

    /**
     * What [parse] makes of a table without the rows that it refuses. Each of them is a problem of the pairs that take it, and nobody asks for those any more. [rest] gives
     * the rows that go on without a refused one.
     */
    private fun <T : Any> sound(table: String, parse: (String) -> T, rest: (List<String>, List<MatrixCopy.Line>) -> List<MatrixCopy.Line> = { _, rows -> rows },
                                takers: (List<String>, T) -> List<Declaration>): (String) -> T = { text ->
        val refused = mutableListOf<Pair<MatrixCopy.Line, String>>()
        fun ask(rows: List<MatrixCopy.Line>): T = try { parse(rows.joinToString("\n") { it.text }) } catch (wrong: RowRefused) {
            val row = rows[wrong.line - 1]
            refused += row to wrong.what
            ask(rest(row.cells, rows - row))
        }
        ask(text.split('\n').mapIndexed { index, line -> MatrixCopy.Line(index + 1, line) }).also { made ->
            for ((row, what) in refused) {
                val own = takers(row.cells, made)
                left += own.map { it.key }
                for (pair in own.ifEmpty { listOf(null) }) report.add(MatrixProblem(MatrixIssue.ROW, pair?.profile?.id, pair?.stock, table, row.number, what))
            }
        }
    }

    /** The pairs about which a row of revisions.tsv says something. The one for any stock stands behind every stock of its model. */
    private fun judged(row: List<String>): List<Declaration> = open.filter { pair ->
        pair.profile.routes.revision == row[0] && row.getOrNull(1) in pair.profile.members && (row.getOrNull(2) == LivePolicy.ANY || LivePolicy.version(pair.stock) == row.getOrNull(2))
    }

    /** Without its row for any stock nobody can ask the other rows of a member. */
    private fun refusing(row: List<String>, rows: List<MatrixCopy.Line>): List<MatrixCopy.Line> {
        val member = row.take(2)
        val own = rows.filter { it.cells.take(2) == member }
        if (member.size < 2 || own.any { it.cells.getOrNull(2) == LivePolicy.ANY }) return rows
        unfinished += member
        if (own.isNotEmpty()) unasked += "the other rows of ${member[1]} in ${LivePolicy.TABLE}"
        return rows - own.toSet()
    }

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
        val wanted = declared.map { it.profile }.distinct().filter { it.routes.revision !in setOf("refused", "unmapped") }.flatMap { p -> p.members.map { (p.routes.revision to it) to p } }.toMap()
        val there = policy.rows.map { it.profile to it.member }.toSet()
        for ((member, profile) in wanted) if (member !in there) {
            if (member.toList() !in unfinished) report.add(MatrixProblem(MatrixIssue.NO_ROW, profile.id, null, LivePolicy.TABLE, null, "no row for ${member.second} in the profile ${member.first}"))
            left += profile.versions.map { profile.id to it }
        }
        for (member in there - wanted.keys) report.add(MatrixProblem(MatrixIssue.NOT_DECLARED, null, null, LivePolicy.TABLE, rows(LivePolicy.TABLE).first { it.cells[0] to it.cells.getOrNull(1) == member }.number, "the registry has no ${member.second} in the profile ${member.first}"))
        for ((pair, row) in policy.refused(declared.filter { it.key !in left })) report.add(MatrixProblem(MatrixIssue.NO_ROW, pair.profile.id, pair.stock, LivePolicy.TABLE, rows(LivePolicy.TABLE).first { it.cells.getOrNull(4) == "${row.source}" }.number,
            "no verdict about this stock but the refusal of the row ${row.version}"))
    }

    /** Names every pair without a label row of its own, each row that is about no pair of the registry, and each label that no package of this project has. */
    private fun labelRows() {
        val there = rows(AppLabels.TABLE).drop(1).filter { it.cells.size > 1 }.associateBy { it.cells[0] to it.cells[1] }
        for (row in open) if (row.key !in there) {
            left += row.key
            report.add(MatrixProblem(MatrixIssue.NO_ROW, row.profile.id, row.stock, AppLabels.TABLE, null, "no row of this pair"))
        }
        for ((key, line) in there - open.map { it.key }.toSet()) report.add(MatrixProblem(MatrixIssue.NOT_DECLARED, key.first, key.second, AppLabels.TABLE, line.number, "a row about a pair that the registry does not have"))
        for (line in there.values) if (line.cells.getOrNull(2).orEmpty().let { it != APP_LABEL && it.matches(label) }) report.add(MatrixProblem(MatrixIssue.APPS, line.cells[0], line.cells[1], AppLabels.TABLE, line.number, "${line.cells[2]} is no label of an app in a system image, which is $APP_LABEL"))
    }

    companion object {
        const val REGISTRY = "registry.toml"
        /** What every app of every published image has. A row without a label or with one that nobody can read has a problem of its own. */
        private const val APP_LABEL = "u:object_r:system_file:s0"
        private val label = Regex("u:object_r:[a-z][a-z0-9_]*:s0")
    }
}
