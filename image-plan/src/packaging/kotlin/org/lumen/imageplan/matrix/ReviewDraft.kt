// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.imageanswers.ImageFiles
import org.lumen.imageplan.packinputs.PackOrder
import org.lumen.imageplan.packinputs.PackReview
import org.lumen.imageplan.packinputs.PackReviewDraft
import org.lumen.imageplan.packinputs.PackReviews
import org.lumen.imageplan.packinputs.PackShared
import org.lumen.imageplan.packinputs.PackSources
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerTools

/**
 * What a person looks at before the images of [models] are reviewed, in the new directory [out]: reviews.tsv as the module would have it, and for each model <model>/delta.tsv with every
 * path that differs from the base and <model>/differences.tsv with those that are otherwise than the row that is there now. Nothing is written into the module.
 * That everything else about the models is right is asked by [matrixStage]. [read] makes sure that the tree of a base is there. What is refused is said as matrixStage says it, and then the
 * answer is false. The other models have their drafts all the same.
 */
internal fun reviewDraft(module: Path, order: PackOrder, out: Path, models: String, tools: LayerTools = LayerTools.Real, read: ((LayerGround) -> Unit)? = null): Boolean {
    Files.createDirectory(out)
    val report = MatrixReport(emptyList())
    val drafts = mutableMapOf<String, PackReview>()
    try {
        val shared = PackShared(module, order)
        val open = shared.planner.registry.planned().map { it.id }
        for ((base, own) in (if (models == "all") open else models.split(',').distinct()).groupBy { shared.model(it).base }) {
            if (read == null) shared.tree(base) else read(base)
            for (model in own) try {
                val draft = PackReviewDraft.of(PackSources(module, order, model, tools, shared))
                val place = Files.createDirectory(out.resolve(model))
                Files.writeString(place.resolve("delta.tsv"), draft.delta)
                Files.write(place.resolve(ImageFiles.DIFFERENCES), draft.difference.rows)
                drafts[model] = draft.review
                println("REVIEW DRAFT $model ${draft.delta.lines().size - 2} paths differ from the base. ${draft.difference.text}")
            } catch (failure: Exception) {
                report.add(failure, model)
            }
        }
        Files.writeString(out.resolve(PackReviews.TABLE), PackReviews.text(module, drafts))
    } catch (failure: Exception) {
        report.add(failure, null)
    }
    try { println(report.answer("REVIEW DRAFT models=${drafts.size}. Nobody has reviewed them: look at the tables of each model, then copy ${PackReviews.TABLE} to image-plan")) } catch (refused: IllegalStateException) {
        System.err.println("${refused.message}\nA draft ends with the first problem of its model. matrixStage with the same models names the other ones too")
        return false
    }
    return true
}

/** Arguments: the module, the order, a new directory and the models with commas or "all". */
fun main(args: Array<String>) {
    require(args.size == 4) { "BLOCKED: module, order, a new directory and models required" }
    val module = Path.of(args[0])
    if (!reviewDraft(module, PackOrder.read(module, Path.of(args[1])), Path.of(args[2]), args[3])) exitProcess(1)
}
