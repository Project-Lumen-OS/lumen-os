// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packwire

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.Placement
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.digest
import org.lumen.imageplan.treebind.TreeBindReceipt
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW

/**
 * Writes the /36 output of one resolved layout for packwirePrepare. Data only, never an approval.
 * A tree with symbolic links needs the audit that compared their targets.
 */
internal object PackWireLayout {
    /** Names no root, so it accepts only apps at the root of the partition. Any other tree needs its receipt. */
    fun export(layout: AppLayout, inventory: ImageMetadataWriter.VerifiedInventory,
               declarations: ImageMetadataWriter.Declarations, destination: Path, container: PackContainer = PackContainer.EROFS) {
        require(inventory.capabilities == null) { "capabilities without the reviewed row of their pair" }
        write(layout, layout.entries, inventory, declarations, destination, null, container)
    }

    /** The same files for an audited tree, with the apps under the root that was reviewed for it. */
    fun export(layout: AppLayout, inventory: ImageMetadataWriter.VerifiedInventory,
               declarations: ImageMetadataWriter.Declarations, destination: Path, receipt: TreeBindReceipt, container: PackContainer = PackContainer.EROFS) {
        val tree = requireNotNull(receipt.checked.tree) { "an audit without its tree" }
        require(receipt.review.key.binding == tree.binding) { "review of another tree" }
        require(receipt.review.allows(inventory)) { "capabilities are not the reviewed ones" }
        write(layout, receipt.root.place(layout), inventory, declarations, destination, tree, container)
    }

    private fun write(layout: AppLayout, placements: List<Placement>, inventory: ImageMetadataWriter.VerifiedInventory,
                      declarations: ImageMetadataWriter.Declarations, destination: Path, audited: PrepackTreeAudit.Tree?, container: PackContainer) {
        val row = layout.declaration
        val binding = inventory.binding
        container.require(row.profile.capabilities.fs)
        require(binding.layoutId == layout.identity) { "metadata of another layout" }
        val output = if (audited == null) ImageMetadataWriter.render(inventory, declarations)
        else ImageMetadataWriter.renderAudited(inventory, declarations, audited)

        val kinds = inventory.nodes.associate { it.relativePath to it.kind }
        val declared = declarations.entries.associate { it.relativePath to it.attributes }
        for (entry in placements) {
            require(kinds[entry.path] == ImageMetadataWriter.Kind.REGULAR) { "layout file missing from the inventory" }
            val wanted = entry.attributes
            val actual = declared.getValue(entry.path)
            // Null is unspecified by the layout. Its label is symbolic, so /36 alone checks the resolved one.
            require(actual.mode == wanted.mode && (wanted.uid ?: actual.uid) == actual.uid &&
                (wanted.gid ?: actual.gid) == actual.gid) { "metadata contradicts the layout" }
        }

        Files.createDirectory(destination)
        fun write(name: String, bytes: ByteArray) = Files.write(destination.resolve(name), bytes, CREATE_NEW, NOFOLLOW_LINKS)
        write("fs_config", output.fsConfig)
        write("file_contexts", output.fileContexts)
        write("layout.txt", buildString {
            appendLine("schema=packwire-layout-v1")
            appendLine("pairId=${row.profile.id}-${row.stock}")
            appendLine("layoutId=${binding.layoutId}")
            appendLine("baseArtifactSha256=${binding.baseArtifactSha256}")
            appendLine("partition=${binding.partition}")
            appendLine("fsConfigSha256=${digest(output.fsConfig)}")
            appendLine("fileContextsSha256=${digest(output.fileContexts)}")
        }.encodeToByteArray())
    }
}
