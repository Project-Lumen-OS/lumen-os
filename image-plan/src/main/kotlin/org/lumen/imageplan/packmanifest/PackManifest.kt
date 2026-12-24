// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packmanifest

import java.util.Collections
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.FileCapabilityRow
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.packmanifest.PackManifestIssue.*
import org.lumen.imageplan.packmanifest.PackManifestPart.*
import org.lumen.imageplan.packread.PackReadCompare
import org.lumen.imageplan.treebind.TreeBindReceipt

/** The packer's own record of one image: what it was told to pack and the digest of the file it
 * finished. Never build it from a reader, a readback or a default.
 */
internal data class PackManifestPacked(
    val model: String, val stock: String, val binding: Binding,
    /** Null when the packer reported none. That is rejected, not filled in from elsewhere. */
    val imageSha256: String?,
)

internal enum class PackManifestPart { TREE, RECEIPT, PACKED, CAPABILITY }
internal enum class PackManifestIssue { NO_TREE, PAIR, PARTITION, LAYOUT, BASE_SHA, IMAGE_SHA, EVIDENCE }

/** [gaps] can hold sensitive paths; as in the audit, they stay out of the default text. */
internal class PackManifestRejected(
    val issue: PackManifestIssue, val part: PackManifestPart, val gaps: List<PackReadCompare.Gap> = emptyList(),
) : IllegalStateException("pack manifest: $issue $part" + gaps.map { " ${it.issue}" }.distinct().joinToString(""))

/** Hands the final tree that PrepackTreeAudit computed and checked to [PackReadCompare], as the
 * reference for one packed image. Nothing is recomputed, completed or taken from a reading, and
 * the image is not opened. This is not permission to package or release.
 */
internal object PackManifest {
    private val sha = Regex("[0-9a-f]{64}")
    private val unread = PackReadCompare.Readback(null, null, null, emptyList())

    /**
     * [evidence] is the inventory that ImageMetadataWriter was given for this image. If it brings reviewed capabilities, its
     * masks have to be exactly those: the comparison follows the masks, and nothing after it knows the review. Without
     * them a mask is handed over as it is. An image that has it as well then compares equal, so only ImageMetadataWriter
     * refuses such an inventory.
     */
    fun reference(
        layout: AppLayout, receipt: TreeBindReceipt,
        evidence: ImageMetadataWriter.VerifiedInventory, packed: PackManifestPacked,
    ): PackReadCompare.Reference {
        val tree = receipt.checked.tree ?: throw PackManifestRejected(NO_TREE, RECEIPT)
        // Only an audit issues a tree, so its binding is the fixed point. A layout identity covers
        // the pair: a tree of another model or stock fails here even under a relabelled receipt.
        demand(tree.binding.layoutId == layout.identity, LAYOUT, TREE)
        fun same(part: PackManifestPart, model: String, stock: String, binding: Binding) {
            demand(model == layout.declaration.profile.id && stock == layout.declaration.stock, PAIR, part)
            demand(binding.partition == tree.binding.partition, PARTITION, part)
            demand(binding.layoutId == tree.binding.layoutId, LAYOUT, part)
            demand(binding.baseArtifactSha256 == tree.binding.baseArtifactSha256, BASE_SHA, part)
        }
        receipt.review.key.run { same(RECEIPT, model, stock, binding) }
        packed.run { same(PACKED, model, stock, binding) }
        // The caller may still hold these collections. Check and hand over one private copy.
        val metadata = evidence.copy(nodes = Collections.unmodifiableList(evidence.nodes.toList()),
            resolvedSelinuxTypes = Collections.unmodifiableSet(evidence.resolvedSelinuxTypes.toSet()),
            capabilities = evidence.capabilities?.run { copy(rows = Collections.unmodifiableList(rows.toList())) })
        demand(receipt.review.allows(metadata), EVIDENCE, CAPABILITY)
        val image = packed.imageSha256?.takeIf(sha::matches) ?: throw PackManifestRejected(IMAGE_SHA, PACKED)
        val reference = PackReadCompare.Reference(
            PackReadCompare.subject(layout, tree.binding.baseArtifactSha256, tree.binding.partition, image),
            tree.entries, metadata)
        // The comparison owns the rules for a usable reference, including the evidence binding and
        // evidence for every node and for no other. Apply them now, with nothing read.
        val gaps = PackReadCompare.compare(reference, unread).gaps.filter { it.side == PackReadCompare.Side.REFERENCE }
        if (gaps.isNotEmpty()) throw PackManifestRejected(EVIDENCE, CAPABILITY, gaps)
        // Every mask is known by now and no path is there twice. A row that is there twice makes the lists differ.
        metadata.capabilities?.let { reviewed ->
            val found = metadata.nodes.mapNotNull { node -> node.verifiedCapabilityMask?.takeIf { it != 0uL }?.let { FileCapabilityRow(node.relativePath, it) } }
            demand(found.sortedBy { it.relativePath } == reviewed.rows.sortedBy { it.relativePath }, EVIDENCE, CAPABILITY)
        }
        return reference
    }

    private fun demand(ok: Boolean, issue: PackManifestIssue, part: PackManifestPart) {
        if (!ok) throw PackManifestRejected(issue, part)
    }
}
