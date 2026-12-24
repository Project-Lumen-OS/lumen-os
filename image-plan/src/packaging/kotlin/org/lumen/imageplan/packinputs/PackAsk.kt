// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import org.lumen.imageplan.systemlayer.LayerChange
import org.lumen.tracks.ext4reader.BaseTree

/** What a pair has answered. [covered] is null for a process behind the stage, and [layer] are the rows of stage.tsv about the system layer. */
internal class PackAnswers<T : Any>(val inputs: PackInputs, val covered: PackCovered?, val delivered: T, val ground: PackGround, val layer: List<List<String>>)

/**
 * Every question about one pair, in one order for the stage, for the processes behind it and for the check of the whole matrix. A question
 * that is added here is asked by all of them, and none of them has a list of its own. What only a release is asked is in [PackRelease].
 * [first] says whether the list of the build and the census of the image are compared with the records too: the stage does, and the processes behind it need
 * not again. [deliver] makes the tree or audits it, and the check of the matrix has none. [refused] gets what is wrong.
 * A build ends there. Whoever goes on hears every other question that does not rest on the refused one, and gets no answers. [skipped] gets the
 * questions that nobody asked because of it.
 */
internal fun <T : Any> PackSources.ask(first: Boolean, refused: (Exception) -> Unit = { throw it }, skipped: (String) -> Unit = {}, deliver: (PackInputs, LayerChange) -> T): PackAnswers<T>? {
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
    question { inputs.route(places.image).let { (route, request) -> route.describe(request) } }
    val delivered = question { deliver(inputs, change) }
    val ground = question { inputs.ground() }
    val rows = question { layer.summary(change) }
    return if (sound) PackAnswers(inputs, covered, checkNotNull(delivered), checkNotNull(ground), checkNotNull(rows)) else null
}
