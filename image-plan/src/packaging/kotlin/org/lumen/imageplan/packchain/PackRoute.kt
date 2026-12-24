// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packchain

import java.nio.file.Path
import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Content
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.PairPackages
import org.lumen.imageplan.Planner
import org.lumen.imageplan.applabelbind.AppLabelBind
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.dirbind49.DirBind
import org.lumen.imageplan.dirbind49.DirBindReceipt
import org.lumen.imageplan.dirpolicy.DirPolicyExceptions
import org.lumen.imageplan.dirpolicy.DirPolicyField
import org.lumen.imageplan.dirpolicy.DirPolicyRule
import org.lumen.imageplan.dirpolicy.dirPolicyDirectories
import org.lumen.imageplan.dirpolicy.dirPolicyKey
import org.lumen.imageplan.dirpolicy.fields
import org.lumen.imageplan.inputreceipt.InputReceipt
import org.lumen.imageplan.inputreceipt.InputSubject
import org.lumen.imageplan.inputreceipt.SourceInput
import org.lumen.imageplan.packchain.PackRouteIssue.*
import org.lumen.imageplan.receiptbind.PackagingAudit
import org.lumen.imageplan.receiptbind.ReceiptBind
import org.lumen.imageplan.receiptbind.bindPackaging
import org.lumen.imageplan.treebind.TreeBindInput
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.imageplan.treebind.TreeBindReview
import org.lumen.imageplan.treebind.TreeBindRootProof
import org.lumen.imageplan.treebind.TreeBindRootReview

/**
 * What one run presents, unchecked. [rules] have to answer for every directory that the apps add to the base or
 * change in it: their own ones and the shared ones above them, relative to the system directory. They come from a
 * reviewed source, never from the tree. Take [subject] from the pinned request, not from [input].
 * A capability is allowed only by the rows in [evidence], and those have to be the ones that the review names.
 */
internal data class PackRequest(
    val subject: InputSubject, val sources: List<SourceInput>?, val input: TreeBindInput,
    val evidence: VerifiedInventory, val rules: List<DirPolicyRule>,
)

internal enum class PackRouteIssue { CAPABILITIES_DIFFERENT, ROOT_DIFFERENT, SHARED_UNDECIDED, SHARED_DIFFERENT, RULE_UNUSED }

// Paths can be sensitive; as in the audit, keep them out of the default text.
internal class PackRouteRejected(val issue: PackRouteIssue, val relativePath: String) : IllegalStateException("pack route: $issue")

/** Issued only by [PackRoute]. Its [labels] can be UNCONFIRMED: some pairs declare no owner and label for their apps. */
internal sealed interface PackChecked {
    val tree: TreeBindReceipt
    val labels: AppLabelBind
    val directories: DirBindReceipt
}

/** One tree that passed the whole [PackRoute], for [PackHandoff.export]. Not permission to package or release. */
internal sealed interface PackAdmitted {
    val layout: AppLayout
    val apps: PackagingAudit
    val checked: PackChecked
    val evidence: VerifiedInventory
}

private class Checked(override val labels: AppLabelBind, override val directories: DirBindReceipt) : PackChecked {
    override val tree get() = directories.tree
}

private class Admitted(
    override val layout: AppLayout, override val apps: PackagingAudit,
    override val checked: PackChecked, override val evidence: VerifiedInventory,
) : PackAdmitted

/**
 * The one way from unchecked inputs to a tree that may be handed to the archive: a base confirmed for packaging,
 * the reviewed descriptions of its pair, the published producers, the audited stage, then the attributes that the
 * audit only compares with the caller's own policy: those of the apps and of every directory they need.
 * Each check keeps its own refusal. The registers come from an independent source and are taken at their word.
 */
internal class PackRoute(
    private val planner: Planner, inputs: InputReceipt, bases: Collection<ReviewedSystemBase>,
    reviews: Collection<TreeBindReview>, private val roots: Collection<TreeBindRootReview>,
    private val labels: AppLabels, private val exceptions: DirPolicyExceptions,
) {
    private val receipts = ReceiptBind(planner, inputs, bases, reviews, roots)

    /** What [admit] asks of the descriptions before it opens the base or looks at a tree. */
    fun describe(request: PackRequest) = receipts.describe(request.subject, request.input)

    fun admit(request: PackRequest, stage: Path, packages: PairPackages): PackAdmitted {
        val apps = bind(request).audit(stage, packages)
        val layout = layout(request)
        val checked = attributes(layout, apps.receipt.apks.tree, request)
        // A pair without a declared owner and label is not completed from the tree or from another pair.
        checked.labels.requireDeclared()
        return Admitted(layout, apps, checked, request.evidence)
    }

    /** The same way for contents without a producer, as in a neutral chain. The result is no [PackAdmitted]. */
    fun check(request: PackRequest, stage: Path, contents: List<Content>): PackChecked {
        val layout = layout(request)
        return attributes(layout, bind(request).auditContents(stage, layout, contents).tree, request)
    }

    private fun bind(request: PackRequest) = receipts.bindPackaging(request.subject, request.sources, request.input)
    private fun layout(request: PackRequest) = AppLayout.resolve(planner, request.subject.model, request.subject.stock)

    private fun attributes(layout: AppLayout, tree: TreeBindReceipt, request: PackRequest): PackChecked {
        if (!tree.review.allows(request.evidence)) throw PackRouteRejected(CAPABILITIES_DIFFERENT, "")
        return Checked(AppLabelBind.bind(labels, layout, tree), directories(layout, tree, request))
    }

    private fun directories(layout: AppLayout, tree: TreeBindReceipt, request: PackRequest): DirBindReceipt {
        // Where the system directory lies is a reviewed answer. DirBind concludes it from directory names, which can
        // only contradict that answer and never replace it.
        val root = TreeBindRootProof.confirm(layout, tree, roots).root
        val own = dirPolicyDirectories(layout).map { it.path }.toSet()
        val (apps, shared) = request.rules.partition { it.path in own }
        val receipt = DirBind.check(layout, tree, request.input.inventory, request.evidence, apps, exceptions)
        if (receipt.directories.prefix != root.prefix) throw PackRouteRejected(ROOT_DIFFERENT, receipt.directories.prefix)
        // DirBind names the shared directories that are new or changed and confirms none of them.
        val nodes = checkNotNull(tree.checked.tree).entries.associate { it.path to it.node }
        val stated = shared.groupBy { dirPolicyKey(receipt.directories.prefix, it.path) }
        for (path in receipt.undecided) {
            val rules = stated[path].orEmpty()
            val values = rules.map { listOf(it.mode, it.uid?.toString(), it.gid?.toString(), it.label) }.distinct()
            // Silence, an open condition and two different answers are the same here: nobody decided.
            val value = values.singleOrNull()?.takeIf { null !in it && rules.all { rule -> rule.open.isEmpty() } }
                ?: throw PackRouteRejected(SHARED_UNDECIDED, path)
            val actual = nodes.getValue(path).attributes.fields()
            if (DirPolicyField.entries.map { actual[it] } != value) throw PackRouteRejected(SHARED_DIFFERENT, path)
        }
        // A rule for a directory that did not change says something about another tree.
        (stated.keys - receipt.undecided.toSet()).firstOrNull()?.let { throw PackRouteRejected(RULE_UNUSED, it) }
        return receipt
    }
}
