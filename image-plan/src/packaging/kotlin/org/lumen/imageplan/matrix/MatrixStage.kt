// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentSkipListSet
import java.util.concurrent.Executors
import kotlin.system.exitProcess
import org.lumen.imageplan.AppBundle
import org.lumen.imageplan.Declaration
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest
import org.lumen.imageplan.packinputs.PackDifference
import org.lumen.imageplan.packinputs.PackInputs
import org.lumen.imageplan.packinputs.PackOrder
import org.lumen.imageplan.packinputs.PackShared
import org.lumen.imageplan.packinputs.PackSources
import org.lumen.imageplan.packinputs.ask
import org.lumen.imageplan.paxexport.PaxExport
import org.lumen.imageplan.systemlayer.LayerContract
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerIssue
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerTools
import org.lumen.tracks.ext4reader.BaseTree
import paxstream.PaxStreamDocuments

/**
 * The finished tree of one pair, which nobody wrote. [inventory] and [declarations] are the SHA-256 of the two documents with
 * every path, content, owner, mode, label and capability. The rows "document" of a real stage.tsv have the same ones.
 */
internal class MatrixTree(val pair: String, val base: String, val nodes: Int, val inventory: String, val declarations: String, val difference: PackDifference, val ms: Long)

/**
 * The work of the stage for many pairs at once, without a delivery: every record is read and compared, the layer is worked out on
 * the files of the base, and the questions about the finished tree are asked. Each base is read once for all of its pairs. What is
 * wrong goes into [report], and the other pairs go on. Nothing here is an image, and no answer is a permission to make one.
 */
internal class MatrixStage(private val module: Path, private val order: PackOrder, private val registry: MatrixRegistry, private val shared: PackShared, private val tools: LayerTools = LayerTools.Real) {
    private val report = registry.report
    private val tables = shared.tables
    private val skipped = ConcurrentSkipListSet<String>()

    /** [workers] is how many pairs are in the memory at a time. [read] makes sure that the tree of a base is there. */
    fun run(pairs: List<Declaration>, workers: Int, read: (LayerGround) -> Unit = ::base): List<MatrixTree> {
        val assigned = registry.packages ?: return emptyList<MatrixTree>().also { registry.unasked += "every tree" }
        val ready = pairs.filter { row ->
            val known = row.profile.id in tables.models
            if (!known) report.add(MatrixProblem(MatrixIssue.NO_TABLES, row.profile.id, null, "layer/models.tsv", null, "no recipe of its system layer"))
            else if (row.pair !in assigned.pairs) registry.unasked += "${row.pair}: its tree, because its packages are not known"
            known && row.pair in assigned.pairs
        }
        val pool = Executors.newFixedThreadPool(workers)
        try {
            val bases = ready.map { tables.models.getValue(it.profile.id).base }.distinct().associateWith { base ->
                CompletableFuture.supplyAsync({ asked(null, null) { read(base) } != null }, pool)
            }
            return ready.map { row ->
                val base = tables.models.getValue(row.profile.id).base
                bases.getValue(base).thenApplyAsync({ there -> if (there) asked(row.profile.id, row.stock) { stage(row, base) } else null }, pool)
            }.mapNotNull { it.join() }
        } finally {
            registry.unasked += skipped
            pool.shutdownNow()
        }
    }

    private fun <T> asked(model: String?, stock: String?, block: () -> T): T? = try { block() } catch (failure: Exception) { report.add(failure, model, stock); null }

    /** The tree and the census of one base. A file of it is compared with its record again whenever a row uses it. */
    private fun base(base: LayerGround) = shared.tree(base)

    private fun stage(row: Declaration, base: LayerGround): MatrixTree? {
        val start = System.nanoTime()
        val plan = tables.plan(row.profile.id)
        val sources = PackSources(module, order, row.pair, tools, shared)
        val below = sources.records.root.prefix + "/"
        val wrong = LayerContract.problems(plan, sources.records.nodes.map { it.path }.filter { it.startsWith(below) }.map { it.substring(below.length) }.toSet())
        for (one in wrong) (plan.rows.firstOrNull { it.where == one.where }?.place ?: (null to null)).let { (table, line) ->
            report.add(MatrixProblem(LayerIssue.CONTRACT, row.profile.id, row.stock, table, line, if (table != null) one.what else "$one"))
        }
        if (wrong.isNotEmpty()) return null.also { skipped += "${row.pair}: its documents, its layer and its review" }
        val answers = sources.ask(first = true, refused = { failure ->
            if (failure is LayerRefused) others(row, sources, failure) else report.add(failure, row.profile.id, row.stock)
        }, skipped = { skipped += "${row.pair}: $it" }) { }
        return answers?.let { tree(row.pair, base.name, it.inputs, it.difference, (System.nanoTime() - start) / 1_000_000) }
    }

    /**
     * The layer stops at the first refusal. A row that only asks leaves the tree as it is, so the work goes on without it, and the next
     * one is named too. What comes behind a refused change is not asked: it would speak about another tree.
     */
    private fun others(pair: Declaration, sources: PackSources, first: LayerRefused) {
        val layer = try { sources.layer } catch (_: LayerRefused) { return unread(pair, first) }
        var plan = layer.plan
        var next: LayerRefused? = first
        while (true) {
            val refused = next ?: return
            val row = plan.rows.singleOrNull(refused::names)
            report.add(refused, pair.profile.id, pair.stock, row?.place ?: (null to null))
            if (row == null || row.operation.changes) return
            plan = plan.with(plan.rows - row)
            next = try { layer.change(sources.placed, sources.places.tree.resolve(BaseTree.TREE_NAME), plan); null } catch (another: LayerRefused) { another }
        }
    }

    /** The layer could not even be read, because of [refused]. If a file is not there, each of them is named with the first row that wants it. */
    private fun unread(pair: Declaration, refused: LayerRefused) {
        val plan = tables.plan(pair.profile.id)
        val lacks = plan.inputs.values.sortedBy { it.file }.mapNotNull { input -> order.files.lacks(input)?.let { input to it } }
        if (refused.issue != LayerIssue.OBJECT_MISSING || lacks.isEmpty()) report.add(refused, pair.profile.id, pair.stock)
        else for ((input, why) in lacks) plan.rows.first { input in it.inputs }.place.let { (table, line) -> report.add(MatrixProblem(LayerIssue.OBJECT_MISSING, pair.profile.id, pair.stock, table, line, why)) }
    }

    private fun tree(pair: String, base: String, inputs: PackInputs, difference: PackDifference, ms: Long): MatrixTree {
        val (inventory, declarations) = PaxExport.documents(inputs.evidence, ImageMetadataWriter.Declarations(inputs.evidence.binding, inputs.final.map { ImageMetadataWriter.Declaration(it.key, it.value.attributes) }),
            inputs.final.mapNotNull { (path, node) -> (node.payload as? Payload.Regular)?.let { path to it.sha256 } }.toMap(),
            inputs.final.mapNotNull { (path, node) -> (node.payload as? Payload.Symlink)?.let { path to it.target } }.toMap())
        return MatrixTree(pair, base, inputs.final.size, digest(PaxStreamDocuments.encode(inventory)), digest(PaxStreamDocuments.encode(declarations)), difference, ms)
    }
}

/**
 * The trees of [pairs], with commas or "all" for the whole registry. True if nothing is wrong. trees.tsv in the new directory [out] has the pairs that are accepted and no other one, and
 * whether each of them is as reviews.tsv has it. problems.tsv is there after every outcome, so that a job can always show it. [skipped] gets what nobody asked. The trees of the bases that
 * are not there yet are read into the place that the order names.
 */
internal fun matrixStage(module: Path, order: PackOrder, out: Path, workers: Int, pairs: String, tools: LayerTools = LayerTools.Real, skipped: (String) -> Unit = { println("MATRIX STAGE not asked: $it") }, read: ((LayerGround) -> Unit)? = null): Boolean {
    val start = System.nanoTime()
    Files.createDirectory(out)
    val registry = MatrixRegistry(module, order.packages.resolve(AppBundle.INDEX))
    val report = registry.report
    var asked = 0
    val trees = try {
        val names = if (pairs == "all") registry.open.map { it.pair } else pairs.split(',')
        for (name in names - registry.open.map { it.pair }.toSet()) report.add(MatrixProblem(MatrixIssue.NOT_DECLARED, null, null, null, null, "$name is no pair of the registry that can be built"))
        val own = registry.open.filter { it.pair in names }.also { asked = it.size }
        val known = registry.known ?: throw IllegalStateException("no pair is known to every table")
        MatrixStage(module, order, registry, PackShared(module, order, known, assignment = registry.packages), tools).run { if (read == null) run(own, workers) else run(own, workers, read) }
    } catch (failure: Exception) {
        report.add(failure, null, null)
        emptyList()
    }
    Files.writeString(out.resolve("trees.tsv"), "pair\tbase\tnodes\tinventory\tdeclarations\treview\tms\n" + trees.joinToString("") { "${it.pair}\t${it.base}\t${it.nodes}\t${it.inventory}\t${it.declarations}\t${it.difference.text}\t${it.ms}\n" })
    Files.write(out.resolve("problems.tsv"), listOf("issue\tpairs\ttable\tline\twhat") + report.rows())
    registry.unasked.forEach(skipped)
    println("MATRIX STAGE pairs=$asked trees=${trees.size} reviewed=${trees.count { it.difference.same }} problems=${report.rows().size} ms=${(System.nanoTime() - start) / 1_000_000}")
    try { println(report.answer("MATRIX STAGE every tree is worked out and every question answered. No image")) } catch (refused: IllegalStateException) {
        System.err.println(refused.message)
        return false
    }
    return true
}

/** Arguments: the module, the order, a new directory, the number of workers, and the pairs with commas or "all". */
fun main(args: Array<String>) {
    require(args.size == 5) { "BLOCKED: module, order, a new directory, workers and pairs required" }
    val module = Path.of(args[0])
    if (!matrixStage(module, PackOrder.read(module, Path.of(args[1])), Path.of(args[2]), args[3].toInt(), args[4])) exitProcess(1)
}
