// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.dirbind49

import java.nio.charset.CharacterCodingException
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.PrepackTreeAudit.BaseInventory
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.dirbind49.DirBindIssue.*
import org.lumen.imageplan.dirpolicy.DirPolicyBase
import org.lumen.imageplan.dirpolicy.DirPolicyBaseFact
import org.lumen.imageplan.dirpolicy.DirPolicyEntry
import org.lumen.imageplan.dirpolicy.DirPolicyExceptions
import org.lumen.imageplan.dirpolicy.DirPolicyField
import org.lumen.imageplan.dirpolicy.DirPolicyIssue
import org.lumen.imageplan.dirpolicy.DirPolicyOutcome
import org.lumen.imageplan.dirpolicy.DirPolicyPlace
import org.lumen.imageplan.dirpolicy.DirPolicyResult
import org.lumen.imageplan.dirpolicy.DirPolicyRule
import org.lumen.imageplan.dirpolicy.DirPolicyStop
import org.lumen.imageplan.dirpolicy.dirPolicy
import org.lumen.imageplan.dirpolicy.dirPolicyDirectories
import org.lumen.imageplan.dirpolicy.dirPolicyKey
import org.lumen.imageplan.dirpolicy.fields
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindReceipt

internal enum class DirBindIssue { NO_TREE, PAIR, INVENTORY, CENSUS, SYSTEM_ROOT, DIRECTORIES }

/** One refused application directory. [stop]: dirPolicy has no answer. [unconfirmed]: only the proposed norm
 * speaks for these fields, even if the tree agrees with it. [different]: the tree departs from a confirmed value. */
internal data class DirBindFinding(
    val path: String, val stop: DirPolicyIssue? = null,
    val unconfirmed: Set<DirPolicyField> = emptySet(), val different: Set<DirPolicyField> = emptySet(),
)

// Paths can be sensitive; as in the audit, keep them out of the default text.
internal class DirBindRejected(val issue: DirBindIssue, val findings: List<DirBindFinding> = emptyList()) :
    IllegalStateException("dir bind: $issue" + findings.map {
        " " + (it.stop ?: "unconfirmed=${it.unconfirmed} different=${it.different}")
    }.distinct().joinToString(""))

/** Issued only by [DirBind.check]. Not permission to package. */
internal sealed interface DirBindReceipt {
    val tree: TreeBindReceipt
    /** Every application directory, confirmed. Its prefix is the system directory inside the partition. */
    val directories: DirPolicyResult
    /** Shared layout directories that are new or changed against the base. dirPolicy leaves them out and
     * nothing here confirms them, so they still need a source of their own. */
    val undecided: List<String>
}

/**
 * Joins the reviewed [BaseInventory] to [dirPolicy] and compares its whole result with the audited final tree.
 * The audit proves that tree and policy agree, not that a new or changed directory follows a confirmed rule.
 */
internal object DirBind {
    // The two places of the system directory that dirPolicy accepts.
    private val roots = listOf("", "system")

    /**
     * Call after the audit, with the inventory given to the bind and the evidence that later goes to the writer.
     * [rules] and [exceptions] come from their own reviewed sources, never from the tree being checked.
     */
    fun check(
        layout: AppLayout, receipt: TreeBindReceipt, inventory: TreeBindDeclared<BaseInventory>,
        evidence: ImageMetadataWriter.VerifiedInventory, rules: List<DirPolicyRule>, exceptions: DirPolicyExceptions,
    ): DirBindReceipt {
        val tree = receipt.checked.tree ?: throw DirBindRejected(NO_TREE)
        val key = receipt.review.key
        // dirPolicy itself refuses another layout of this pair and evidence with another binding.
        demand(key.model == layout.declaration.profile.id && key.stock == layout.declaration.stock && key.binding == tree.binding, PAIR)
        // A path missing from this description is taken as absent from the base. Only the reviewed one can say that.
        val before = inventory.body.entries.associate { it.path to it.node }
        demand(inventory.key == key && inventory.body.binding == key.binding &&
            before.size == inventory.body.entries.size && sha(inventory) == receipt.review.inventorySha256, INVENTORY)
        // dirPolicy takes the kinds from the evidence, the attributes to compare are in the tree.
        val after = tree.entries.associate { it.path to it.node }
        demand(evidence.nodes.associate { it.relativePath to it.kind } == after.mapValues { kind(it.value) }, CENSUS)

        val directories = dirPolicyDirectories(layout)
        // The base alone tells where its system directory is. Applications beside it would leave a second one.
        val slots = directories.filter { it.place == DirPolicyPlace.OWN }.map { it.path.substringBefore('/') }.toSet()
        fun root(nodes: Map<String, Node>) = roots.singleOrNull { root ->
            slots.any { nodes[dirPolicyKey(root, it)]?.payload == Payload.Directory }
        }
        val prefix = root(before) ?: throw DirBindRejected(SYSTEM_ROOT)
        demand(root(after) == prefix, SYSTEM_ROOT)

        val facts = directories.map { dirPolicyKey(prefix, it.path) }.associateWith { path ->
            before[path]?.let { DirPolicyBaseFact.Present(kind(it), it.attributes) } ?: DirPolicyBaseFact.Absent
        }
        val binding = key.binding.run { ImageMetadataWriter.Binding(layoutId, baseArtifactSha256, partition) }
        val result = dirPolicy(layout, prefix, evidence, DirPolicyBase(binding, facts), rules, exceptions)
        val findings = result.outcomes.mapNotNull { outcome ->
            val path = dirPolicyKey(prefix, outcome.directory.path)
            finding(path, outcome, after[path]?.attributes)
        }
        if (findings.isNotEmpty()) throw DirBindRejected(DIRECTORIES, findings)
        return Confirmed(receipt, result, result.outside.map { dirPolicyKey(prefix, it) }.filter { before[it] != after[it] })
    }

    private fun finding(path: String, outcome: DirPolicyOutcome, final: ImageAttributes?): DirBindFinding? = when (outcome) {
        is DirPolicyStop -> DirBindFinding(path, stop = outcome.issue)
        is DirPolicyEntry -> {
            val unconfirmed = outcome.reason.proposed
            val wanted = outcome.attributes.fields()
            val actual = final?.fields().orEmpty()
            val different = (DirPolicyField.entries - unconfirmed).filter { wanted[it] != actual[it] }.toSet()
            DirBindFinding(path, null, unconfirmed, different).takeIf { unconfirmed.isNotEmpty() || different.isNotEmpty() }
        }
    }

    private fun sha(inventory: TreeBindDeclared<BaseInventory>): String? =
        try { TreeBindDigest.inventory(inventory) } catch (_: CharacterCodingException) { null }

    private fun kind(node: Node): Kind = when (node.payload) {
        Payload.Directory -> Kind.DIRECTORY
        is Payload.Regular -> Kind.REGULAR
        is Payload.Symlink -> Kind.SYMLINK
    }

    private fun demand(ok: Boolean, issue: DirBindIssue) {
        if (!ok) throw DirBindRejected(issue)
    }

    private class Confirmed(
        override val tree: TreeBindReceipt, override val directories: DirPolicyResult, override val undecided: List<String>,
    ) : DirBindReceipt
}
