// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packchain

import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.packmanifest.PackManifest
import org.lumen.imageplan.packmanifest.PackManifestPacked
import org.lumen.imageplan.packread.PackReadCompare
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.packread.PackReadCompare.Found
import org.lumen.imageplan.packread.PackReadCompare.Seen
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.tracks.ext4reader.Ext4Census
import org.lumen.tracks.ext4seen.Ext4Seen
import org.lumen.tracks.largeio.LargeFile

/** What an ext4 image says beside its nodes, and what their comparison does not see. */
internal class PackExt4Facts(val uuid: String, val head: Map<String, List<String>>, census: Ext4Census) {
    val files = census.nodes.count { it.node.payload is Payload.Regular }
    val capabilities = census.nodes.count { it.capability != Capability.Absent }
}

/** The joint behind an ext4 image, as PackHandoff.checkImage is the one behind an EROFS image. */
internal object PackExt4 {
    /**
     * Compares every node of an image with the audited tree. [recorded] is the digest that its packer reported, never one computed
     * from [image] here. The pair, the tree and that digest are accepted before the image is touched. [seen] gets the rest.
     */
    fun check(layout: AppLayout, receipt: TreeBindReceipt, evidence: VerifiedInventory, recorded: String?, image: Path, seen: (PackExt4Facts) -> Unit = {}): PackReadCompare.Report {
        val key = receipt.review.key
        val reference = PackManifest.reference(layout, receipt, evidence, PackManifestPacked(key.model, key.stock, key.binding, recorded))
        val (head, census) = LargeFile.open(image).use(Ext4Seen::read)
        seen(PackExt4Facts("${census.uuid}", head, census))
        // Every used inode has as many names as it claims, or the reader refuses. So the inodes in use that are no reserved ones are the nodes.
        val used = head.getValue("inodes").let { (all, free) -> all.toInt() - free.toInt() - RESERVED }
        return PackReadCompare.compare(reference, PackReadCompare.Readback(census.imageSha256, key.binding.partition, used, census.nodes.map {
            Seen(it.path, Found.Node(it.node.payload), it.node.attributes, it.capability)
        }))
    }

    /** The first ten inodes have a use of their own. One of them is the root, which is a node. */
    private const val RESERVED = 9
}
