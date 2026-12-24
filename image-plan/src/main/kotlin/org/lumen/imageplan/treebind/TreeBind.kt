// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.treebind

import java.io.IOException
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.Planner
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.PrepackTreeAudit.BaseInventory
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.PrepackTreeAudit.Edit
import org.lumen.imageplan.PrepackTreeAudit.EffectivePolicy
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.baseproof.BaseProofResult
import org.lumen.imageplan.baseproof.BaseProofStatus
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.baseproof.SystemBaseProof
import org.lumen.imageplan.treebind.TreeBindIssue.*
import org.lumen.imageplan.treebind.TreeBindPart.*

// AppLayout destinations are relative to the system root, and only a system base is proven.
private const val SYSTEM = "system"
private const val LABEL_TEMPLATE = "{LABEL}"

/** What a description was made for. An audit binding alone names neither the pair nor the source. */
internal data class TreeBindKey(val model: String, val stock: String, val sourceId: String, val binding: Binding)
internal data class TreeBindDeclared<out T : Any>(val key: TreeBindKey, val body: T)

/** Unchecked inputs of one run. The candidate is the complete base file, never opened as an image. */
internal data class TreeBindInput(
    val candidate: Path, val inventory: TreeBindDeclared<BaseInventory>,
    val delta: TreeBindDeclared<ApprovedDelta>, val policy: TreeBindDeclared<EffectivePolicy>,
)

/** One independently reviewed row per pair. Record its digests with [TreeBindDigest] during the
 * review, never from the inputs of the run being checked.
 */
internal data class TreeBindReview(
    val key: TreeBindKey, val inventorySha256: String, val deltaSha256: String, val policySha256: String,
    /** Changed paths outside the app layout, as they are in the partition. Their new parent directories are implied. */
    val otherChanges: Set<String>,
    /** [TreeBindDigest.capabilities] of the final tree. Null, the ordinary case: no file of it may have a capability. */
    val capabilitiesSha256: String? = null,
) {
    /** True if the census brings exactly the reviewed rows, or none where none were reviewed. Says nothing about its masks. */
    fun allows(census: ImageMetadataWriter.VerifiedInventory): Boolean = capabilitiesSha256 == census.capabilities?.let {
        try { TreeBindDigest.capabilities(census.binding, it) } catch (_: CharacterCodingException) { return false }
    }
}

internal enum class TreeBindPart { REVIEW, INVENTORY, DELTA, POLICY, BASE }
internal enum class TreeBindIssue {
    SELECTION, NO_REVIEW, AMBIGUOUS_REVIEW, PAIR, SOURCE, PARTITION, LAYOUT, BASE_SHA, CONTENT,
    CHANGE_MISSING, CHANGE_UNDECLARED, CHANGE_ATTRIBUTES, BASE_PROOF, BASE_REPLACED,
}

// Paths can be sensitive; as in the audit, keep them out of the default text.
internal class TreeBindRejected(
    val issue: TreeBindIssue, val part: TreeBindPart, val relativePath: String? = null, val proof: BaseProofResult? = null,
) : IllegalStateException("tree bind: $issue $part" + proof?.let { " ${it.status} ${it.reason}" }.orEmpty())

/** [root] is the reviewed one that the apps were found under. */
internal data class TreeBindReceipt(val review: TreeBindReview, val checked: PrepackTreeAudit.Checked, val root: TreeBindRoot)

/** Issued only by [TreeBind.bind], with the exact descriptions that passed. Not permission to package. */
internal sealed interface TreeBindBound {
    val root: TreeBindRoot

    fun audit(stage: Path): TreeBindReceipt
}

private fun reject(issue: TreeBindIssue, part: TreeBindPart, path: String? = null): Nothing =
    throw TreeBindRejected(issue, part, path)

private fun demand(ok: Boolean, issue: TreeBindIssue, part: TreeBindPart, path: String? = null) {
    if (!ok) reject(issue, part, path)
}

/**
 * Joins [SystemBaseProof] to [PrepackTreeAudit]: one pair, source, partition, layout and base digest
 * in every description, then the base bytes, then the staged tree. Neither check is repeated here.
 * Bases, reviews and roots come from an independent source of truth. Keep the candidate and the stage in
 * private immutable staging until packaging ends; the caller still owns that guarantee.
 */
internal class TreeBind(
    private val planner: Planner, bases: Collection<ReviewedSystemBase>, reviews: Collection<TreeBindReview>,
    roots: Collection<TreeBindRootReview>,
) {
    private val roots = roots.toList()
    private val proof = SystemBaseProof(planner.registry, bases)
    private val reviews = reviews.map { it.copy(otherChanges = it.otherChanges.toSet()) }

    /** The reviewed row of one pair, for the layout that the registry gives this pair now. Needs no input of a run. */
    fun approved(model: String, stock: String): TreeBindReview = select(model, stock).second

    private fun select(model: String, stock: String): Pair<AppLayout, TreeBindReview> {
        val layout = try {
            AppLayout.resolve(planner, model, stock)
        } catch (_: IllegalArgumentException) {
            reject(SELECTION, REVIEW)
        }
        val rows = reviews.filter { it.key.model == model && it.key.stock == stock }
        demand(rows.isNotEmpty(), NO_REVIEW, REVIEW)
        val review = rows.singleOrNull() ?: reject(AMBIGUOUS_REVIEW, REVIEW)
        val key = review.key.copy(binding = review.key.binding.copy(layoutId = layout.identity, partition = SYSTEM))
        same(REVIEW, review.key, review.key.binding, key)
        return layout to review
    }

    /** What [bind] asks before it reads the base: the descriptions belong together and are the reviewed ones. No file is opened. */
    fun describe(model: String, stock: String, input: TreeBindInput) { described(model, stock, input) }

    private class Described(val layout: AppLayout, val review: TreeBindReview, val root: TreeBindRoot, val base: BaseInventory, val delta: ApprovedDelta, val policy: EffectivePolicy)

    private fun described(model: String, stock: String, input: TreeBindInput): Described {
        val (layout, review) = select(model, stock)
        val key = review.key

        // The caller may still hold these lists. Check and audit one private copy.
        val base = input.inventory.run { copy(body = body.copy(entries = body.entries.toList())) }
        val delta = input.delta.run { copy(body = body.copy(edits = body.edits.toList())) }
        val policy = input.policy.run { copy(body = body.copy(entries = body.entries.toList())) }
        same(INVENTORY, base.key, base.body.binding, key)
        same(DELTA, delta.key, delta.body.binding, key)
        same(POLICY, policy.key, policy.body.binding, key)
        // Equal bindings are only claims: a foreign description can carry a copied key.
        content(INVENTORY, review.inventorySha256) { TreeBindDigest.inventory(base) }
        content(DELTA, review.deltaSha256) { TreeBindDigest.delta(delta) }
        content(POLICY, review.policySha256) { TreeBindDigest.policy(policy) }
        // From here on every path of an app depends on where this base has its system directory.
        val root = TreeBindRootProof.reviewed(key, review.inventorySha256, roots)
        changes(root, layout, review.otherChanges, delta.body.edits)
        return Described(layout, review, root, base.body, delta.body, policy.body)
    }

    fun bind(model: String, stock: String, input: TreeBindInput): TreeBindBound {
        val about = described(model, stock, input)
        val key = about.review.key
        val seen = identity(input.candidate)
        val result = proof.verify(model, stock, key.sourceId, input.candidate)
        if (result.status != BaseProofStatus.VERIFIED) throw TreeBindRejected(BASE_PROOF, BASE, proof = result)
        // The proof has its own reviewed table. It may confirm a base other than the described one.
        demand(result.actualSha256 == key.binding.baseArtifactSha256, BASE_SHA, BASE)
        return about.run { TreeBindSession(layout, review, root, input.candidate, seen, base, delta, policy) }.also { it.unchanged() }
    }

    private fun same(part: TreeBindPart, actual: TreeBindKey, body: Binding, want: TreeBindKey) {
        demand(actual.model == want.model && actual.stock == want.stock, PAIR, part)
        demand(actual.sourceId == want.sourceId, SOURCE, part)
        for (binding in listOf(actual.binding, body)) {
            demand(binding.partition == want.binding.partition, PARTITION, part)
            demand(binding.layoutId == want.binding.layoutId, LAYOUT, part)
            demand(binding.baseArtifactSha256 == want.binding.baseArtifactSha256, BASE_SHA, part)
        }
    }

    private fun content(part: TreeBindPart, reviewed: String, actual: () -> String) {
        val sha = try { actual() } catch (_: CharacterCodingException) { reject(CONTENT, part) }
        demand(sha == reviewed, CONTENT, part)
    }

    /** Every placement of the layout and every other reviewed change, and nothing else. */
    private fun changes(root: TreeBindRoot, layout: AppLayout, other: Set<String>, edits: List<Edit>) {
        val byPath = edits.associateBy { it.path }
        val placements = root.place(layout)
        for (placement in placements) {
            val after = byPath[placement.path]?.after
            if (after == null || after.payload !is Payload.Regular) reject(CHANGE_MISSING, DELTA, placement.path)
            demand(agrees(placement.attributes, after.attributes), CHANGE_ATTRIBUTES, DELTA, placement.path)
        }
        for (path in other) demand(path in byPath, CHANGE_MISSING, DELTA, path)
        val required = placements.map { it.path }.toSet() + other
        // The system directory comes with the base. A delta that has to create it contradicts the reviewed root.
        val parents = required.flatMap { path ->
            generateSequence(path.substringBeforeLast("/", "")) { it.substringBeforeLast("/", "") }.takeWhile { it.isNotEmpty() }
        }.toSet() - root.prefix
        for ((path, before, after) in edits) {
            val newParent = path in parents && before == null && after?.payload == Payload.Directory
            demand(path in required || newParent, CHANGE_UNDECLARED, DELTA, path)
        }
    }

    // A layout may leave the owner or label open. The audit requires them resolved in the delta.
    private fun agrees(layout: ImageAttributes, delta: ImageAttributes): Boolean = layout.mode == delta.mode &&
        (layout.uid == null || layout.uid == delta.uid) && (layout.gid == null || layout.gid == delta.gid) &&
        (layout.label == null || layout.label == LABEL_TEMPLATE || layout.label == delta.label)
}

private class TreeBindSession(
    private val layout: AppLayout, private val review: TreeBindReview, override val root: TreeBindRoot,
    private val candidate: Path, private val seen: Map<String, Any?>?,
    private val base: BaseInventory, private val delta: ApprovedDelta, private val policy: EffectivePolicy,
) : TreeBindBound {
    fun unchanged() = demand(seen != null && identity(candidate) == seen, BASE_REPLACED, BASE)

    override fun audit(stage: Path): TreeBindReceipt {
        unchanged()
        val checked = PrepackTreeAudit.verify(stage, review.key.binding, base, delta, policy)
        // After the audit: rows that do not belong together are its finding, not a second root.
        TreeBindRootProof.demandOneRoot(layout, base, delta)
        unchanged()
        return TreeBindReceipt(review, checked, root)
    }
}

// The proof covers changes during its own read, this covers the time from proof to audit.
private fun identity(path: Path): Map<String, Any?>? = try {
    Files.readAttributes(path, "unix:dev,ino,size,lastModifiedTime,ctime", NOFOLLOW_LINKS)
} catch (_: IOException) {
    null
}
