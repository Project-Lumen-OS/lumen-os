// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.inputreceipt

import java.nio.file.Path
import org.lumen.imageplan.Registry
import org.lumen.imageplan.baseproof.BaseProofResult
import org.lumen.imageplan.baseproof.BaseProofStatus
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.baseproof.SystemBaseProof
import org.lumen.imageplan.digest
import org.lumen.imageplan.inputreceipt.InputReceiptPart.*
import org.lumen.imageplan.inputreceipt.InputReceiptProblem.*

/** The image a document is about. The source ID alone does not tell: two builds of one ID can differ
 * in bytes, and equal bytes can carry two IDs.
 */
data class InputSubject(val model: String, val stock: String, val sourceId: String, val imageSha256: String)

/** One input of a build. [name] is its place in the source set, [revision] a full Git or SHA-256 ID.
 * [location] is where one host kept it. It is never compared.
 */
data class SourceInput(val name: String, val revision: String, val location: Path? = null)

object InputRevision {
    private val name = Regex("[A-Za-z0-9_+@.-]+(?:/[A-Za-z0-9_+@.-]+)*")
    private val exact = Regex("[0-9a-f]{40}|[0-9a-f]{64}")

    /** SHA-256 of the "name, tab, revision, newline" rows sorted by name. Null unless every input is
     * named once, relative to the source set, and pinned exactly: a branch or a short ID can move.
     */
    fun id(inputs: List<SourceInput>): String? {
        val valid = inputs.isNotEmpty() && inputs.distinctBy { it.name }.size == inputs.size && inputs.all { input ->
            name.matches(input.name) && input.name.split('/').none { it == "." || it == ".." } &&
                exact.matches(input.revision) && input.revision.any { it != '0' }
        }
        return if (valid) digest(inputs.sortedBy { it.name }.joinToString("") { "${it.name}\t${it.revision}\n" }) else null
    }
}

/**
 * BUILD_STAGE: the build itself recorded the inventory before it packed the image. RESTORED_STAGE: that record is lost, and the stage was
 * restored from the directory of the same build, with a ground for every node. It is only accepted by a [RestoredBase]. An inventory
 * READ_FROM_IMAGE, a finished one, repeats that image. It says nothing about its source. SELF_BUILD: a build stage too, but of the base that
 * somebody built for himself and not of a recorded one. Whoever takes it has to say so in every answer.
 */
enum class InventoryOrigin { BUILD_STAGE, RESTORED_STAGE, SELF_BUILD, READ_FROM_IMAGE }
enum class InputUse { LOCAL_COMPARISON, PACKAGING }

// Three separate documents. Each one names its image and what it was issued for, so that a document
// moved to another image of the same source ID no longer fits the other two.
data class RevisionRecord(val subject: InputSubject, val inputs: List<SourceInput>)
data class InventoryRecord(
    val subject: InputSubject, val revisionId: String, val sha256: String, val origin: InventoryOrigin,
    /** The one that accepts a restored stage. Every other origin has none. */ val decision: String? = null,
)

/** A decision, made elsewhere, that accepts the restored stage of exactly one image. The record that its build wrote is lost. */
data class RestoredBase(val imageSha256: String, val sourceId: String, val decision: String)

/** Records a decision made elsewhere, by reference. Nothing here creates, extends or infers one. */
data class UseRecord(
    val subject: InputSubject, val revisionId: String, val inventorySha256: String, val use: InputUse, val decision: String,
)

/** What the run is about to consume, unchecked. */
data class PresentedInput(val candidate: Path?, val inputs: List<SourceInput>?, val inventorySha256: String?)

enum class InputReceiptPart { REVISION, INVENTORY, USE, IMAGE }
enum class InputReceiptProblem {
    NOT_RECORDED, NOT_PRESENTED, AMBIGUOUS, MALFORMED, DIFFERENT_REVISION, DIFFERENT_INVENTORY,
    NOT_INDEPENDENT, NOT_ACCEPTED, OTHER_USE, BASE_PROOF,
}
data class InputReceiptIssue(val part: InputReceiptPart, val problem: InputReceiptProblem)

sealed interface InputReceiptResult

/** Issued only by [InputReceipt.verify]. Not permission to install, sign or publish. */
sealed interface ConfirmedInput : InputReceiptResult {
    val subject: InputSubject
    val revisionId: String
    val inventorySha256: String
    /** Never [InventoryOrigin.READ_FROM_IMAGE]. Whoever names this input has to say which one it is. */
    val origin: InventoryOrigin
    val use: InputUse
    val decision: String
}

private data class Confirmed(
    override val subject: InputSubject, override val revisionId: String, override val inventorySha256: String,
    override val origin: InventoryOrigin, override val use: InputUse, override val decision: String,
) : ConfirmedInput

/** Every problem of the documents at once. [proof] is present only if they agreed and the image did not. */
data class RefusedInput(val issues: Set<InputReceiptIssue>, val proof: BaseProofResult? = null) : InputReceiptResult

/**
 * Ties one image to the exact revision it was built from, its inventory and the permission to use it.
 * [SystemBaseProof] compares the bytes; it cannot tell which of two images of one source ID is meant.
 *
 * The records come from an independent source of truth, never from the run or from beside the image.
 * They are taken at their word: records relabelled consistently, all three of them, are not detected.
 * Keep the candidate in private immutable staging until it is consumed.
 */
class InputReceipt(
    private val registry: Registry, revisions: Collection<RevisionRecord>,
    inventories: Collection<InventoryRecord>, uses: Collection<UseRecord>, restored: Collection<RestoredBase> = emptyList(),
) {
    private val restored = restored.toList()
    private val revisions = revisions.map { it.copy(inputs = it.inputs.toList()) }.groupBy { it.subject }
    private val inventories = inventories.groupBy { it.subject }
    private val uses = uses.groupBy { it.subject }

    /** [subject] names the expected image. Take it from the pinned request, not from the candidate. */
    fun verify(subject: InputSubject, use: InputUse, presented: PresentedInput): InputReceiptResult {
        val issues = linkedSetOf<InputReceiptIssue>()
        fun note(part: InputReceiptPart, problem: InputReceiptProblem) { issues += InputReceiptIssue(part, problem) }
        fun <T> only(part: InputReceiptPart, rows: List<T>): T? {
            if (rows.isEmpty()) note(part, NOT_RECORDED) else if (rows.size > 1) note(part, AMBIGUOUS)
            return rows.singleOrNull()
        }
        fun revision(inputs: List<SourceInput>): String? =
            InputRevision.id(inputs).also { if (it == null) note(REVISION, MALFORMED) }

        val revisionId = only(REVISION, revisions[subject].orEmpty())?.let { revision(it.inputs) }
        if (presented.inputs == null) note(REVISION, NOT_PRESENTED) else {
            val actual = revision(presented.inputs)
            if (actual != null && revisionId != null && actual != revisionId) note(REVISION, DIFFERENT_REVISION)
        }

        val inventory = only(INVENTORY, inventories[subject].orEmpty())
        if (inventory != null) {
            if (!sha256.matches(inventory.sha256)) note(INVENTORY, MALFORMED)
            val accepted = restored.filter { it.imageSha256 == subject.imageSha256 }
            when (inventory.origin) {
                // The build record of an accepted image is lost, so a record that calls itself one is something else.
                InventoryOrigin.BUILD_STAGE, InventoryOrigin.SELF_BUILD -> if (accepted.isNotEmpty() || inventory.decision != null) note(INVENTORY, NOT_ACCEPTED)
                InventoryOrigin.RESTORED_STAGE -> if (inventory.decision.isNullOrBlank() ||
                    accepted.singleOrNull() != RestoredBase(subject.imageSha256, subject.sourceId, inventory.decision)) note(INVENTORY, NOT_ACCEPTED)
                InventoryOrigin.READ_FROM_IMAGE -> note(INVENTORY, NOT_INDEPENDENT)
            }
            if (revisionId != null && inventory.revisionId != revisionId) note(INVENTORY, DIFFERENT_REVISION)
        }
        if (presented.inventorySha256 == null) note(INVENTORY, NOT_PRESENTED)
        else if (inventory != null && presented.inventorySha256 != inventory.sha256) note(INVENTORY, DIFFERENT_INVENTORY)

        val granted = uses[subject].orEmpty()
        val permission = if (granted.isEmpty() || granted.any { it.use == use }) only(USE, granted.filter { it.use == use })
            else null.also { note(USE, OTHER_USE) }
        if (permission != null) {
            if (permission.decision.isBlank()) note(USE, MALFORMED)
            if (revisionId != null && permission.revisionId != revisionId) note(USE, DIFFERENT_REVISION)
            if (inventory != null && permission.inventorySha256 != inventory.sha256) note(USE, DIFFERENT_INVENTORY)
        }
        // Without agreed documents a multi-gigabyte image is not even opened.
        if (issues.isNotEmpty() || revisionId == null || inventory == null || permission == null) return RefusedInput(issues)

        val expected = ReviewedSystemBase(subject.model, subject.stock, subject.sourceId, subject.imageSha256)
        val proof = SystemBaseProof(registry, listOf(expected))
            .verify(subject.model, subject.stock, subject.sourceId, presented.candidate)
        if (proof.status != BaseProofStatus.VERIFIED) return RefusedInput(setOf(InputReceiptIssue(IMAGE, BASE_PROOF)), proof)
        return Confirmed(subject, revisionId, inventory.sha256, inventory.origin, use, permission.decision)
    }

    private companion object {
        val sha256 = Regex("[0-9a-f]{64}")
    }
}
