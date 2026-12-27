// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.ModelPackages
import org.lumen.imageplan.Node
import org.lumen.imageplan.Payload
import org.lumen.imageplan.ext4reader.BaseTree
import org.lumen.imageplan.inSystem
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.measured
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.packsign.SignFile
import org.lumen.imageplan.paxreader.PaxReaderArray
import org.lumen.imageplan.paxreader.PaxReaderSource
import org.lumen.imageplan.systemlayer.LayerChange
import org.lumen.imageplan.systemlayer.LayerContent

/** The package files by their place in the partition. */
internal fun ModelPackages.places(): Map<String, Path> = layout.entries.zip(apks).associate { (entry, apk) -> inSystem(entry.path) to apk.file }

/** The files of a finished tree, wherever each of them comes from: one of [packages], what a layer has [made], or the [tree] of the base. Nobody gets the bytes of one that is not as its node says. */
internal class PackFiles(private val nodes: Map<String, Node>, private val packages: Map<String, Path>, private val made: Map<String, LayerContent>, private val tree: Path) {
    fun node(path: String) = nodes[path]?.payload as? Payload.Regular ?: throw PackInputsRefused(SIGNING, "the tree has no file $path", path)
    private fun content(path: String) = made[path].takeIf { path !in packages }
    private fun file(path: String) = packages[path] ?: tree.resolve(path)
    private fun other(path: String): Nothing = throw PackInputsRefused(TREE_CONTENT,
        packages[path]?.let { "the package ${it.fileName} is no longer the one that was read" } ?: "$tree lacks a recorded file or has another one there. Delete this directory, and the next build reads it again from the image of the base", path)

    fun <T> read(path: String, use: (PaxReaderSource) -> T): T {
        content(path)?.let { return use(PaxReaderArray(it.bytes())) }
        return node(path).let { open(file(path), it.length, it.sha256, { other(path) }, use) }
    }

    /** Writes the file to [out]. What was wrong with it is only known behind the last byte, so [out] is worth nothing after a refusal. */
    fun write(path: String, out: OutputStream) {
        content(path)?.let { return it.writeTo(out) }
        val (file, node) = file(path) to node(path)
        // The length first: an archive takes no byte more than it has announced.
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) != node.length || Files.newInputStream(file, NOFOLLOW_LINKS).use { it.measured(out) }.second != node.sha256) other(path)
    }

    companion object {
        inline fun <T> open(file: Path, length: Long, sha256: String, other: () -> Nothing, use: (PaxReaderSource) -> T): T = LargeFile.open(file).use { opened ->
            if (opened.size != length || opened.sha256() != sha256) other()
            use(SignFile(opened))
        }
    }
}

/** The tree that is packed: its description, the change of the layer and the packages in it. [signed] is null for an unsigned one. */
internal class PackDelivery(val inputs: PackInputs, val change: LayerChange, val packages: ModelPackages, base: PackPlaces, val signed: PackSigned? = null) {
    val files = PackFiles(inputs.final, packages.places(), change.contents, base.tree.resolve(BaseTree.TREE_NAME))
}
