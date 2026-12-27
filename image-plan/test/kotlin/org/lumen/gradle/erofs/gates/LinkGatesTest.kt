// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.gates

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.packwire.PackWireAttribute
import org.lumen.gradle.erofs.packwire.PackWireBinding
import org.lumen.gradle.erofs.packwire.PackWireEntry
import org.lumen.gradle.erofs.packwire.losses
import org.lumen.gradle.erofs.packwire.packWireCensus
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute
import org.lumen.gradle.erofs.paxprofile.PaxErofsProfile
import org.lumen.gradle.erofs.paxprofile.PaxErofsSource
import org.lumen.imageplan.Here
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest
import org.lumen.imageplan.packchain.PackChainTables

// What PackWire and PaxReceipt have to refuse about symbolic links before anything is packaged. Every fault is put into a delivery
// or exchanged between two of them, and the complete reason is compared.
private const val DANGLING = "etc/neutral-dangling"
private const val TARGET = "neutral-tool"
private const val OTHER_TARGET = "neutral-tusk" // the same length
private const val TOOL_LABEL = "u:object_r:neutral_tool_exec:s0"
private const val LINK_LABEL = "u:object_r:neutral_link:s0"

private const val WIRE_LIST = "Prepared tree and Android metadata list different entries"
private const val WIRE_PAIRS = "fs_config and file_contexts list different entries"
private const val WIRE_STALE = "Stale packwire record"
private const val HEADER = "mode, owner, time, kind or target"
private fun wireDigest(name: String) = "$name does not belong to this layout record"
private fun digestOf(name: String) = "$name does not belong to the layout record"

private fun same(a: Path, b: Path) = Files.mismatch(a, b) < 0

private fun cell(row: String, index: Int, value: String) =
    row.split('\t').toMutableList().also { it[index] = value }.joinToString("\t")

private fun relink(d: Delivery, path: String, target: String) {
    Files.delete(d.tree.resolve(path))
    Files.createSymbolicLink(d.tree.resolve(path), Path.of(target))
}

private fun only(path: String, change: (Node) -> Node): (String, Node) -> Node = { at, node -> if (at == path) change(node) else node }
private fun Node.to(target: String) = copy(payload = Payload.Symlink(target))
private fun Node.with(change: ImageAttributes.() -> ImageAttributes) = copy(attributes = attributes.change())

/** The archive with another type flag for one link. With [content] it is what following the link gives. */
private fun retype(tar: ByteArray, at: Int, flag: Char, content: ByteArray? = null): ByteArray {
    check(tar[at + 156].toInt().toChar() == '2') { "not a link" }
    return tar.copyOf(at) + header(tar, at, flag, content) { if (content != null) fill(0, 157, 257) } + tar.copyOfRange(at + BLOCK, tar.size)
}

/** The tasks with a record that is current. */
private fun GatesLab.prepared(d: Delivery): Wired = wired(d).also { it.end(it.plan); it.prepare() }

class LinkGatesTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { GatesLab(PackChainTables(Here.teachingTables), scratch.toRealPath()) }

    @Test fun control(): Unit = lab.run {
        for (links in listOf(false, true)) {
            val d = deliver(links = links)
            check(d.nodes().count { it[2] == "symlink" } == if (links) 2 else 0)
            // The helpers of these cases change nothing in a sound delivery.
            val layout = Files.readString(d.layout)
            rebind(d)
            receipt(d, forged(d, d.tar()).also { check(same(it.resolve("receipt.tsv"), d.archives.resolve("receipt.tsv"))) })
            check(Files.readString(d.layout) == layout)
            println("  ACCEPTED links=$links entries=${d.sample.nodes}")
        }
        // Both sides of the 100 byte field of the header, and the longest target Linux stores.
        for (length in listOf(99, 100, 101, 4095)) {
            deliver(change = only(DANGLING) { it.to("/" + "n".repeat(length - 1)) })
            println("  ACCEPTED target length=$length")
        }
    }

    // PackWire: the type of a link in the layout and in the tree.
    @Test fun wireType(): Unit = lab.run {
        val line = "/system/$LINK\\z "
        fun retyped(kind: String): (Delivery) -> Unit = { d ->
            editLine(d.document("file_contexts"), line) { it.replace(" -l ", kind) }
            rebind(d)
        }
        wireFault(wireDigest("file_contexts")) { d -> editLine(d.document("file_contexts"), line) { it.replace(" -l ", " -- ") } }
        wireFault(WIRE_LIST, inject = retyped(" -- "))
        wireFault(WIRE_LIST, inject = retyped(" -d "))
        // Without a type file_contexts means every kind of node.
        wireFault("Unsupported file_contexts line", inject = retyped(" "))
        wireFault(WIRE_PAIRS) { d -> editLine(d.document("file_contexts"), line) { null }; rebind(d) }
        wireFault(WIRE_LIST) { d ->
            editLine(d.document("file_contexts"), line) { null }
            editLine(d.document("fs_config"), "system/$LINK ") { null }
            rebind(d)
        }
    }

    @Test fun wireTree(): Unit = lab.run {
        // Followed by a copy: the bytes of the target are right, the kind is not.
        wireFault(WIRE_LIST) { d ->
            val link = d.tree.resolve(LINK)
            Files.delete(link)
            Files.copy(d.tree.resolve(TOOL), link)
            Files.setPosixFilePermissions(link, PosixFilePermissions.fromString("rw-r--r--"))
        }
        wireFault(WIRE_LIST) { d -> Files.delete(d.tree.resolve(LINK)) }
        wireFault(WIRE_LIST) { d -> // the other way round
            Files.delete(d.tree.resolve(TOOL))
            Files.createSymbolicLink(d.tree.resolve(TOOL), Path.of("neutral-link"))
        }
        // Two names of one link: still two entries of type L.
        wireFault("Hard links not permitted in the prepared tree") { d ->
            Files.delete(d.tree.resolve(DANGLING))
            Files.createLink(d.tree.resolve(DANGLING), d.tree.resolve(LINK))
        }
    }

    // PackWire has no expected target. It records the one it read, so the record is what must not survive a change.
    @Test fun wireTarget(): Unit = lab.run {
        check(OTHER_TARGET.length == TARGET.length)
        val d = deliver()
        val tasks = prepared(d)
        val before = Files.readAllLines(tasks.record)
        val census = packWireCensus(d.tree)
        tasks.requireMetadata() // the record is current
        relink(d, LINK, OTHER_TARGET)
        refused(WIRE_STALE) { tasks.requireMetadata() }
        check(packWireCensus(d.tree) != census) { "the task input did not notice the target" }
        val after = wire(d).render().lines().dropLast(1)
        check(before.zip(after).filter { (a, b) -> a != b }.map { it.first.substringBefore('=') } == listOf("treeSha256") && before.size == after.size)
        // Prepared again it is current for PackWire. The inventory still names the reviewed target.
        tasks.prepare()
        refused(recorded("treeSha256")) { receipt(d, record = tasks.record) }
        relink(d, LINK, TARGET)
        refused(WIRE_STALE) { tasks.requireMetadata() }
        tasks.prepare()
        receipt(d, record = tasks.record)
    }

    @Test fun wireOwner(): Unit = lab.run {
        wireFault(wireDigest("fs_config")) { d -> editLine(d.document("fs_config"), "system/$LINK ") { it.replace(" 0 2000 ", " 0 0 ") } }
        wireFault(wireDigest("file_contexts")) { d -> editLine(d.document("file_contexts"), "/system/$LINK\\z ") { it.replace(LINK_LABEL, TOOL_LABEL) } }
        // The owner of the link on the line of its target, in one file only.
        wireFault(WIRE_PAIRS) { d ->
            editLine(d.document("fs_config"), "system/$LINK ") { it.replace(LINK, "bin/neutral-swap") }
            editLine(d.document("fs_config"), "system/$TOOL ") { it.replace(TOOL, LINK) }
            editLine(d.document("fs_config"), "system/bin/neutral-swap ") { it.replace("bin/neutral-swap", TOOL) }
            rebind(d)
        }
        // A profile that would not take one of them from the archive is refused before it packs, with the number of the nodes. None in use is one.
        fun lost(vararg sources: Pair<PaxErofsAttribute, PaxErofsSource>) = PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.run { copy(sources = this.sources + sources) }
            .losses(PackWireEntry(LINK, 'L', "0 2000", "0777"))
        check(lost().isEmpty() && lost(PaxErofsAttribute.UID to PaxErofsSource.FORCED) == setOf(PackWireAttribute.OWNER) && lost(PaxErofsAttribute.GID to PaxErofsSource.FORCED) == setOf(PackWireAttribute.OWNER))
        check(lost(PaxErofsAttribute.MODE to PaxErofsSource.FORCED, PaxErofsAttribute.LABEL to PaxErofsSource.DROPPED) == setOf(PackWireAttribute.MODE, PackWireAttribute.LABEL))
        wire(deliver()).requireNoLoss()
        refused("Refused before packaging: PAX_LZ4HC_NOINLINE_V1 would lose Android metadata {LABEL=3}") { PackWireBinding(emptyMap(), ErofsProfile.PAX_LZ4HC_NOINLINE_V1, mapOf(PackWireAttribute.LABEL to 3), "").requireNoLoss() }
    }

    @Test fun wireStale(): Unit = lab.run {
        val now = deliver()
        val before = deliver(change = only(LINK) { it.with { copy(gid = 7, label = TOOL_LABEL) } })
        refused(wireDigest("fs_config")) { wire(now, fsConfig = before.document("fs_config")) }
        refused(wireDigest("file_contexts")) { wire(now, fileContexts = before.document("file_contexts")) }
        refused(wireDigest("fs_config")) { wire(now, layout = before.layout) }
        // A complete set from when the link was still a directory.
        val older = deliver(change = only(LINK) { it.copy(payload = Payload.Directory) })
        refused(WIRE_LIST) { wire(now, fsConfig = older.document("fs_config"), fileContexts = older.document("file_contexts"), layout = older.layout) }
        val tasks = prepared(now)
        Files.copy(before.record, tasks.record, REPLACE_EXISTING)
        refused(WIRE_STALE) { tasks.requireMetadata() }
    }

    @Test fun wireModel(): Unit = lab.run {
        val now = deliver()
        val other = deliver(SECOND)
        refused(FOREIGN_MODEL) { wire(now, other.model, other.plan) }
        refused(FOREIGN_MODEL) { wire(now, layout = other.layout) }
        refused(FOREIGN_MODEL) { wire(now, fsConfig = other.document("fs_config"), fileContexts = other.document("file_contexts"), layout = other.layout) }
        val tasks = prepared(now)
        Files.copy(prepared(other).record, tasks.record, REPLACE_EXISTING)
        refused(WIRE_STALE) { tasks.requireMetadata() }
    }

    // PaxReceipt: the type of a link in the inventory, in the metadata and in the archive.
    @Test fun receiptType(): Unit = lab.run {
        val row = "node\t$LINK\t"
        val tool = digest("tool\n")
        fun regular(line: String) = cell(cell(line, 2, "regular"), 4, tool)
        receiptFault(follows("file_contexts")) { d -> editLine(d.document("inventory.tsv"), row, change = ::regular) }
        receiptFault(follows("file_contexts")) { d -> editLine(d.document("inventory.tsv"), row) { cell(cell(it, 2, "directory"), 4, "-") } }
        receiptFault("inventory: missing link target") { d -> editLine(d.document("inventory.tsv"), row) { cell(it, 4, "-") } }
        receiptFault("inventory: digest of a directory") { d -> editLine(d.document("inventory.tsv"), row) { cell(it, 2, "directory") } }
        // The last link gone, or a version that has no links.
        receiptFault("inventory: version without its links") { d ->
            for (path in listOf(LINK, DANGLING)) editLine(d.document("inventory.tsv"), "node\t$path\t", change = ::regular)
        }
        receiptFault("inventory: version without its links") { d -> editLine(d.document("inventory.tsv"), "paxstream-inventory\t") { cell(it, 1, "1") } }
        receiptFault("inventory is incomplete") { d -> editLine(d.document("inventory.tsv"), row, counted = false) { null } }
        receiptFault("inventory and declarations list different entries") { d -> editLine(d.document("inventory.tsv"), row) { null } }
        receiptFault(digestOf("file_contexts")) { d -> editLine(d.document("file_contexts"), "/system/$LINK\\z ") { it.replace(" -l ", " -- ") } }
        receiptFault(follows("file_contexts")) { d -> editLine(d.document("file_contexts"), "/system/$LINK\\z ") { it.replace(" -l ", " -- ") }; rebind(d) }
    }

    @Test fun receiptArchiveType(): Unit = lab.run {
        val now = deliver()
        val at = entries(now.tar())[now.position(LINK)].second
        refused(now.differs(LINK, HEADER)) { receipt(now, forged(now, retype(now.tar(), at, '0', "tool\n".encodeToByteArray()))) }
        refused(now.differs(LINK, HEADER)) { receipt(now, forged(now, retype(now.tar(), at, '1'))) }
        // Written by the real packer from a review in which it was a directory.
        val directory = deliver(change = only(LINK) { it.copy(payload = Payload.Directory) })
        refused(now.differs(LINK, EXTENSION)) { receipt(now, forged(now, directory.tar())) }
        refused(recorded("treeSha256")) { receipt(now, record = directory.record) }
    }

    @Test fun receiptTarget(): Unit = lab.run {
        val now = deliver()
        val other = deliver(change = only(LINK) { it.to(OTHER_TARGET) })
        // Only the target tells them apart: the sizes and both metadata files are equal.
        check(now.tar().size == other.tar().size && Files.size(now.document("inventory.tsv")) == Files.size(other.document("inventory.tsv")) &&
            listOf("declarations.tsv", "fs_config", "file_contexts", "layout.txt").all { same(now.document(it), other.document(it)) })
        refused(recorded("treeSha256")) { receipt(now, inventory = other.document("inventory.tsv")) }
        refused(recorded("treeSha256")) { receipt(now, record = other.record) }
        refused(receipted("inventory")) { receipt(now, other.archives) }
        refused(now.differs(LINK, HEADER)) { receipt(now, forged(now, other.tar(), kept = true)) }
        refused(now.differs(LINK, HEADER)) { receipt(now, forged(now, other.tar())) }

        // A long target is cut in the header. These differ behind the cut, in the extension only.
        val (one, two) = listOf("a", "b").map { end -> deliver(change = only(DANGLING) { it.to("/vendor/" + "n".repeat(140) + end) }) }
        val (first, second) = listOf(one, two).map { d -> d.tar().let { tar -> entries(tar)[d.position(DANGLING)].second.let { tar.copyOfRange(it, it + BLOCK) } } }
        check(first.contentEquals(second) && one.tar().size == two.tar().size) { "the header shows the difference" }
        refused(one.differs(DANGLING, EXTENSION)) { receipt(one, forged(one, two.tar())) }
        refused(recorded("treeSha256")) { receipt(one, record = two.record) }
    }

    @Test fun receiptOwner(): Unit = lab.run {
        val row = "entry\t$LINK\t"
        receiptFault(follows("fs_config")) { d -> editLine(d.document("declarations.tsv"), row) { cell(it, 4, "0") } }
        receiptFault(follows("file_contexts")) { d -> editLine(d.document("declarations.tsv"), row) { cell(it, 5, TOOL_LABEL) } }
        receiptFault("declarations: missing or unsupported owner or mode") { d -> editLine(d.document("declarations.tsv"), row) { cell(it, 3, "-") } }
        receiptFault("declarations: missing or unresolved label") { d -> editLine(d.document("declarations.tsv"), row) { cell(it, 5, "u:object_r:neutral_unknown:s0") } }
        // PackWire accepts owners that were bound again; the declarations do not.
        receiptFault(follows("fs_config")) { d ->
            editLine(d.document("fs_config"), "system/$LINK ") { it.replace(" 0 2000 ", " 0 0 ") }
            rebind(d)
            Files.writeString(d.record, wire(d).render())
        }
        val now = deliver()
        val owner = deliver(change = only(LINK) { it.with { copy(gid = 7) } })
        val label = deliver(change = only(LINK) { it.with { copy(label = TOOL_LABEL) } })
        // The attributes of the link given to its target and the other way round, as an archiver that follows it would.
        val exchanged = deliver { path, node ->
            when (path) { LINK -> node.with { copy(label = TOOL_LABEL) }; TOOL -> node.with { copy(label = LINK_LABEL) }; else -> node }
        }
        for ((other, what) in listOf(owner to HEADER, label to EXTENSION, exchanged to EXTENSION)) {
            check(now.tar().size == other.tar().size)
            refused(receipted("declarations")) { receipt(now, other.archives) }
            refused(now.differs(LINK, what)) { receipt(now, forged(now, other.tar())) }
        }
        refused(recorded("fsConfigSha256")) { receipt(now, record = owner.record) }
        refused(recorded("fileContextsSha256")) { receipt(now, record = label.record) }
    }

    // Every single input from the previous review of the same model, in which one link was different throughout.
    @Test fun receiptStale(): Unit = lab.run {
        val now = deliver()
        val before = deliver(change = only(LINK) { it.to(OTHER_TARGET).with { copy(gid = 7, label = TOOL_LABEL) } })
        refused(recorded("treeSha256")) { receipt(now, inventory = before.document("inventory.tsv")) }
        refused(follows("fs_config")) { receipt(now, declarations = before.document("declarations.tsv")) }
        refused(digestOf("fs_config")) { receipt(now, fsConfig = before.document("fs_config")) }
        refused(digestOf("file_contexts")) { receipt(now, fileContexts = before.document("file_contexts")) }
        refused(digestOf("fs_config")) { receipt(now, layout = before.layout) }
        refused(recorded("treeSha256")) { receipt(now, record = before.record) }
        // The earlier archive and its receipt agree with each other.
        refused(receipted("inventory")) { receipt(now, before.archives) }
        refused(receipted("inventory")) { receipt(now, forged(before, now.tar())) }
        refused(now.differs(LINK, EXTENSION)) { receipt(now, forged(now, before.tar(), kept = true)) }
        val reference = digest(before.tar())
        refused(receipted("reference")) { receipt(now, reference = reference) }
        editLine(now.archives.resolve("receipt.tsv"), "reference\t") { cell(it, 1, reference) }
        refused("Archive differs from the consumer reference") { receipt(now, reference = reference) }
    }

    @Test fun receiptModel(): Unit = lab.run {
        val now = deliver()
        val other = deliver(SECOND)
        // The links of both models are the same, so nothing about them can tell the models apart.
        val links = listOf(now, other).map { d -> d.nodes().filter { it[2] == "symlink" } }
        check(links[0] == links[1] && links[0].size == 2)
        refused(FOREIGN_MODEL) { receipt(now, model = other.model, plan = other.plan) }
        refused(FOREIGN_MODEL) { receipt(now, layout = other.layout) }
        refused(FOREIGN_MODEL) { receipt(other, model = now.model, plan = now.plan) }
        refused("inventory 'layout' does not match the layout record") { receipt(now, inventory = other.document("inventory.tsv")) }
        refused("declarations 'layout' does not match the layout record") { receipt(now, declarations = other.document("declarations.tsv")) }
        refused(recorded("layoutId")) { receipt(now, record = other.record) }
        refused(receipted("inventory")) { receipt(now, other.archives) }
        val (mine, theirs) = listOf(now, other).map { it.nodes() }
        val first = mine.zip(theirs).first { (a, b) -> a != b }
        check(first.first[1] == first.second[1]) { "the models differ in more than the content of their apps" }
        refused(now.differs(first.first[1], "content")) { receipt(now, forged(now, other.tar())) }
    }
}
