// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

/**
 * What a person needs to review the image of one pair: [review] is its row of reviews.tsv as these inputs give it, [delta] every path that differs from the base, which is what the
 * digests stand for, and [difference] what is otherwise than the row that is there now.
 * A draft is no review. No check reads it.
 */
internal class PackReviewDraft private constructor(val review: PackReview, val delta: String, val difference: PackDifference) {
    companion object {
        fun of(sources: PackSources): PackReviewDraft {
            val (inputs, _) = sources.complete()
            return PackReviewDraft(inputs.draft, delta(inputs), inputs.difference)
        }

        /** Every path that differs from the base. It names neither the stock nor the version, so all images of one model with the same files have the same one. */
        fun delta(inputs: PackInputs): String {
            val edits = inputs.edits.sortedBy { it.path }.map { listOf(it.path.ifEmpty { "." }, PackReview.text(it.before), PackReview.text(it.after)) }
            return (listOf(listOf("path", "in the base", "in the image")) + edits).joinToString("") { it.joinToString("\t", postfix = "\n") }
        }
    }
}
