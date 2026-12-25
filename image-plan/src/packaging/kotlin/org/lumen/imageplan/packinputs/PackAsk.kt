// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import org.lumen.tracks.ext4reader.BaseTree

/**
 * What a pair has answered. [inputs] are those of the tree that is packed, and [difference] is about the unsigned one, which is what a person reviews. [covered] is null for a process behind the
 * stage, [layer] are the rows of stage.tsv about the system layer, and [signed] is null for an unsigned tree.
 */
internal class PackAnswers<T : Any>(val inputs: PackInputs, val difference: PackDifference, val signed: PackSigned?, val covered: PackCovered?, val delivered: T, val ground: PackGround, val layer: List<List<String>>)

/**
 * Every question about one pair, in one order for the stage, for the processes behind it and for the check of the whole matrix. A question
 * that is added here is asked by all of them, and none of them has a list of its own. What only a release is asked is in [PackRelease].
 * [first] says whether the list of the build and the census of the image are compared with the records too: the stage does, and the processes behind it need
 * not again. The review, the fixes and the published codes are asked about the unsigned tree. Only then the signed files take their places, if there are any, and [deliver] makes the
 * tree with them or audits it. The check of the matrix has none. [refused] gets what is wrong.
 * A build ends there. Whoever goes on hears every other question that does not rest on the refused one, and gets no answers. [skipped] gets the
 * questions that nobody asked because of it.
 */
internal fun <T : Any> PackSources.ask(first: Boolean, refused: (Exception) -> Unit = { throw it }, skipped: (String) -> Unit = {}, deliver: (PackDelivery) -> T): PackAnswers<T>? {
    var sound = true
    fun <T> question(ask: () -> T): T? = try { ask() } catch (failure: Exception) { sound = false; refused(failure); null }
    val documented = question { inputs() } ?: return null.also { skipped("its documents, its layer and its review") }
    question { documented.requireDocuments() } // from here on the origin is a build stage, or a restored one that a decision accepts
    question { requirePackages() }
    val covered = if (first) question { records.base.covered(places.list) } else null
    if (first) question { PackStage.census(places.tree.resolve(BaseTree.CENSUS_NAME), records) }
    val (inputs, change) = question { complete() } ?: return null.also { skipped("its review and the attributes of its new directories") }
    release?.let { asked ->
        question { asked.requireFixes(layer.plan, records.root.prefix, inputs.final) }
        question { asked.requireReview(inputs.difference) }
    }
    val packed = question { delivery(inputs, change) } ?: return null.also { skipped("its signed files in the tree") }
    question { packed.inputs.route(places.image).let { (route, request) -> route.describe(request) } }
    val delivered = question { deliver(packed) }
    val ground = question { packed.inputs.ground() }
    val rows = question { layer.summary(change) }
    return if (sound) PackAnswers(packed.inputs, inputs.difference, packed.signed, covered, checkNotNull(delivered), checkNotNull(ground), checkNotNull(rows)) else null
}
