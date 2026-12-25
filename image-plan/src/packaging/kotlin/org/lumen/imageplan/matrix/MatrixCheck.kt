// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Declaration
import org.lumen.imageplan.systemlayer.LayerContract
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFiles
import org.lumen.imageplan.systemlayer.LayerIssue
import org.lumen.imageplan.systemlayer.LayerModel
import org.lumen.imageplan.systemlayer.LayerPlan
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerRow
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.imageplan.systemlayer.LayerTerm
import org.lumen.imageplan.systemlayer.layerNames
import org.lumen.tracks.gateproof.GateReceipt

/** What the repository gives one pair. All of it is worked out by the loaders of a real build. */
internal class MatrixPair(val pair: Declaration, val plan: LayerPlan, val layout: AppLayout)

/**
 * Every pair of the registry that may be built, against the tables of the module. Needs no base, record or package. The loaders
 * of a build say what is wrong. Where they stop, [MatrixCopy] lets them go on. [report] gets all of it, and [unasked] what was not
 * asked because it rests on something that is wrong already.
 */
internal class MatrixCheck(private val layer: Path, private val scratch: Path, private val declared: List<Declaration>, /** Null if it was said already why there is none. */ private val layouts: (Declaration) -> AppLayout?, private val report: MatrixReport) {
    val unasked = mutableListOf<String>()
    private val copy = MatrixCopy.of(layer, scratch.resolve("tables"))
    /** The copies are of the tables alone, and their rows name the files of the checkout. */
    private val files = LayerFiles.around(layer)
    /** Names that are gone from the shared tables. A refusal that says one of them only repeats what was said. */
    private val lost = mutableSetOf<String>()
    /** Types that only a lost row may have used. */
    private val unused = mutableSetOf<String>()
    /** Tables with a lost row, and models whose plan is not the one of the module. */
    private val harmed = mutableSetOf<String>()
    private val broken = mutableSetOf<String>()
    /** Models without any row left. */
    private val gone = mutableSetOf<String>()
    private lateinit var tables: LayerTables

    fun run(): List<MatrixPair> {
        val open = declared.filter { it.boundary != Boundary.HOLD }
        val stated = MODELS.let(copy::lines).drop(HEAD).map { it.cells[0] }.toSet()
        for (model in open.map { it.profile.id }.distinct() - stated) report.add(MatrixProblem(MatrixIssue.NO_TABLES, model, null, "layer/$MODELS", null, "a model of the registry without a recipe"))
        for (model in stated - open.map { it.profile.id }.toSet()) report.add(MatrixProblem(MatrixIssue.NOT_DECLARED, model, null, "layer/$MODELS", null,
            if (declared.any { it.profile.id == model }) "the registry holds this model, so nobody makes an image of it" else "no pair of the registry has this model"))
        tables = MatrixCopy.asked(::shared) { LayerTables.load(copy.directory, files) } ?: return emptyList<MatrixPair>().also { unasked += "every recipe" }
        for (table in copy.names.filter { it.startsWith("recipes/") || it.startsWith("parts/") }) form(table)
        val plans = tables.models.keys.mapNotNull { id -> plan(id)?.let { id to it } }.toMap()
        for (plan in plans.values) facts(plan.model, open.filter { it.profile.id == plan.model.id })
        val pairs = open.mapNotNull { row -> plans[row.profile.id]?.let { pair(row, it) } }
        audit()
        return pairs
    }

    private fun follows(refused: LayerRefused) = lost.any { it in refused.where } || refused.issue in setOf(LayerIssue.UNUSED, LayerIssue.TYPE_UNUSED) && unused.any { it in refused.where }
    private fun say(refused: LayerRefused, model: String?, table: String?, line: Int?) { if (!follows(refused)) report.add(refused, model, null, table?.let { "layer/$it" } to line) }

    /** The tables that belong to no recipe. A model that cannot be read goes with the ones that are like it. */
    private fun shared(refused: LayerRefused): Boolean {
        val words = refused.where.split(' ')
        val table = words[0]
        val line = words.getOrNull(2)?.takeIf { words[1] == "line" }?.toIntOrNull()?.let { copy.line(table, it) }
        if (line != null && refused.issue in single) {
            say(refused, line.cells[0].takeIf { table == MODELS }, table, line.number)
            // These two begin with the word of an editor or of a recipe, which is still there.
            if (table == LayerTables.DUTIES || table == LayerTables.LEFT) harmed += table else lost += line.cells[0]
            return copy.drop(table) { it === line } > 0
        }
        val model = words.getOrNull(1)?.takeIf { table == MODELS && line == null } ?: return false.also { say(refused, null, table, line?.number) }
        val own = copy.lines(MODELS).filter { it.cells[0] == model && it.cells.getOrNull(1) == words.getOrNull(2) }
        // A fact without a row of its own came with the first row, which says what the model is like.
        say(refused, model, MODELS, (own.firstOrNull() ?: copy.lines(MODELS).firstOrNull { it.cells[0] == model })?.number)
        broken += model
        // A model that has the name of an earlier one goes as a whole. Without this row it would lack the word, or have the one that it is like.
        if (refused.issue != LayerIssue.DUPLICATE && own.isNotEmpty() && words[2] !in setOf(LayerFact.LIKE, LayerFact.RECIPE, LayerFact.BASE).map { it.key }) return (copy.drop(MODELS) { it in own } > 0).also { unasked += "$model: its review" }
        // A model is only ever like an earlier one, so one pass finds all of them.
        val models = mutableSetOf(model)
        for (row in copy.lines(MODELS)) if (row.cells.getOrNull(1) == LayerFact.LIKE.key && row.cells.getOrNull(2) in models) models += row.cells[0]
        unasked += models.map { "$it: its rows in $MODELS cannot be taken" }
        gone += models
        for (table in models.map(LayerTables::planFile)) if (table in copy.names) copy.delete(table)
        return copy.drop(MODELS) { it.cells[0] in models } > 0
    }

    /** The form of one table of rows, for all models alike. */
    private fun form(table: String) {
        val (kind, name) = table.removeSuffix(".tsv").split('/')
        MatrixCopy.asked({ taken(copy, it, table, null) }) { LayerTables.load(copy.directory, files).table(kind, name) }?.rows?.forEach { row ->
            // A flag beside its own opposite: the row is there and nobody ever takes it.
            if (row.condition.split('|').any { all -> all.split(',').let { flags -> flags.any { "!$it" in flags } } })
                report.add(MatrixProblem(MatrixIssue.CONDITION, null, null, "layer/$table", copy.line(table, row.line)!!.number, "the condition ${row.condition} never holds"))
        } ?: run { unasked += "$table and what rests on it" }
    }

    /** Says what is wrong with a line of [table] and takes it out of [from]. False if the refusal is about no single line. */
    private fun taken(from: MatrixCopy, refused: LayerRefused, table: String, model: String?): Boolean {
        val now = WHERE.matchEntire(refused.where)?.groupValues?.get(2)?.toIntOrNull()
        val type = refused.where.substringAfterLast(" type ").takeIf { refused.issue == LayerIssue.TYPE_UNUSED }
        val line = if (type != null) from.lines(table).firstOrNull { it.text == "type\t$type" } else now?.let { from.line(table, it) }
        say(refused, model, table, line?.number)
        val head = from.lines(table).indexOfFirst { it.cells == LayerTables.header }
        if (line == null || refused.issue !in single || from.lines(table).indexOf(line).let { it <= head && line.cells[0] != "type" }) return false
        // Whatever only this line used is unused without it.
        if (from === copy) harmed += table
        line.cells.lastOrNull()?.split(':')?.getOrNull(2)?.let { unused += "type $it" }
        return from.drop(table) { it === line } > 0
    }

    /** The plan of a model with everything that its words, inputs and rows get wrong. Null if there is none, and not the reviewed one if a line had to go. */
    private fun plan(id: String): LayerPlan? {
        var own = copy
        var whole = true
        val plan = MatrixCopy.asked({ refused ->
            if (whole) { whole = false; own = copy.fork(scratch.resolve("tables-$id")) }
            val name = refused.where.substringBefore(' ')
            taken(own, refused, listOf("recipes/$name", "parts/$name").firstOrNull { it in own.names } ?: "recipes/$name", id)
        }) { LayerTables.load(own.directory, files).resolve(id) } ?: return null.also { broken += id; unasked += "$id: no plan" }
        val sound = whole && plan.tables.none { it in harmed }
        if (sound) {
            if (id !in broken) try { tables.plan(id) } catch (refused: LayerRefused) { say(refused, id, LayerTables.planFile(id), WHERE.matchEntire(refused.where)?.groupValues?.get(2)?.toInt()) }
        } else if (broken.add(id)) unasked += "$id: its review"
        val packages = declared.filter { it.profile.id == id && it.boundary != Boundary.HOLD }.mapNotNull { row -> runCatching { layouts(row) }.getOrNull() }.flatMap { all -> all.entries.map { it.path } }.toSet()
        fun number(row: LayerRow) = own.line(row.table, row.line)?.number
        for (wrong in matrixRows(plan, packages)) report.add(MatrixProblem(wrong.issue, id, null, wrong.row.place.first, number(wrong.row), wrong.what { "${it.table.substringAfterLast('/')} line ${number(it)}" }))
        // A question of the contract is about a row or about a fact of the model.
        // A row of a recipe or of the table that is gone from this copy would be missed among the questions a second time.
        val counted = (sound && LayerTables.DUTIES !in harmed).also { if (!it) unasked += "$id: whether its recipe asks every question" }
        for (wrong in LayerContract.problems(plan, code = declared.firstOrNull { it.profile.id == id }?.profile?.parts?.versionCode)) if (lost.none { it in wrong.what } && (counted || LayerTables.DUTIES !in "$wrong")) {
            val row = plan.rows.firstOrNull { it.where == wrong.where }
            val (table, line) = if (row != null) row.place.first to number(row)
                else if (wrong.where.startsWith("$MODELS ")) "layer/$MODELS" to stated(id, wrong.where.substringAfter(' '))
                else if (wrong.where.startsWith("${LayerTables.DUTIES} ")) "layer/${LayerTables.DUTIES}" to copy.line(LayerTables.DUTIES, wrong.where.substringAfterLast(' ').toInt())?.number
                else null to null
            report.add(MatrixProblem(LayerIssue.CONTRACT, id, null, table, line, if (row != null) wrong.what else "${wrong.where.removePrefix("$MODELS ")}: ${wrong.what}"))
        }
        return plan
    }

    /** The line with a fact of a model, its own one or the one of the model that it is like. Without the fact it is the last line of the model. */
    private fun stated(id: String, key: String?): Int? {
        val own = copy.lines(MODELS).filter { it.cells[0] == id }
        return own.lastOrNull { it.cells[1] == key }?.number ?: own.firstOrNull { it.cells[1] == LayerFact.LIKE.key }?.let { like -> stated(like.cells[2], key).takeIf { copy.lines(MODELS).any { line -> line.number == it && line.cells[1] == key } } } ?: own.lastOrNull()?.number
    }

    /** What the image of a model needs beside its rows, so that nobody finds out behind the stage. */
    private fun facts(model: LayerModel, pairs: List<Declaration>) {
        if (pairs.isEmpty()) return
        val profile = pairs.first().profile
        fun wrong(issue: MatrixIssue, key: String?, what: String) = report.add(MatrixProblem(issue, model.id, null, "layer/$MODELS", stated(model.id, key), what))
        val there = listOf(LayerFact.EPOCH to model.epoch, LayerFact.UUID to model.uuid) + if (model.ext4) emptyList() else listOf(LayerFact.BUDGET to model.budget?.toString())
        if (model.id !in broken) for ((fact, value) in there) if (value == null) wrong(MatrixIssue.FACT, null, "no ${fact.key}")
        // The UUID of an ext4 image follows from nothing in the tables, so it stands there as it is. Any other one has the text that it is made of.
        profile.capabilities.fs.let { fs -> if (model.uuid != null && model.ext4 != (fs == "ext4")) wrong(MatrixIssue.FACT, LayerFact.UUID.key, "the uuid of an image with $fs is ${if (model.ext4) "a text without a word" else "a text with words"}") }
        // What the registry says too, and what a model that is like another one forgets to say anew.
        if (profile.recipe != model.recipe) wrong(MatrixIssue.FACT, LayerFact.RECIPE.key, "the recipe is ${model.recipe}, and the registry has ${profile.recipe}")
        // The programs of a base have to be those of the vendor. On a kernel with userfaultfd Android 14 uses that collector whatever a property says, and throws away boot classes that are compiled for
        // the other one: it compiles all of them again before anything else starts, after each update and on each empty /data.
        val base = model.base
        profile.capabilities.abi.system.let { abi -> if (abi != base.abi) wrong(MatrixIssue.ABI, LayerFact.BASE.key, "the vendor has $abi programs, and the base ${base.name} those of ${base.abi}") }
        if (model.uffd == null) { if (model.id !in broken) wrong(MatrixIssue.FACT, null, "no ${LayerFact.UFFD.key}") }
        else if (model.uffd != LayerModel.UNREAD && (model.uffd == "yes") != base.uffd) wrong(MatrixIssue.KERNEL, LayerFact.BASE.key, "${LayerFact.UFFD.key} of the stock kernel is ${model.uffd}, and the boot classes of the base ${base.name} are compiled for the other garbage collector")
        model.words[LayerTerm.MODEL.table]?.let { name -> (LayerFact.WORD + LayerTerm.MODEL.table).let { key -> if (name != model.id.uppercase()) wrong(MatrixIssue.FACT, key, "$key is $name") } }
        // A word that holds other words has to come to an end. Those of the records have their value later.
        for ((name, text) in model.words) (LayerFact.WORD + name).let { key ->
            try {
                layerNames(model.expand(text, null)).firstOrNull { LayerTerm.open.none { term -> term.table == it } }?.let { wrong(MatrixIssue.WORD, key, "$key has {$it}, which has no value") }
            } catch (refused: LayerRefused) { wrong(MatrixIssue.WORD, key, "$key ${refused.where}") }
        }
    }

    private fun pair(row: Declaration, plan: LayerPlan): MatrixPair? {
        val id = plan.model.id
        val layout = try { layouts(row) } catch (refused: RuntimeException) {
            report.add(MatrixProblem(MatrixIssue.APPS, id, row.stock, null, null, "${refused.message}"))
            return null
        } ?: return null.also { unasked += "${row.pair}: whether its packages fit the rows" }
        return if (id in broken) null else MatrixPair(row, plan, layout)
    }

    /** Whatever no model uses. Only asked of tables that can be read, because a lost row or model uses nothing. */
    private fun audit() {
        if (gone.isNotEmpty() || unasked.any { "/" in it }) { unasked += "what no model uses"; return }
        MatrixCopy.asked({ refused ->
            val words = refused.where.split(' ')
            when {
                refused.issue != LayerIssue.UNUSED -> { if (broken.isEmpty()) say(refused, null, refused.where.takeIf { refused.issue == LayerIssue.FILE }, null) else unasked += "what no model uses"; false }
                " is no known table" in refused.where -> { report.add(refused, null, null, "layer/${words[0]}" to null); copy.delete(words[0]); true }
                words[0] == LayerTables.DUTIES || words[0] == LayerTables.LEFT -> copy.line(words[0], words[2].removeSuffix(":").toInt())!!.let { line -> say(refused, null, words[0], line.number); copy.drop(words[0]) { it === line } > 0 }
                words[0] == BASES -> copy.lines(words[0]).first { it.cells[0] == words[1].removeSuffix(":") }.let { line -> say(refused, null, words[0], line.number); copy.drop(words[0]) { it === line } > 0 }
                // The word of one model, or a flag of whichever has it.
                words[0] == MODELS || words[0] == LayerFact.FLAG.key -> copy.lines(MODELS).filter { if (words[0] == MODELS) it.cells[0] == words[2] && it.cells[1] == words[1] else it.cells[1] == words[0] && it.cells.getOrNull(2) == words[1] }.let { own -> say(refused, own.singleOrNull()?.cells?.get(0), MODELS, own.first().number); copy.drop(MODELS) { it in own } > 0 }
                else -> copy.names.firstOrNull { it == "recipes/${words[0]}" || it == "parts/${words[0]}" }?.let { taken(copy, refused, it, null) } ?: false.also { say(refused, null, null, null) }
            }
        }) { LayerTables.load(copy.directory, files).audit() }
    }

    private companion object {
        const val MODELS = "models.tsv"
        const val BASES = "bases.tsv"
        /** Two lines before the first row of a model. */ const val HEAD = 2
        val WHERE = Regex("(\\S+\\.tsv) line ([0-9]+)(?:[ :].*)?")
        /** What is wrong with one line and says nothing about the lines around it. */
        val single = setOf(LayerIssue.VALUE, LayerIssue.CELLS, LayerIssue.WORD, LayerIssue.INPUT_UNKNOWN, LayerIssue.DUPLICATE, LayerIssue.TYPE_UNUSED, LayerIssue.UNUSED, LayerIssue.TEXT, LayerIssue.ROWS)
    }
}

/** The check of a [module], with [whole] also what only all of its real tables together can answer. Null after a problem, and all of them are in the log. */
internal fun matrixCheck(module: Path, packages: Path, scratch: Path, whole: Boolean = false, say: (MatrixReport) -> Unit = {}): List<MatrixPair>? {
    val registry = MatrixRegistry(module, packages)
    val check = MatrixCheck(module.resolve("layer"), scratch, registry.declared, registry::layout, registry.report)
    val pairs = if (registry.declared.isEmpty()) emptyList<MatrixPair>().also { registry.unasked += "layer/ and everything else" } else check.run()
    val waiting = registry.packages?.let { matrixCodes(module, it, it.pairs.size == registry.open.size, registry.report) }.orEmpty()
    val plans = pairs.map { it.plan }.distinctBy { it.model.id }
    val complete = check.unasked.isEmpty() && plans.map { it.model.id }.toSet() == registry.open.map { it.profile.id }.toSet()
    if (whole && complete) matrixModule(module, scratch, checkNotNull(registry.registry), plans, registry.report)
    else if (whole) check.unasked += "whether all tables together fit the registry and the code, because a plan is missing"
    for (text in registry.unasked + check.unasked) println("MATRIX CHECK not asked: $text")
    for (text in waiting) println("MATRIX CHECK waits for the owner, and no release goes out before: $text")
    say(registry.report)
    try {
        println(registry.report.answer("MATRIX CHECK pairs=${pairs.size} models=${pairs.map { it.plan.model.id }.distinct().size} rows=${pairs.distinctBy { it.plan.model.id }.sumOf { it.plan.rows.size }} editors=${pairs.flatMap { all -> all.plan.rows.mapNotNull { it.editor } }.distinct().size}. No base, no image"))
    } catch (refused: IllegalStateException) {
        System.err.println(refused.message)
        return null
    }
    return pairs
}

/** Arguments: the module, or a copy of its declared files, the table of the packages that assembleApps leaves, and a scratch directory. */
fun main(args: Array<String>) {
    require(args.size == 3) { "BLOCKED: module, packages.tsv and scratch directory required" }
    val pairs = matrixCheck(Path.of(args[0]), Path.of(args[1]), Files.createDirectories(Path.of(args[2])), whole = true) ?: exitProcess(1)
    // Whoever asked for this check wants to know which pairs the registry had that day.
    pairs.map { it.pair.pair }.let { GateReceipt.asked()?.write(it, it) }
}
