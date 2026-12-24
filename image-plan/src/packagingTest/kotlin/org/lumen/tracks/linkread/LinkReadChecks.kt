// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.linkread

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.packchain.PackHandoff
import org.lumen.imageplan.packread.PackReadCompare
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.linkread.LinkReadReason.*
import org.lumen.tracks.paxreader.BLOCK
import org.lumen.tracks.paxreader.NeutralBytes
import org.lumen.tracks.paxreader.NeutralImage
import org.lumen.tracks.paxreader.NeutralNode
import org.lumen.tracks.paxreader.PaxReaderImage
import org.lumen.tracks.paxreader.PaxReaderReason
import org.lumen.tracks.paxreader.PaxReaderRefusal
import org.lumen.tracks.paxreader.PaxReaderType
import org.lumen.tracks.paxreader.SUPER
import org.lumen.tracks.paxreader.paxReaderChecksum
import org.lumen.tracks.paxreader.readPaxReaderImage

// Links as bytes, then as nodes of an image that NeutralImage lays out, both in memory. No link of the host is created or followed.
private const val LINK = 0xa1ff
private const val LABEL = "u:object_r:demo_file:s0"

// Digests were computed with sha256sum, not with the code under test.
private const val TOOL = "7c9bbe5ec9b3fb774e8fa0f54247e93c34ddf8e5d16fe3073420de0ae81a262d"
private val digests = mapOf(
    "tool" to TOOL,
    "/system/bin/sh" to "479bafb2b5ec9694f7c31c6fb21d9a3c8be21627807af2b0cc712443784cc0db",
    "../lib64/./libdemo.so//" to "7105d66eb39ba405a6f5252f84f4fee5bbfc7a1c035a934701d9abfc4d2ee7d2",
    "имя с пробелом" to "27128e80f68b9dd0fbe90bf2b3bf7438dccc1612a8fb3c7464eb55f7ee2a5610",
    "x".repeat(4095) to "deffa2b8b74b214c6f9b3fc3897854f5c1d7ab973da346509026a1032a4ece54",
)

private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
private fun read(data: ByteArray, mode: Int = LINK, size: Long = data.size.toLong()) =
    LinkTarget.read(mode, size, listOf(ByteBuffer.wrap(data)))
private fun link(text: String) = read(text.toByteArray())

private fun refused(what: String, reason: LinkReadReason, path: String? = null, block: () -> Any?) {
    val error = runCatching(block).exceptionOrNull() ?: error("accepted: $what")
    check(error is LinkReadRefusal && error.reason == reason && error.path == path && error.message == "link: $reason") {
        "$what: expected $reason at $path, got $error"
    }
}

// bin/tool holds the same four bytes as the target of bin/tool-link. Only the type tells them apart.
private fun entry(path: String, payload: Payload, mode: String = "0777") = Entry(path, Node(payload, ImageAttributes(mode, 0, 2000, LABEL)))
private val inventory = listOf(
    entry("", Payload.Directory, "0755"), entry("bin", Payload.Directory, "0750"), entry("bin/tool", Payload.Regular(4, TOOL), "0644"),
    entry("bin/tool-link", Payload.Symlink("tool")), entry("long", Payload.Symlink("x".repeat(4095))),
    entry("name", Payload.Symlink("имя с пробелом")), entry("sh", Payload.Symlink("/system/bin/sh")),
)

// The same tree as it is read and as an image. Neither is derived from the inventory.
private val reading = listOf("" to null, "bin" to null, "bin/tool" to null, "bin/tool-link" to link("tool"), "long" to link("x".repeat(4095)),
    "name" to link("имя с пробелом"), "sh" to link("/system/bin/sh"))
private fun node(path: String, mode: Int, data: String? = null, inline: Boolean = true) =
    NeutralNode("/$path", data?.run { NeutralBytes(toByteArray()) }, inline, label = LABEL, mode = mode and 0xfff, gid = 2000, link = mode == LINK)
private val nodes = listOf(node("", 0x1ed), node("bin", 0x1e8), node("bin/tool", 0x1a4, "tool"), node("bin/tool-link", LINK, "tool"),
    node("long", LINK, "x".repeat(4095), false), node("name", LINK, "имя с пробелом"), node("sh", LINK, "/system/bin/sh", false))

/** The bytes of that image and the places in them that a case changes, by the path of the inventory. */
private class Image {
    private val image = NeutralImage(nodes)
    val raw = image.bytes.array()
    val le: ByteBuffer = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

    fun inode(path: String) = image.inodeAt("/$path").toInt()
    /** In a block of its own, or behind the inode and its attributes. */
    fun data(path: String) = inode(path).let { if (le.getShort(it).toInt() == 0) le.getInt(it + 16) * BLOCK else it + 44 + (le.getShort(it + 2) - 1) * 4 }
    /** The entry that names it in its directory. */
    fun entry(path: String) = generateSequence(data(path.substringBeforeLast('/', ""))) { it + 12 }.first { le.getLong(it) == inode(path) / 32L }

    /** With a superblock checksum that fits the bytes as they are now. */
    fun sealed() = raw.also { le.putInt(SUPER + 4, paxReaderChecksum(it).toInt()) }
    fun read() = readPaxReaderImage(sealed())
}

private fun List<Pair<String, LinkTarget?>>.with(path: String, target: LinkTarget?): List<Pair<String, LinkTarget?>> {
    check(count { it.first == path } == 1) { "stale fixture path" }
    return map { if (it.first == path) path to target else it }
}

private fun links(image: PaxReaderImage, want: List<Entry> = inventory) =
    verifyLinks(want, image.entries.map { it.path.removePrefix("/") to it.link })

private fun refused(what: String, reason: PaxReaderReason, cause: String = "", change: Image.() -> Unit) {
    val error = runCatching { Image().apply(change).read() }.exceptionOrNull() ?: error("accepted: $what")
    check(error is PaxReaderRefusal && error.reason == reason && error.message.orEmpty().endsWith(cause)) {
        "$what: expected $reason $cause, got $error"
    }
}

private fun differs(
    what: String, reason: LinkReadReason, path: String, want: List<Entry> = inventory, change: Image.() -> Unit = {},
) {
    val read = Image().apply(change).read()
    val error = runCatching { links(read, want) }.exceptionOrNull() ?: error("accepted: $what")
    check(error is LinkReadRefusal && error.reason == reason && error.path == path) { "$what: expected $reason at $path, got $error" }
}

/** The comparison of whole trees, with the reading that PackHandoff makes of an image. */
private fun compare(image: Image): PackReadCompare.Report {
    val subject = PackReadCompare.Subject("demo01", "v0.0.1", PrepackTreeAudit.Binding("1a".repeat(32), "2b".repeat(32), "system"), "3c".repeat(32))
    val metadata = ImageMetadataWriter.VerifiedInventory(
        with(subject.binding) { ImageMetadataWriter.Binding(layoutId, baseArtifactSha256, partition) },
        inventory.map { (path, node) -> ImageMetadataWriter.VerifiedNode(path, when (node.payload) {
            Payload.Directory -> ImageMetadataWriter.Kind.DIRECTORY
            is Payload.Regular -> ImageMetadataWriter.Kind.REGULAR
            is Payload.Symlink -> ImageMetadataWriter.Kind.SYMLINK
        }, 0uL) }, setOf("demo_file"))
    return PackReadCompare.compare(PackReadCompare.Reference(subject, inventory, metadata),
        PackHandoff.readback(image.sealed(), "system").copy(imageSha256 = subject.imageSha256))
}

private val cases = linkedMapOf<String, () -> Unit>(
    "exact" to {
        for ((text, sha256) in digests) {
            val target = link(text)
            check(target.text == text && target.sha256 == sha256 && target.bytes().contentEquals(text.toByteArray())) { text.take(40) }
        }
        check(link("tool") == link("tool") && link("tool") != link("tool/"))
    },
    // Accepted as they are: byte order mark, composed and decomposed letter, surrounding spaces, dots.
    "unnormalised" to {
        val stored = listOf(bytes(0xef, 0xbb, 0xbf, 0x61), bytes(0xc3, 0xa9), bytes(0x65, 0xcc, 0x81),
            bytes(0x20, 0x61, 0x20), bytes(0x2e), bytes(0x2e, 0x2e), bytes(0x2f), bytes(0xf0, 0x9f, 0x94, 0x97))
        val targets = stored.map { data -> read(data).also { check(it.bytes().contentEquals(data)) } }
        check(targets.toSet().size == stored.size && targets.map { it.sha256 }.toSet().size == stored.size)
    },
    "pieces" to {
        val image = "..too....l/x..".toByteArray()
        val pieces = listOf(ByteBuffer.wrap(image, 2, 3), ByteBuffer.wrap(image, 5, 0).asReadOnlyBuffer(),
            ByteBuffer.allocateDirect(3).put(image, 9, 3).flip())
        repeat(2) { check(LinkTarget.read(LINK, 6, pieces) == link("tool/x")) { "positions were moved" } }
        check(LinkTarget.read(LINK, 6, pieces.reversed()) == link("l/xtoo")) { "file order" }
    },
    "isolated" to {
        val data = "tool".toByteArray()
        val target = read(data)
        data.fill(0x78)
        target.bytes().fill(0x78)
        check(target.bytes().contentEquals("tool".toByteArray()) && target.sha256 == TOOL)
    },
    "node-types" to {
        for (type in 0..0xf) for (permissions in listOf(0, 0x1ff, 0xfff)) {
            val mode = (type shl 12) or permissions
            if (type == 0xa) check(read("tool".toByteArray(), mode) == link("tool"))
            else refused("type $type", TYPE) { read("tool".toByteArray(), mode) }
        }
        for (mode in listOf(0x1a1ff, 0x7000a1ff, -1, LINK or Int.MIN_VALUE)) refused("mode $mode", TYPE) { read("tool".toByteArray(), mode) }
    },
    "empty" to {
        refused("empty", EMPTY) { read(ByteArray(0)) }
        refused("no pieces", EMPTY) { LinkTarget.read(LINK, 0, emptyList()) }
        refused("size zero with data", EMPTY) { read("tool".toByteArray(), size = 0) }
        refused("size without data", SIZE) { LinkTarget.read(LINK, 4, emptyList()) }
    },
    "damaged-size" to {
        for (size in listOf(3L, 5L, 4095L)) refused("size $size", SIZE) { read("tool".toByteArray(), size = size) }
        // The last one equals four in its low 32 bits.
        for (size in listOf(-1L, Long.MIN_VALUE, 4096L, Long.MAX_VALUE, (1L shl 32) + 4)) {
            refused("size $size", LIMIT) { read("tool".toByteArray(), size = size) }
        }
        refused("4096 bytes", LIMIT) { read(ByteArray(4096) { 0x78 }) }
    },
    "ambiguous-nul" to {
        for (text in listOf("\u0000", "\u0000tool", "to\u0000ol", "tool\u0000")) refused("NUL", NUL) { link(text) }
    },
    "ambiguous-text" to {
        val broken = mapOf(
            "lone byte" to bytes(0x61, 0xff), "lone continuation" to bytes(0x80), "cut sequence" to bytes(0x61, 0xc3),
            "overlong slash" to bytes(0xc0, 0xaf), "overlong NUL" to bytes(0xc0, 0x80), "surrogate" to bytes(0xed, 0xa0, 0x80),
            "beyond Unicode" to bytes(0xf4, 0x90, 0x80, 0x80), "replacement" to bytes(0xef, 0xbf, 0xbd),
            "newline" to bytes(0x61, 0x0a), "tab" to bytes(0x09, 0x61), "DEL" to bytes(0x7f), "C1 control" to bytes(0xc2, 0x85),
        )
        for ((what, data) in broken) refused(what, TEXT) { read(data) }
    },
    "match" to {
        val want = mapOf("bin/tool-link" to link("tool"), "long" to link("x".repeat(4095)), "name" to link("имя с пробелом"), "sh" to link("/system/bin/sh"))
        check(verifyLinks(inventory, reading) == want)
        check(verifyLinks(inventory.reversed(), reading.reversed()) == want)
        check(verifyLinks(inventory.take(3), reading.take(3)).isEmpty())
    },
    "match-target" to {
        for (other in listOf("too", "tools", "Tool", "./tool", "tool/", " tool", "tool ", "/system/bin/sh")) {
            refused("target $other", TARGET, "bin/tool-link") { verifyLinks(inventory, reading.with("bin/tool-link", link(other))) }
        }
        val composed = inventory.map { if (it.path == "sh") entry("sh", Payload.Symlink("\u00e9")) else it }
        check(verifyLinks(composed, reading.with("sh", link("\u00e9"))).size == 4)
        refused("decomposed", TARGET, "sh") { verifyLinks(composed, reading.with("sh", link("e\u0301"))) }
        // An unpaired surrogate must not be replaced on the way to a comparison.
        val lone = inventory.map { if (it.path == "sh") entry("sh", Payload.Symlink("\ud800")) else it }
        refused("lossy", TARGET, "sh") { verifyLinks(lone, reading.with("sh", link("?"))) }
    },
    "match-kind" to {
        refused("file read as link", KIND, "bin/tool") { verifyLinks(inventory, reading.with("bin/tool", link("tool"))) }
        refused("directory read as link", KIND, "bin") { verifyLinks(inventory, reading.with("bin", link("tool"))) }
        refused("link read as another node", KIND, "bin/tool-link") { verifyLinks(inventory, reading.with("bin/tool-link", null)) }
    },
    "match-missing-extra" to {
        refused("missing", MISSING, "sh") { verifyLinks(inventory, reading.dropLast(1)) }
        refused("extra", EXTRA, "sh2") { verifyLinks(inventory, reading + ("sh2" to link("tool"))) }
        refused("moved", EXTRA, "SH") { verifyLinks(inventory, reading.dropLast(1) + ("SH" to link("/system/bin/sh"))) }
        refused("absolute key", EXTRA, "/sh") { verifyLinks(inventory, reading.dropLast(1) + ("/sh" to link("/system/bin/sh"))) }
    },
    "match-incomplete" to {
        refused("no inventory", INVENTORY) { verifyLinks(emptyList(), reading) }
        refused("inventory without root", INVENTORY) { verifyLinks(inventory.drop(1), reading) }
        refused("inventory with a link as root", INVENTORY) { verifyLinks(inventory.drop(1) + entry("", Payload.Symlink("bin")), reading) }
        refused("repeated inventory entry", INVENTORY) { verifyLinks(inventory + inventory.last(), reading) }
        refused("two targets in the inventory", INVENTORY) { verifyLinks(inventory + entry("sh", Payload.Symlink("tool")), reading) }
        refused("no reading", READING) { verifyLinks(inventory, emptyList()) }
        refused("reading without root", READING) { verifyLinks(inventory, reading.drop(1)) }
        refused("link as root", READING) { verifyLinks(inventory, reading.with("", link("bin"))) }
        refused("repeated reading", READING) { verifyLinks(inventory, reading + reading.last()) }
        refused("two readings of one path", READING) { verifyLinks(inventory, reading + ("sh" to null)) }
    },

    // The same in an image: what the reader makes of it, and what the inventory says about that.
    "read" to {
        val read = Image().read()
        val entries = read.entries.associateBy { it.path }
        check(links(read).keys == setOf("bin/tool-link", "long", "name", "sh") && entries.size == nodes.size)
        // Equal bytes in a file and in a link: the digest of file data stays null for the link, and the other way round.
        val file = entries.getValue("/bin/tool")
        val link = entries.getValue("/bin/tool-link")
        check(file.type == PaxReaderType.FILE && file.sha256 == TOOL && file.link == null)
        val target = checkNotNull(link.link)
        check(link.type == PaxReaderType.SYMLINK && link.sha256 == null && target.sha256 == TOOL && target.text == "tool")
        check(link.mode == 0x1ff && link.links == 1 && link.size == 4L && link.layout == 2 && link.label == LABEL)
        val long = entries.getValue("/long")
        check(long.link?.sha256 == digests["x".repeat(4095)] && long.size == 4095L && long.layout == 0)
        check(entries.values.filter { it.type == PaxReaderType.DIRECTORY }.all { it.link == null && it.sha256 == null })
    },
    "handover" to {
        compare(Image()).requireExact()
        val report = compare(Image().apply { raw[data("bin/tool-link")] = 0x54 })
        val difference = report.differences.single()
        check(difference.path == "bin/tool-link" && difference.field == PackReadCompare.Field.LINK_TARGET &&
            difference.expected == "tool" && difference.actual == "Tool") { report.summary() }
    },
    "changed-target" to {
        differs("inline", TARGET, "bin/tool-link") { raw[data("bin/tool-link")] = 0x54 }
        // The superblock checksum does not cover later blocks, so only the inventory can notice this one.
        differs("block", TARGET, "sh") { raw[data("sh") + 1] = 0x53 }
    },
    "types" to {
        val at = "bin/tool-link"
        refused("link inode listed as a file", PaxReaderReason.ENTRY_TYPE) { le.put(entry(at) + 10, 1) }
        refused("file inode listed as a link", PaxReaderReason.ENTRY_TYPE) { le.putShort(inode(at) + 4, 0x81ff.toShort()) }
        differs("consistent file instead of a link", KIND, at) {
            le.put(entry(at) + 10, 1).putShort(inode(at) + 4, 0x81ff.toShort())
        }
        differs("consistent link instead of a file", KIND, "bin/tool") {
            le.put(entry("bin/tool") + 10, 7).putShort(inode("bin/tool") + 4, 0xa1ff.toShort())
        }
        // Telling nodes apart by a missing file digest would take this link for the directory of the inventory.
        differs("link instead of an empty directory", KIND, "sh",
            inventory.map { if (it.path == "sh") entry("sh", Payload.Directory) else it })
        for (type in (0..0xf) - listOf(4, 8, 0xa)) {
            refused("type $type", PaxReaderReason.INODE_TYPE) { le.putShort(inode(at) + 4, (type shl 12 or 0x1ff).toShort()) }
        }
    },
    "damaged" to {
        val at = "bin/tool-link"
        fun size(path: String, value: Int): Image.() -> Unit = { le.putInt(inode(path) + 8, value) }
        refused("empty inline", PaxReaderReason.DATA_LAYOUT, change = size(at, 0))
        refused("empty in a block", PaxReaderReason.DATA_LAYOUT, change = size("sh", 0))
        refused("one byte less", PaxReaderReason.UNACCOUNTED, change = size(at, 3))
        refused("one byte more", PaxReaderReason.LINK, "/$at target NUL", size(at, 5))
        refused("one byte less in a block", PaxReaderReason.UNACCOUNTED, change = size("sh", 13))
        refused("one byte more in a block", PaxReaderReason.LINK, "/sh target NUL", size("sh", 15))
        refused("whole block", PaxReaderReason.LINK, "/long target LIMIT") { le.putInt(inode("long") + 8, BLOCK).put(data("long") + 4095, 0x78) }
        refused("block of another link", PaxReaderReason.OVERLAP) { le.putInt(inode("sh") + 16, data("long") / BLOCK) }
        refused("block outside", PaxReaderReason.DATA_LAYOUT) { le.putInt(inode("sh") + 16, 99) }
        refused("second name", PaxReaderReason.LINKS) { le.putShort(inode(at) + 6, 2) }
    },
    "ambiguous" to {
        for (path in listOf("bin/tool-link", "sh")) {
            refused("NUL in $path", PaxReaderReason.LINK, "/$path target NUL") { raw[data(path) + 2] = 0 }
            refused("broken UTF-8 in $path", PaxReaderReason.LINK, "/$path target TEXT") { raw[data(path) + 2] = -1 }
            refused("newline in $path", PaxReaderReason.LINK, "/$path target TEXT") { raw[data(path) + 2] = 10 }
        }
    },
)

/** Argument: "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    val selected = if (args.single() == "all") cases.keys.toList() else args.single().split(',')
    require(selected.distinct().size == selected.size && selected.all { it in cases }) { "unknown or repeated case" }
    val passed = mutableListOf<String>()
    for (name in selected) {
        cases.getValue(name)()
        println("LINKREAD $name ok")
        passed += name
    }
    println("LINKREAD ${selected.size}/${cases.size} cases on neutral bytes and images in memory")
    GateReceipt.asked()?.write(cases.keys, passed)
}
