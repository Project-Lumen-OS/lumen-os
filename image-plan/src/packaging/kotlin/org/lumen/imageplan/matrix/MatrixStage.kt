// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentSkipListSet
import java.util.concurrent.Executors
import kotlin.system.exitProcess
import org.lumen.imageplan.AppBundle
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.Profile
import org.lumen.imageplan.digest
import org.lumen.imageplan.ext4reader.BaseTree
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
import paxstream.PaxStreamDocuments

/**
 * The finished tree of one model, which nobody wrote. [inventory] and [declarations] are the SHA-256 of the two documents with
 * every path, content, owner, mode, label and capability. The rows "document" of a real stage.tsv have the same ones.
 */
internal class MatrixTree(val model: String, val base: String, val nodes: Int, val inventory: String, val declarations: String, val difference: PackDifference, val ms: Long)

/**
 * The work of the stage for many models at once, without a delivery: every record is read and compared, the layer is worked out on
 * the files of the base, and the questions about the finished tree are asked. Each base is read once for all of its models. What is
 * wrong goes into [report], and the other models go on. Nothing here is an image, and no answer is a permission to make one.
 */
internal class MatrixStage(private val module: Path, private val order: PackOrder, private val registry: MatrixRegistry, private val shared: PackShared, private val tools: LayerTools = LayerTools.Real) {
    private val report = registry.report
    private val tables = shared.tables
    private val skipped = ConcurrentSkipListSet<String>()

    /** [workers] is how many models are in the memory at a time. [read] makes sure that the tree of a base is there. */
    fun run(models: List<Profile>, workers: Int, read: (LayerGround) -> Unit = ::base): List<MatrixTree> {
        val assigned = registry.packages ?: return emptyList<MatrixTree>().also { registry.unasked += "every tree" }
        val ready = models.filter { model ->
            val known = model.id in tables.models
            if (!known) report.add(MatrixProblem(MatrixIssue.NO_TABLES, model.id, null, "layer/models.tsv", null, "no recipe of its system layer"))
            else if (model.id !in assigned.models) registry.unasked += "${model.id}: its tree, because its packages are not known"
            known && model.id in assigned.models
        }
        val pool = Executors.newFixedThreadPool(workers)
        try {
            val bases = ready.map { tables.models.getValue(it.id).base }.distinct().associateWith { base ->
                CompletableFuture.supplyAsync({ asked(null) { read(base) } != null }, pool)
            }
            return ready.map { model ->
                val base = tables.models.getValue(model.id).base
                bases.getValue(base).thenApplyAsync({ there -> if (there) asked(model.id) { stage(model.id, base) } else null }, pool)
            }.mapNotNull { it.join() }
        } finally {
            registry.unasked += skipped
            pool.shutdownNow()
        }
    }

    private fun <T> asked(model: String?, block: () -> T): T? = try { block() } catch (failure: Exception) { report.add(failure, model); null }

    /** The tree and the census of one base. A file of it is compared with its record again whenever a row uses it. */
    private fun base(base: LayerGround) = shared.tree(base)

    private fun stage(model: String, base: LayerGround): MatrixTree? {
        val start = System.nanoTime()
        val plan = tables.plan(model)
        val sources = PackSources(module, order, model, tools, shared)
        val below = sources.records.root.prefix + "/"
        val wrong = LayerContract.problems(plan, sources.records.nodes.map { it.path }.filter { it.startsWith(below) }.map { it.substring(below.length) }.toSet())
        for (one in wrong) (plan.rows.firstOrNull { it.where == one.where }?.place ?: (null to null)).let { (table, line) ->
            report.add(MatrixProblem(LayerIssue.CONTRACT, model, null, table, line, if (table != null) one.what else "$one"))
        }
        if (wrong.isNotEmpty()) return null.also { skipped += "$model: its documents, its layer and its review" }
        val answers = sources.ask(first = true, refused = { failure ->
            if (failure is LayerRefused) others(model, sources, failure) else report.add(failure, model)
        }, skipped = { skipped += "$model: $it" }) { }
        return answers?.let { tree(model, base.name, it.inputs, it.difference, (System.nanoTime() - start) / 1_000_000) }
    }

    /**
     * The layer stops at the first refusal. A row that only asks leaves the tree as it is, so the work goes on without it, and the next
     * one is named too. What comes behind a refused change is not asked: it would speak about another tree.
     */
    private fun others(model: String, sources: PackSources, first: LayerRefused) {
        val layer = try { sources.layer } catch (_: LayerRefused) { return unread(model, first) }
        var plan = layer.plan
        var next: LayerRefused? = first
        while (true) {
            val refused = next ?: return
            val row = plan.rows.singleOrNull(refused::names)
            report.add(refused, model, row?.place ?: (null to null))
            if (row == null || row.operation.changes) return
            plan = plan.with(plan.rows - row)
            next = try { layer.change(sources.placed, sources.places.tree.resolve(BaseTree.TREE_NAME), plan); null } catch (another: LayerRefused) { another }
        }
    }

    /** The layer could not even be read, because of [refused]. If a file is not there, each of them is named with the first row that wants it. */
    private fun unread(model: String, refused: LayerRefused) {
        val plan = tables.plan(model)
        val lacks = plan.inputs.values.sortedBy { it.file }.mapNotNull { input -> order.files.lacks(input)?.let { input to it } }
        if (refused.issue != LayerIssue.OBJECT_MISSING || lacks.isEmpty()) report.add(refused, model)
        else for ((input, why) in lacks) plan.rows.first { input in it.inputs }.place.let { (table, line) -> report.add(MatrixProblem(LayerIssue.OBJECT_MISSING, model, null, table, line, why)) }
    }

    private fun tree(model: String, base: String, inputs: PackInputs, difference: PackDifference, ms: Long): MatrixTree {
        val (inventory, declarations) = PaxExport.documents(inputs.evidence, ImageMetadataWriter.Declarations(inputs.evidence.binding, inputs.final.map { ImageMetadataWriter.Declaration(it.key, it.value.attributes) }),
            inputs.final.mapNotNull { (path, node) -> (node.payload as? Payload.Regular)?.let { path to it.sha256 } }.toMap(),
            inputs.final.mapNotNull { (path, node) -> (node.payload as? Payload.Symlink)?.let { path to it.target } }.toMap())
        return MatrixTree(model, base, inputs.final.size, digest(PaxStreamDocuments.encode(inventory)), digest(PaxStreamDocuments.encode(declarations)), difference, ms)
    }
}

/**
 * The trees of [models], with commas or "all" for the whole registry. True if nothing is wrong. trees.tsv in the new directory [out] has the models that are accepted and no other one, and
 * whether each of them is as reviews.tsv has it. problems.tsv is there after every outcome, so that a job can always show it. [skipped] gets what nobody asked. The trees of the bases that
 * are not there yet are read into the place that the order names.
 */
internal fun matrixStage(module: Path, order: PackOrder, out: Path, workers: Int, models: String, tools: LayerTools = LayerTools.Real, skipped: (String) -> Unit = { println("MATRIX STAGE not asked: $it") }, read: ((LayerGround) -> Unit)? = null): Boolean {
    val start = System.nanoTime()
    Files.createDirectory(out)
    val registry = MatrixRegistry(module, order.packages.resolve(AppBundle.INDEX))
    val report = registry.report
    var asked = 0
    val trees = try {
        val names = if (models == "all") registry.open.map { it.id } else models.split(',')
        for (name in names - registry.open.map { it.id }.toSet()) report.add(MatrixProblem(MatrixIssue.NOT_DECLARED, null, null, null, null, "$name is no model of the registry that can be built"))
        val own = registry.open.filter { it.id in names }.also { asked = it.size }
        val known = registry.known ?: throw IllegalStateException("no model is known to every table")
        MatrixStage(module, order, registry, PackShared(module, order, known, assignment = registry.packages), tools).run { if (read == null) run(own, workers) else run(own, workers, read) }
    } catch (failure: Exception) {
        report.add(failure, null)
        emptyList()
    }
    Files.writeString(out.resolve("trees.tsv"), "model\tbase\tnodes\tinventory\tdeclarations\treview\tms\n" + trees.joinToString("") { "${it.model}\t${it.base}\t${it.nodes}\t${it.inventory}\t${it.declarations}\t${it.difference.text}\t${it.ms}\n" })
    Files.write(out.resolve("problems.tsv"), listOf("issue\tmodels\ttable\tline\twhat") + report.rows())
    registry.unasked.forEach(skipped)
    println("MATRIX STAGE models=$asked trees=${trees.size} reviewed=${trees.count { it.difference.same }} problems=${report.rows().size} ms=${(System.nanoTime() - start) / 1_000_000}")
    try { println(report.answer("MATRIX STAGE every tree is worked out and every question answered. No image")) } catch (refused: IllegalStateException) {
        System.err.println(refused.message)
        return false
    }
    return true
}

/** Arguments: the module, the order, a new directory, the number of workers, and the models with commas or "all". */
fun main(args: Array<String>) {
    require(args.size == 5) { "BLOCKED: module, order, a new directory, workers and models required" }
    val module = Path.of(args[0])
    if (!matrixStage(module, PackOrder.read(module, Path.of(args[1])), Path.of(args[2]), args[3].toInt(), args[4])) exitProcess(1)
}
