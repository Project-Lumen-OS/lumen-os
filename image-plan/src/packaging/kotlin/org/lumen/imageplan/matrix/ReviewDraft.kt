// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.packinputs.PackOrder
import org.lumen.imageplan.packinputs.PackReview
import org.lumen.imageplan.packinputs.PackReviewDraft
import org.lumen.imageplan.packinputs.PackReviews
import org.lumen.imageplan.packinputs.PackShared
import org.lumen.imageplan.packinputs.PackSources
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerTools

/**
 * What a person looks at before the images of [pairs] are reviewed, in the new directory [out]: reviews.tsv as the module would have it, and for each pair <pair>/delta.tsv with every
 * path that differs from the base and <pair>/differences.tsv with those that are otherwise than the row that is there now. Nothing is written into the module.
 * That everything else about the pairs is right is asked by [matrixStage]. [read] makes sure that the tree of a base is there. What is refused is said as matrixStage says it, and then the
 * answer is false. The other pairs have their drafts all the same.
 */
internal fun reviewDraft(module: Path, order: PackOrder, out: Path, pairs: String, tools: LayerTools = LayerTools.Real, read: ((LayerGround) -> Unit)? = null): Boolean {
    Files.createDirectory(out)
    val report = MatrixReport(emptyList())
    val drafts = mutableMapOf<String, PackReview>()
    try {
        val shared = PackShared(module, order)
        val open = shared.registry.planner.registry.planned().map { it.pair }
        for ((base, own) in (if (pairs == "all") open else pairs.split(',').distinct()).groupBy { shared.model(it.substringBefore('-')).base }) {
            if (read == null) shared.tree(base) else read(base)
            for (pair in own) try {
                val draft = PackReviewDraft.of(PackSources(module, order, pair, tools, shared))
                val place = Files.createDirectory(out.resolve(pair))
                Files.writeString(place.resolve("delta.tsv"), draft.delta)
                Files.write(place.resolve("differences.tsv"), draft.difference.rows)
                drafts[pair] = draft.review
                println("REVIEW DRAFT $pair ${draft.delta.lines().size - 2} paths differ from the base. ${draft.difference.text}")
            } catch (failure: Exception) {
                report.add(failure, pair.substringBefore('-'), pair.substringAfter('-'))
            }
        }
        Files.writeString(out.resolve(PackReviews.TABLE), PackReviews.text(module, drafts))
    } catch (failure: Exception) {
        report.add(failure, null, null)
    }
    try { println(report.answer("REVIEW DRAFT pairs=${drafts.size}. Nobody has reviewed them: look at the tables of each pair, then copy ${PackReviews.TABLE} to image-plan")) } catch (refused: IllegalStateException) {
        System.err.println("${refused.message}\nA draft ends with the first problem of its pair. matrixStage with the same pairs names the other ones too")
        return false
    }
    return true
}

/** Arguments: the module, the order, a new directory and the pairs with commas or "all". */
fun main(args: Array<String>) {
    require(args.size == 4) { "BLOCKED: module, order, a new directory and pairs required" }
    val module = Path.of(args[0])
    if (!reviewDraft(module, PackOrder.read(module, Path.of(args[1])), Path.of(args[2]), args[3])) exitProcess(1)
}
