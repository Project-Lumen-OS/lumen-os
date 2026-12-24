// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.treebind

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Placement
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.PrepackTreeAudit.BaseInventory
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.dirpolicy.dirPolicyKey
import org.lumen.imageplan.treebind.TreeBindRootIssue.*

/** Where the system directory lies in its partition. [prefix] is the argument of dirPolicy, which knows the same two. */
internal enum class TreeBindRoot(val prefix: String) {
    PARTITION(""), BELOW("system");

    /** The only conversion of an AppLayout destination into a path of the partition. */
    fun path(placement: Placement): String = dirPolicyKey(prefix, placement.path)

    /** The same for a whole layout, which itself keeps the logical paths. Other files are not in it and stay where they are. */
    fun place(layout: AppLayout): List<Placement> = layout.entries.map { it.copy(path = path(it)) }
}

/** The reviewed answer for one base, never concluded from its directory names or from the model.
 * The inventory digest of [TreeBindReview] already commits to the pair, source, base and layout.
 * Record the row in that review, never from the inputs of the run being checked.
 */
internal data class TreeBindRootReview(val model: String, val stock: String, val inventorySha256: String, val root: TreeBindRoot)

internal enum class TreeBindRootIssue { TWO_ROOTS, FOREIGN_TREE, NO_PROOF, AMBIGUOUS_PROOF, FOREIGN_PROOF, NOT_UNDER_ROOT }

internal class TreeBindRootRejected(val issue: TreeBindRootIssue, val app: String? = null) :
    IllegalArgumentException("tree bind root: $issue")

private fun demand(ok: Boolean, issue: TreeBindRootIssue, app: String? = null) {
    if (!ok) throw TreeBindRootRejected(issue, app)
}

/** The partition path of every assigned application under a reviewed root. Issued only by [confirm].
 * Not permission to package.
 */
internal class TreeBindRootProof private constructor(val root: TreeBindRoot, val apps: Map<String, String>) {
    companion object {
        /** The reviewed answer for this pair and exactly this inventory. */
        fun reviewed(key: TreeBindKey, inventorySha256: String, reviews: Collection<TreeBindRootReview>): TreeBindRoot {
            val rows = reviews.filter { it.model == key.model && it.stock == key.stock }
            demand(rows.isNotEmpty(), NO_PROOF)
            demand(rows.size == 1, AMBIGUOUS_PROOF)
            demand(rows.single().inventorySha256 == inventorySha256, FOREIGN_PROOF)
            return rows.single().root
        }

        /**
         * Refuses rows that know an assigned application under both roots, whoever put it there: the base may have it,
         * the review may name it, the delta may even remove it. This does not tell which root is right, and other
         * files below system/ are not its concern.
         */
        fun demandOneRoot(layout: AppLayout, base: BaseInventory, delta: ApprovedDelta) {
            val known = base.entries.map { it.path }.toSet() + delta.edits.map { it.path }
            for (placement in layout.entries) {
                demand(TreeBindRoot.entries.any { it.path(placement) !in known }, TWO_ROOTS, placement.app)
            }
        }

        /** An audited tree passes only with a reviewed root of exactly its inventory and every application under it. */
        fun confirm(layout: AppLayout, receipt: TreeBindReceipt, reviews: Collection<TreeBindRootReview>): TreeBindRootProof {
            val (key, inventorySha256) = receipt.review
            // Only an audit issues a tree, so its binding is the fixed point, as in PackManifest.
            val tree = receipt.checked.tree ?: throw TreeBindRootRejected(FOREIGN_TREE)
            demand(tree.binding == key.binding && tree.binding.layoutId == layout.identity &&
                key.model == layout.declaration.profile.id && key.stock == layout.declaration.stock, FOREIGN_TREE)
            val root = reviewed(key, inventorySha256, reviews)
            val files = tree.entries.filter { it.node.payload is Payload.Regular }.map { it.path }.toSet()
            for (placement in layout.entries) demand(root.path(placement) in files, NOT_UNDER_ROOT, placement.app)
            return TreeBindRootProof(root, layout.entries.associate { it.app to root.path(it) })
        }
    }
}
