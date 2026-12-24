// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.receiptbind

import java.nio.charset.CharacterCodingException
import org.lumen.imageplan.Planner
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.inputreceipt.ConfirmedInput
import org.lumen.imageplan.inputreceipt.InputReceipt
import org.lumen.imageplan.inputreceipt.InputSubject
import org.lumen.imageplan.inputreceipt.InputUse
import org.lumen.imageplan.inputreceipt.PresentedInput
import org.lumen.imageplan.inputreceipt.RefusedInput
import org.lumen.imageplan.inputreceipt.SourceInput
import org.lumen.imageplan.treebind.TreeBind
import org.lumen.imageplan.treebind.TreeBindBound
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindInput
import org.lumen.imageplan.treebind.TreeBindIssue
import org.lumen.imageplan.treebind.TreeBindIssue.*
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindPart
import org.lumen.imageplan.treebind.TreeBindPart.*
import org.lumen.imageplan.treebind.TreeBindRejected
import org.lumen.imageplan.treebind.TreeBindReview
import org.lumen.imageplan.treebind.TreeBindRootReview

/** The receipt did not confirm the input. A register or description of another image is a [TreeBindRejected]. */
internal class ReceiptBindRefused(val refusal: RefusedInput) : IllegalStateException(
    "receipt bind: " + refusal.issues.joinToString { "${it.problem} ${it.part}" } +
        refusal.proof?.let { " ${it.status} ${it.reason}" }.orEmpty())

/** Issued only by [ReceiptBind.bind]: both checks passed for one image and one inventory. Not permission to package. */
internal sealed interface ReceiptBindBound {
    val input: ConfirmedInput
    val tree: TreeBindBound
}

private class Bound(override val input: ConfirmedInput, override val tree: TreeBindBound) : ReceiptBindBound

private fun demand(ok: Boolean, issue: TreeBindIssue, part: TreeBindPart) {
    if (!ok) throw TreeBindRejected(issue, part)
}

/**
 * Starts [TreeBind] only for the image and inventory that [InputReceipt] confirmed. On its own, TreeBind
 * finds a review by the pair, and one pair can have several images; InputReceipt never sees the descriptions.
 *
 * Both checks read the complete base, so everything that names an image is compared with the expected one
 * first. The registers come from an independent source of truth and are taken at their word, as in both checks.
 */
internal class ReceiptBind(
    planner: Planner, private val receipt: InputReceipt,
    bases: Collection<ReviewedSystemBase>, reviews: Collection<TreeBindReview>, roots: Collection<TreeBindRootReview>,
) {
    private val bases = bases.toList()
    private val reviews = reviews.toList()
    private val tree = TreeBind(planner, this.bases, this.reviews, roots)

    /** Take [subject] and [use] from the pinned request, never from [input]. [sources] is what the run consumes. */
    fun bind(subject: InputSubject, use: InputUse, sources: List<SourceInput>?, input: TreeBindInput): ReceiptBindBound {
        val inventory = described(subject, input)
        return when (val result = receipt.verify(subject, use, PresentedInput(input.candidate, sources, inventory))) {
            is RefusedInput -> throw ReceiptBindRefused(result)
            is ConfirmedInput -> Bound(result, tree.bind(subject.model, subject.stock, input))
        }
    }

    /** What [bind] and TreeBind ask of the descriptions alone. Nothing is confirmed by it, and the base is not opened. */
    fun describe(subject: InputSubject, input: TreeBindInput) {
        described(subject, input)
        tree.describe(subject.model, subject.stock, input)
    }

    /** The digest of the inventory, which is the reviewed one. */
    private fun described(subject: InputSubject, input: TreeBindInput): String {
        val rows = reviews.filter { it.key.model == subject.model && it.key.stock == subject.stock }
        val review = rows.singleOrNull() ?: throw TreeBindRejected(if (rows.isEmpty()) NO_REVIEW else AMBIGUOUS_REVIEW, REVIEW)
        same(subject, REVIEW, review.key, review.key.binding)
        same(subject, INVENTORY, input.inventory.key, input.inventory.body.binding)
        same(subject, DELTA, input.delta.key, input.delta.body.binding)
        same(subject, POLICY, input.policy.key, input.policy.body.binding)
        val base = ReviewedSystemBase(subject.model, subject.stock, subject.sourceId, subject.imageSha256)
        demand(bases.filter { it.copy(sha256 = base.sha256) == base } == listOf(base), BASE_SHA, BASE)
        // Computed, not claimed. TreeBind compares its own copy of the rows with the same review again,
        // so what it binds is what the receipt confirmed, even if the caller changes a list in between.
        val inventory = try { TreeBindDigest.inventory(input.inventory) } catch (_: CharacterCodingException) { null }
        demand(inventory == review.inventorySha256, CONTENT, INVENTORY)
        return review.inventorySha256
    }

    private fun same(want: InputSubject, part: TreeBindPart, key: TreeBindKey, body: Binding) {
        demand(key.model == want.model && key.stock == want.stock, PAIR, part)
        demand(key.sourceId == want.sourceId, SOURCE, part)
        demand(listOf(key.binding, body).all { it.baseArtifactSha256 == want.imageSha256 }, BASE_SHA, part)
    }
}
