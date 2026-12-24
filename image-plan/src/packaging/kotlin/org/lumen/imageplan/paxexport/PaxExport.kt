// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxexport

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Binding
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.digest
import org.lumen.imageplan.packwire.PackContainer
import org.lumen.imageplan.packwire.PackWireLayout
import org.lumen.imageplan.treebind.TreeBindReceipt
import paxstream.PaxStreamDocuments
import paxstream.PaxStreamInventory
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE_NEW

/**
 * Content digests of the regular files of one census. The caller attests that they were verified against
 * an expectation independent of the tree to be packed. A digest merely computed from that tree is not one,
 * and nothing here can tell them apart: this code never sees the tree and never fills a missing digest in.
 * [censusSha256] is [PaxExport.censusId] of the census the files were verified under.
 */
internal data class PaxExportContent(
    val binding: Binding, val censusSha256: String, val sha256ByPath: Map<String, String>,
)

/**
 * SHA-256 by file name, of the bytes on disk just before publication. [leftover] is the private directory
 * with the replaced delivery if it could not be removed; the new delivery is in place regardless.
 */
internal class PaxExportReceipt(val sha256ByName: Map<String, String>, val leftover: Path?)

/** Producer side of the /60 hand-over: the three files of PackWireLayout and the two documents, as one unit. */
internal object PaxExport {
    private const val FS_CONFIG = "fs_config"
    private const val FILE_CONTEXTS = "file_contexts"
    private const val INVENTORY = "inventory.tsv"
    private const val DECLARATIONS = "declarations.tsv"
    val names = setOf(FS_CONFIG, FILE_CONTEXTS, "layout.txt", INVENTORY, DECLARATIONS)

    /** Tells one census from another with the same binding. An identity, not evidence about any tree. */
    fun censusId(census: VerifiedInventory): String =
        digest(PaxStreamDocuments.encode(PaxStreamInventory(census, emptyMap())))

    /** Both documents have this order. It does not depend on the caller. */
    fun documents(census: VerifiedInventory, declarations: Declarations, sha256ByPath: Map<String, String>, targets: Map<String, String>): Pair<PaxStreamInventory, Declarations> =
        PaxStreamInventory(census.copy(nodes = census.nodes.sortedBy { it.relativePath },
            capabilities = census.capabilities?.run { copy(rows = rows.sortedBy { it.relativePath }) }), sha256ByPath, targets) to declarations.copy(entries = declarations.entries.sortedBy { it.relativePath })

    /**
     * Creates [destination], or replaces a complete earlier delivery in it. Any failure leaves the earlier
     * delivery as it was. One writer per destination. Link targets come from [audited] only; without it a tree
     * with symbolic links is refused.
     */
    fun export(layout: AppLayout, census: VerifiedInventory, declarations: Declarations,
               content: PaxExportContent, destination: Path, receipt: TreeBindReceipt? = null, container: PackContainer = PackContainer.EROFS): PaxExportReceipt =
        export(layout, census, declarations, content, destination, receipt, container, ::rename)

    /** [move] is replaced only by checks of an interrupted publication. */
    fun export(layout: AppLayout, census: VerifiedInventory, declarations: Declarations,
               content: PaxExportContent, destination: Path, receipt: TreeBindReceipt? = null, container: PackContainer = PackContainer.EROFS,
               move: (Path, Path) -> Unit): PaxExportReceipt {
        require(content.binding == census.binding) { "content digests of another binding" }
        require(content.censusSha256 == censusId(census)) { "content digests of another census" }
        val regular = census.nodes.filter { it.kind == Kind.REGULAR }.map { it.relativePath }.toSet()
        // The codec would drop a foreign digest and write a placeholder for a missing one.
        require((content.sha256ByPath.keys - regular).isEmpty()) { "content digest of a foreign path" }
        require((regular - content.sha256ByPath.keys).isEmpty()) { "content digest is missing" }
        val targets = buildMap {
            for ((path, node) in receipt?.checked?.tree?.entries.orEmpty()) (node.payload as? PrepackTreeAudit.Payload.Symlink)?.let { put(path, it.target) }
        }
        val (inventory, declared) = documents(census, declarations, content.sha256ByPath, targets)

        require(destination.isAbsolute && destination.normalize() == destination && destination.parent != null &&
            destination.parent.toRealPath() == destination.parent) { "unsafe output" }
        val staging = Files.createTempDirectory(destination.parent, ".${destination.fileName}.paxexport-")
        val fresh = staging.resolve("new")
        val retired = staging.resolve("previous")
        val sums = try {
            if (receipt == null) PackWireLayout.export(layout, census, declarations, fresh, container)
            else PackWireLayout.export(layout, census, declarations, fresh, receipt, container)
            Files.write(fresh.resolve(INVENTORY), PaxStreamDocuments.encode(inventory), CREATE_NEW, NOFOLLOW_LINKS)
            Files.write(fresh.resolve(DECLARATIONS), PaxStreamDocuments.encode(declared), CREATE_NEW, NOFOLLOW_LINKS)
            readBack(fresh, inventory, declared).also { publish(fresh, destination, retired, move) }
        } catch (failure: Throwable) {
            try {
                discard(fresh)
                // Still there only if it could not be put back. Then it is the sole copy.
                if (Files.notExists(retired, NOFOLLOW_LINKS)) Files.delete(staging)
            } catch (second: Exception) {
                failure.addSuppressed(second)
            }
            throw failure
        }
        // Published. A failure from here on must not look like a failed export.
        val leftover = try {
            discard(retired)
            Files.delete(staging)
            null
        } catch (_: Exception) {
            staging
        }
        return PaxExportReceipt(sums, leftover)
    }

    /** Does what the consumer does with the files: decodes both documents and renders the metadata again. */
    private fun readBack(dir: Path, inventory: PaxStreamInventory, declared: Declarations): Map<String, String> {
        require(isDelivery(dir)) { "incomplete delivery" }
        val bytes = names.associateWith { Files.readAllBytes(dir.resolve(it)) }
        val census = PaxStreamDocuments.inventory(bytes.getValue(INVENTORY))
        val entries = PaxStreamDocuments.declarations(bytes.getValue(DECLARATIONS))
        require(census == inventory && entries == declared) { "documents differ after reading" }
        val output = ImageMetadataWriter.renderLinks(census.census, entries, census.targets)
        require(output.fsConfig.contentEquals(bytes.getValue(FS_CONFIG)) &&
            output.fileContexts.contentEquals(bytes.getValue(FILE_CONTEXTS))) { "documents contradict the metadata" }
        return bytes.mapValues { digest(it.value) }
    }

    private fun publish(fresh: Path, destination: Path, retired: Path, move: (Path, Path) -> Unit) {
        if (Files.notExists(destination, NOFOLLOW_LINKS)) return move(fresh, destination)
        // An empty directory is what a build tool prepares for an output. Anything else is not ours to replace.
        require(isDelivery(destination) || Files.isDirectory(destination, NOFOLLOW_LINKS) && list(destination).isEmpty()) {
            "occupied output"
        }
        // A directory cannot be exchanged in one step here. In between there is no delivery, never a partial one.
        move(destination, retired)
        try {
            move(fresh, destination)
        } catch (failure: Throwable) {
            try {
                move(retired, destination)
            } catch (second: Throwable) {
                failure.addSuppressed(IOException("previous delivery is kept in $retired", second))
            }
            throw failure
        }
    }

    private fun rename(from: Path, to: Path) {
        Files.move(from, to, ATOMIC_MOVE)
    }

    private fun isDelivery(dir: Path): Boolean = Files.isDirectory(dir, NOFOLLOW_LINKS) && list(dir).let { all ->
        all.map { it.fileName.toString() }.toSet() == names && all.all { Files.isRegularFile(it, NOFOLLOW_LINKS) }
    }

    private fun list(dir: Path): List<Path> = Files.list(dir).use { it.toList() }

    private fun discard(dir: Path) {
        if (Files.notExists(dir, NOFOLLOW_LINKS)) return
        list(dir).forEach(Files::delete)
        Files.delete(dir)
    }
}
