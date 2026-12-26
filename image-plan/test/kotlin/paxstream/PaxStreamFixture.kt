// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package paxstream

import org.lumen.imageplan.FileCapabilities
import org.lumen.imageplan.FileCapabilityRow
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Binding
import org.lumen.imageplan.ImageMetadataWriter.Declaration
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW

/** A mask, its stored bytes in hex and its PAX record, all three written out by hand. */
internal class PaxStreamCapability(val permitted: ULong, val stored: String, val record: String)

/** One node written out by hand, so that expected headers do not come from the code under test. */
internal class PaxStreamNode(val path: String, val mode: String, val uid: Int, val gid: Int, val type: String, val payload: ByteArray?,
                             val target: String? = null, val capability: PaxStreamCapability? = null)

internal class PaxStreamExample(val partition: String, val nodes: List<PaxStreamNode>) {
    private val binding = Binding("a".repeat(64), "b".repeat(64), partition)
    val inventory = PaxStreamInventory(VerifiedInventory(binding, nodes.map {
        VerifiedNode(it.path, if (it.target != null) Kind.SYMLINK else if (it.payload == null) Kind.DIRECTORY else Kind.REGULAR,
            it.capability?.permitted ?: 0uL)
    }, nodes.map { it.type }.toSet(), nodes.mapNotNull { node -> node.capability?.let { FileCapabilityRow(node.path, it.permitted) } }
        .ifEmpty { null }?.let(::FileCapabilities)), nodes.filter { it.payload != null }.associate { it.path to PaxStreamArchive.digest(it.payload!!) },
        nodes.filter { it.target != null }.associate { it.path to it.target!! })
    val declarations = Declarations(binding, nodes.map {
        Declaration(it.path, ImageAttributes(it.mode, it.uid, it.gid, label(it)))
    })

    fun entries(epoch: Long) = nodes.sortedBy { it.path }.map {
        PaxStreamReader.Entry(it.path, it.mode, it.uid, it.gid, label(it), epoch, (it.payload?.size ?: 0).toLong(),
            it.payload?.let(PaxStreamArchive::digest), it.target, it.capability?.stored)
    }

    fun change(path: String, edit: (PaxStreamNode) -> PaxStreamNode) =
        PaxStreamExample(partition, nodes.map { if (it.path == path) edit(it) else it })

    fun writeTree(root: Path) {
        Files.createDirectory(root)
        for (node in nodes.sortedBy { it.path }.drop(1)) {
            if (node.target != null) Files.createSymbolicLink(root.resolve(node.path), Path.of(node.target))
            else if (node.payload == null) Files.createDirectory(root.resolve(node.path))
            else Files.write(root.resolve(node.path), node.payload, CREATE_NEW)
        }
    }

    fun writeDocuments(directory: Path) {
        val metadata = ImageMetadataWriter.renderLinks(inventory.census, declarations, inventory.targets)
        Files.write(directory.resolve("inventory.tsv"), PaxStreamDocuments.encode(inventory))
        Files.write(directory.resolve("declarations.tsv"), PaxStreamDocuments.encode(declarations))
        Files.write(directory.resolve("fs_config"), metadata.fsConfig)
        Files.write(directory.resolve("file_contexts"), metadata.fileContexts)
    }

    companion object {
        const val EPOCH = 1_700_000_000L
        fun label(node: PaxStreamNode) = "u:object_r:${node.type}:s0"
        fun PaxStreamNode.with(mode: String = this.mode, uid: Int = this.uid, gid: Int = this.gid, type: String = this.type) =
            PaxStreamNode(path, mode, uid, gid, type, payload, target, capability)

        /** The content of the independent EROFS control, variant A. */
        val system = PaxStreamExample("system", listOf(
            PaxStreamNode("", "0755", 0, 0, "system_file", null),
            PaxStreamNode("etc", "0750", 0, 1000, "system_etc", null),
            PaxStreamNode("etc/test.txt", "0640", 1000, 2000, "system_test", "ordinary test file\n".encodeToByteArray()),
            PaxStreamNode("etc/" + "q".repeat(115), "0644", 0, 0, "system_file", ByteArray(0))))

        private fun link(path: String, target: String) = PaxStreamNode(path, "0777", 0, 2000, "vendor_link", null, target)

        /** Targets around the 100 byte limit, relative, absolute, dangling, onto itself and with a long name at once. */
        val links = PaxStreamExample("vendor", listOf(
            PaxStreamNode("", "0755", 0, 0, "vendor_file", null),
            PaxStreamNode("bin", "0755", 0, 2000, "vendor_file", null),
            PaxStreamNode("bin/tool", "0755", 0, 2000, "vendor_file", "tool".encodeToByteArray()),
            link("bin/alias", "tool"), link("bin/up", "../bin/tool"), link("bin/self", "self"), link("bin/dir", "."),
            link("dangling", "/system/etc/none"), link("t99", "a".repeat(99)), link("t100", "b".repeat(100)), link("t101", "c".repeat(101)),
            link("n".repeat(99), "/" + "d".repeat(200)), link("n".repeat(100), "short"), link("n".repeat(120), "e".repeat(100))))

        /** The mask of the two files of an Android base, and one with a bit in every byte of both halves up to the last one. */
        val usual = PaxStreamCapability(0xc0uL, "01000002c0000000000000000000000000000000", "AQAAAsAAAAAAAAAAAAAAAAAAAAA=")
        val wide = PaxStreamCapability(0x123456789abuL, "01000002ab896745000000002301000000000000", "AQAAAquJZ0UAAAAAIwEAAAAAAAA=")

        private fun capable(path: String, capability: PaxStreamCapability?) =
            PaxStreamNode(path, "0750", 0, 2000, "neutral_exec", path.takeLast(9).encodeToByteArray(), null, capability)

        /** Files with and without a capability side by side, also with names that need a record of their own. */
        val capable = PaxStreamExample("system", listOf(
            PaxStreamNode("", "0755", 0, 0, "neutral_file", null), PaxStreamNode("bin", "0751", 0, 2000, "neutral_file", null),
            capable("bin/one", usual), capable("bin/plain", null), capable("bin/two", usual), capable("bin/wide", wide),
            capable("bin/" + "l".repeat(95), usual), capable("bin/" + "l".repeat(96), usual), capable("bin/" + "l".repeat(97), null), capable("bin/" + "w".repeat(120), wide)))
        val capableLinks = PaxStreamExample("system", capable.nodes + PaxStreamNode("bin/alias", "0777", 0, 2000, "neutral_file", null, "one"))

        /** Names around the 100 byte limit, payloads around the block size, numeric limits, regex characters. */
        val vendor = PaxStreamExample("vendor", listOf(
            PaxStreamNode("", "0755", 0, 2000, "vendor_file", null),
            PaxStreamNode("bin", "0751", 0, 2000, "vendor_file", null),
            PaxStreamNode("bin/tool", "4755", 0, 2000, "vendor_tool_exec", ByteArray(1300) { (it * 31).toByte() }),
            PaxStreamNode("etc", "0755", 0, 0, "vendor_configs_file", null),
            PaxStreamNode("etc/a+b[1].conf", "0600", 2097151, 2097151, "vendor_configs_file", byteArrayOf(0)),
            PaxStreamNode("etc/block", "0644", 0, 0, "vendor_configs_file", ByteArray(512) { 0x7f }),
            PaxStreamNode("etc/" + "n".repeat(95), "0644", 0, 0, "vendor_configs_file", "99".encodeToByteArray()),
            PaxStreamNode("etc/" + "n".repeat(96), "0644", 0, 0, "vendor_configs_file", "100".encodeToByteArray()),
            PaxStreamNode("d".repeat(98), "0755", 0, 0, "vendor_file", null),
            PaxStreamNode("e".repeat(99), "0755", 0, 0, "vendor_file", null)))
    }
}

/** A delivery for the Gradle level checks: tree/ and documents/. */
fun main(args: Array<String>) {
    require(args.size == 2)
    val out = Files.createDirectory(Path.of(args[1]))
    val documents = Files.createDirectory(out.resolve("documents"))
    val file = "etc/test.txt"
    when (val variant = args[0]) {
        "A", "Changed" -> {
            val example = if (variant == "A") PaxStreamExample.system else PaxStreamExample.system.change(file) {
                with(PaxStreamExample) { it.with(type = "alternate") }
            }
            example.writeTree(out.resolve("tree"))
            example.writeDocuments(documents)
        }
        "Vendor" -> { PaxStreamExample.vendor.writeTree(out.resolve("tree")); PaxStreamExample.vendor.writeDocuments(documents) }
        // Declarations moved on, fs_config and file_contexts did not.
        "Stale" -> {
            PaxStreamExample.system.writeTree(out.resolve("tree"))
            PaxStreamExample.system.writeDocuments(documents)
            Files.write(documents.resolve("declarations.tsv"), PaxStreamDocuments.encode(PaxStreamExample.system.change(file) {
                with(PaxStreamExample) { it.with(gid = 7) }
            }.declarations))
        }
        // Same names and bytes as A for anything that follows links.
        "Linked" -> {
            PaxStreamExample.system.writeTree(out.resolve("tree"))
            PaxStreamExample.system.writeDocuments(documents)
            Files.move(out.resolve("tree").resolve(file), out.resolve("outside.txt"))
            Files.createSymbolicLink(out.resolve("tree").resolve(file), Path.of("../../outside.txt"))
        }
        else -> error("unknown variant $variant")
    }
    println("PAXSTREAM FIXTURE ${args[0]}")
}
