// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.ext4reader

import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.Here
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.Registry
import org.lumen.imageplan.digest
import org.lumen.imageplan.inputreceipt.InputReceipt
import org.lumen.imageplan.inputreceipt.InputReceiptIssue
import org.lumen.imageplan.inputreceipt.InputReceiptPart
import org.lumen.imageplan.inputreceipt.InputReceiptProblem
import org.lumen.imageplan.inputreceipt.InputRevision
import org.lumen.imageplan.inputreceipt.InputSubject
import org.lumen.imageplan.inputreceipt.InputUse
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.inputreceipt.PresentedInput
import org.lumen.imageplan.inputreceipt.RefusedInput
import org.lumen.imageplan.inputreceipt.RevisionRecord
import org.lumen.imageplan.inputreceipt.SourceInput
import org.lumen.imageplan.inputreceipt.UseRecord
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.largeio.LargeFileReason
import org.lumen.imageplan.largeio.LargeFileRefusal
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.paxreader.PaxReaderArray
import org.lumen.imageplan.paxreader.PaxReaderFile
import org.lumen.imageplan.paxreader.PaxReaderSource
import paxstream.PaxStreamDocuments

private class Damage(val image: String, val expected: String, val change: Ext4Edit.() -> Unit)

/** plain has no checksums behind the group descriptors, so every damage reaches the check that is meant. */
private fun plain(expected: String, change: Ext4Edit.() -> Unit) = Damage("plain", expected, change)

private fun Ext4Lab.all(vararg damages: Damage) {
    for (damage in damages) refused(damage.expected, image(damage.image).edited(damage.change))
    println("  ${damages.size} refusals")
}

private fun census(vararg nodes: Pair<String, Payload>) = Ext4Census("0".repeat(64), 1, java.util.UUID(0, 0), 1, nodes.map { (path, payload) ->
    Ext4Node(path, Node(payload, ImageAttributes("0755", 0, 0, null)), Capability.Absent, 1, 1)
})
private val folder = Payload.Directory
private val empty = Payload.Regular(0, digest(""))

/** Runs a complete read of [image] and requires that a refusal leaves nothing behind. */
private fun Ext4Lab.nothingLeft(expected: String, image: Path, sha: String, limits: Ext4Limits = Ext4Limits()) {
    val parent = fresh()
    refused(expected) { BaseTree.read(image, sha, parent.resolve("base"), limits) }
    check(Files.list(parent).use { it.toList() }.isEmpty()) { "left behind after $expected" }
}

class Ext4ReadTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { Ext4Lab(Here.ext4, scratch.toRealPath(), Here.teachingTables) }

    // The whole way for every image. The expected census and tree come from the list that the image was made of.
    @Test fun golden(): Unit = lab.run {
        check(names == listOf("plain", "sums", "names", "short", "shared", "groups"))
        for (name in names - "short") {
            val image = image(name)
            val base = fresh().resolve("base")
            val census = BaseTree.read(file(image.raw), sum(image.raw), base)
            val written = Files.readAllBytes(base.resolve("census.tsv"))
            check(written.contentEquals(image.census)) { "$name:\n${String(written)}" }
            check(Ext4Census.decode(image.census) == census && structure(image.raw).lines().size == census.nodes.size + 1)
            check(Files.list(base).use { all -> all.map { "${it.fileName}" }.toList() }.toSet() == setOf("tree", "census.tsv"))
            check(PosixFilePermissions.toString(Files.getPosixFilePermissions(base)) == "rwx------")
            val left = image.rows.filter { it[0] == "node" }.associateByTo(mutableMapOf()) { if (it[1] == ".") "" else it[1] }
            Files.walk(base.resolve("tree")).use { paths ->
                for (path in paths) {
                    val row = checkNotNull(left.remove("${base.resolve("tree").relativize(path)}")) { "$path is new" }
                    if (Files.isSymbolicLink(path)) check(row[2] == "symlink" && "->${Files.readSymbolicLink(path)}" == row[11])
                    else {
                        val mode = PosixFilePermissions.toString(Files.getPosixFilePermissions(path, NOFOLLOW_LINKS))
                        if (Files.isDirectory(path)) check(row[2] == "directory" && mode == "rwxr-xr-x")
                        else check(row[2] == "regular" && mode == "rw-r--r--" && sum(Files.readAllBytes(path)) == row[11] && Files.size(path) == row[10].toLong())
                    }
                }
            }
            check(left.isEmpty()) { "missing ${left.keys}" }
            println("  $name ${census.nodes.size} nodes")
        }
    }

    // A base that is there is not read again, and the one before it goes.
    @Test fun current(): Unit = lab.run {
        val (old, new) = image("plain") to image("names")
        val base = fresh().resolve("base")
        fun ask(raw: ByteArray) = BaseTree.current(file(raw), sum(raw), base)
        ask(old.raw)
        val first = Files.getAttribute(base, "unix:ino")
        ask(old.raw)
        check(Files.getAttribute(base, "unix:ino") == first) { "read twice" }
        ask(new.raw)
        check(Files.readAllBytes(base.resolve("census.tsv")).contentEquals(new.census))
        check(Files.walk(base.resolve("tree")).use { it.count() } == Ext4Census.decode(new.census).nodes.size.toLong()) { "something of the other image is left" }
    }

    // 4 GiB and five bytes, of which three are stored. The tree of this image is not written.
    @Test fun long(): Unit = lab.run {
        val image = image("short")
        val sha = sum(image.raw)
        fun read(limits: Ext4Limits) = LargeFile.open(file(image.raw)).use { file ->
            Ext4Reader(PaxReaderFile(file), limits).let { BaseTree.census(it, it.read(), sha, file.size) }
        }
        check(read(Ext4Limits(content = 5L shl 30)).encode().contentEquals(image.census))
        refused("LIMIT: long of 4294967301 bytes: more than 4294967296 bytes in files") { read(Ext4Limits()) }
        nothingLeft("LIMIT: long of 4294967301 bytes: more than 4294967296 bytes in files", file(image.raw), sha)
    }

    @Test fun superblock(): Unit = lab.run {
        all(
            plain("MAGIC: not ext4") { short(head(0x38), 0xef52) },
            plain("SUPERBLOCK: revision 0") { int(head(0x4c), 0) },
            plain("SUPERBLOCK: creator system 1") { int(head(0x48), 1) },
            plain("SUPERBLOCK: block size exponent 0") { int(head(0x18), 0) },
            plain("SUPERBLOCK: cluster size exponent 3") { int(head(0x1c), 3) },
            plain("SUPERBLOCK: first data block 1") { int(head(0x14), 1) },
            plain("SUPERBLOCK: inode size 512") { short(head(0x58), 512) },
            plain("SUPERBLOCK: block count 0") { int(head(4), 0) },
            plain("SUPERBLOCK: block count 4294967295") { int(head(4), -1) },
            plain("SUPERBLOCK: blocks per group 0") { int(head(0x20), 0) },
            plain("SUPERBLOCK: inodes per group 0") { int(head(0x28), 0) },
            plain("SUPERBLOCK: inode count 65") { int(head(0), 65) },
            plain("SUPERBLOCK: first inode 1") { int(head(0x54), 1) },
            plain("SUPERBLOCK: descriptor size 48") { short(head(0xfe), 48) },
            plain("STATE: state 0") { short(head(0x3a), 0) },
            plain("STATE: state 3") { short(head(0x3a), 3) },
            plain("STATE: 1 errors recorded") { int(head(0x194), 1) },
            plain("STATE: orphan inodes left") { int(head(0xe8), 12) },
            plain("SIZE: truncated: 1048576 bytes for 257 blocks") { int(head(4), 257) },
        )
        val raw = image("plain").raw
        refused("SIZE: truncated: 1044480 bytes for 256 blocks", raw.copyOf(raw.size - PAGE))
        refused("SIZE: truncated: 1048575 bytes for 256 blocks", raw.copyOf(raw.size - 1))
        for (size in listOf(0, 1024, 2048, 2 * PAGE - 1)) refused("SIZE: $size bytes hold no file system", raw.copyOf(size))
        // What follows the file system is reported by its length and not read.
        val longer = raw.copyOf(raw.size + PAGE + 1)
        check(structure(longer) == structure(raw))
        BaseTree.read(file(longer), sum(longer), fresh().resolve("base")).run { check(bytes == raw.size.toLong() && imageBytes == longer.size.toLong()) }
    }

    // Every bit of the three words. A name that is missing in the reader would be reported as unknown.
    @Test fun features(): Unit = lab.run {
        val accepted = mapOf(0x5c to setOf(2, 3, 4, 5), 0x60 to setOf(1, 6, 7, 9, 13), 0x64 to setOf(0, 1, 3, 4, 5, 6, 10, 12, 14))
        val titles = mapOf(0x5c to "compatible", 0x60 to "incompatible", 0x64 to "read-only")
        val some = mapOf(0x60 to mapOf(0 to "compression", 2 to "needs_recovery", 3 to "journal_dev", 4 to "meta_bg", 8 to "mmp", 10 to "ea_inode",
            14 to "large_dir", 15 to "inline_data", 16 to "encrypt", 17 to "casefold", 5 to "unknown bit 5", 31 to "unknown bit 31"),
            0x64 to mapOf(8 to "quota", 9 to "bigalloc", 13 to "project", 15 to "verity", 16 to "orphan_present", 30 to "unknown bit 30"),
            0x5c to mapOf(10 to "fast_commit", 12 to "orphan_file", 20 to "unknown bit 20"))
        var refused = 0
        for ((at, bits) in accepted) for (bit in (0..31) - bits) {
            val raw = image("plain").edited { int(head(at), u32(head(at)) or (1 shl bit)) }
            val said = checkNotNull(runCatching { structure(raw) }.exceptionOrNull()) { "bit $bit at $at accepted" }.message!!
            check(said.startsWith("FEATURE: ${titles[at]} feature ") && some.getValue(at)[bit].let { it == null || said.endsWith(" $it") }) { said }
            refused++
        }
        println("  $refused bits refused")
        all(
            plain("FEATURE: without extent or filetype") { int(head(0x60), 0x40) },
            plain("FEATURE: without extent or filetype") { int(head(0x60), 0x02) },
            plain("FEATURE: contradicting checksum features") { int(head(0x60), 0x2042) },
            plain("FEATURE: contradicting checksum features") { int(head(0x64), u32(head(0x64)) or 0x400) },
            Damage("sums", "SUPERBLOCK: checksum type 2") { byte(head(0x175), 2) },
        )
        // Read-only and a clean journal change nothing.
        check(structure(image("plain").edited { int(head(0x64), u32(head(0x64)) or 0x1000); int(head(0x5c), u32(head(0x5c)) or 4) }) == structure(image("plain").raw))
    }

    // One byte in every structure that has a checksum, in images where nothing else is wrong.
    @Test fun checksums(): Unit = lab.run {
        fun sums(what: String, change: Ext4Edit.() -> Unit) = Damage("sums", "CHECKSUM: $what", change)
        fun names(what: String, change: Ext4Edit.() -> Unit) = Damage("names", "CHECKSUM: $what", change)
        all(
            plain("CHECKSUM: group 0") { flip(group(0x0c)) },
            sums("superblock") { flip(head(0x200)) }, sums("superblock") { flip(head(0x3fc)) },
            sums("group 0") { flip(group(0x0c)) }, sums("group 0") { flip(group(0x3c)) },
            sums("group 0 block bitmap") { flip(u32(group(0)) * PAGE + 200) },
            sums("group 0 inode bitmap") { flip(u32(group(4)) * PAGE + 7) },
            sums("one inode 27") { flip(inode("one") + 0x10) }, sums("one inode 27") { flip(inode("one") + 0x82) }, sums("/ inode 2") { flip(inode(".") + 0x80 + 60) },
            sums("pieces extent node") { flip(node("pieces") * PAGE + 200) },
            sums("/etc directory block") { flip(block("etc") * PAGE + 100) },
            sums("/etc directory block") { flip(block("etc") * PAGE + PAGE - 5) },
            sums("bin/tool attribute block") { flip(u32(inode("bin/tool") + 0x68) * PAGE + 1000) },
            names("group 0") { flip(group(4)) }, names("/names hash tree") { flip(block("names") * PAGE + 0x28) },
            names("/names directory block") { flip(block("names", 1) * PAGE + 9) }, names("superblock") { flip(head(0x68)) },
        )
        // The UUID of this image is not the source of its checksums. Only the stored seed is.
        check(image("names").rows[3][2] != image("sums").rows[3][2])
    }

    @Test fun groups(): Unit = lab.run {
        fun bare(expected: String, change: Ext4Edit.() -> Unit) = plain(expected) { bare(); short(group(0x12), 0); change() }
        check(structure(image("plain").edited { bare(); short(group(0x12), 0) }) == structure(image("plain").raw))
        all(
            bare("OUT_OF_BOUNDS: group 0 block bitmap at block 256+1 of 256") { int(group(0), 256) },
            bare("OUT_OF_BOUNDS: group 0 inode table at block 253+4 of 256") { int(group(8), 253) },
            bare("OUT_OF_BOUNDS: group 0 inode bitmap at block 0+1 of 256") { int(group(4), 0) },
            bare("OVERLAP: group 0 inode bitmap at block 1+1") { int(group(4), 1) },
            bare("OVERLAP: group 0 inode table at block 2+4") { int(group(8), 2) },
            bare("GROUP: group 0 flags 1") { short(group(0x12), 1) },
            bare("GROUP: group 0 flags 8") { short(group(0x12), 8) },
        )
    }

    // Most inodes and blocks of a real image are behind the first group, and most of its data is behind the first 64 KiB of an extent.
    @Test fun severalGroups(): Unit = lab.run {
        fun groups(expected: String, change: Ext4Edit.() -> Unit) = Damage("groups", expected, change)
        fun Ext4Edit.used(group: Int, at: Int) = raw.fill(-1, u32(group(at, group)) * PAGE, u32(group(at, group)) * PAGE + 32)
        val image = image("groups")
        // What the golden case covers with this image, so that another image cannot take its place unnoticed.
        image.edited {
            check(listOf("a", "d/40", "shifted").map { (number(it) - 1) / u32(head(0x28)) } == listOf(0, 1, 2))
            for ((path, logical) in listOf("long" to 0, "shifted" to 5)) {
                val entry = extent(path)
                check(u16(entry - 10) == 1 && u32(entry) == logical && u16(entry + 4) * PAGE > 2 * LargeFile.WINDOW && u32(entry + 8) > u32(head(0x20))) { path }
            }
        }
        // The flags of group 2 say that its map of blocks holds nothing, and those of group 3 say it of its map of inodes.
        check(structure(image.edited { used(3, 4) }) == structure(image.raw))
        all(
            groups("ALLOCATION: d/40 data at block 600+1 is free in the bitmap") { used(2, 0); int(extent("d/40") + 8, 600) },
            groups("ALLOCATION: d/40 data at block 400+1 is free in the bitmap") { int(extent("d/40") + 8, 400) },
            groups("ALLOCATION: d/40 inode 80 is free in the bitmap") { int(record("d", "40"), 80) },
            groups("CHECKSUM: group 2") { flip(group(0x0c, 2)) },
            groups("GROUP: group 2: 33 unused inodes") { short(group(0x1c, 2), 33); seal(2) },
            groups("GROUP: group 2: inode 10 used and unused") { short(group(0x1c, 2), 22); seal(2) },
        )
    }

    @Test fun extents(): Unit = lab.run {
        all(
            plain("OUT_OF_BOUNDS: block data at block 256+1 of 256") { int(extent("block") + 8, 256) },
            plain("OUT_OF_BOUNDS: block data at block 0+1 of 256") { int(extent("block") + 8, 0) },
            plain("OUT_OF_BOUNDS: block data at block 281474976710655+1 of 256") { int(extent("block") + 8, -1); short(extent("block") + 6, -1) },
            plain("OUT_OF_BOUNDS: etc/more data at block 255+2 of 256") { int(extent("etc/more") + 8, 255) },
            plain("EXTENT: block extent 0+2 between 0 and 1") { short(extent("block") + 4, 2) },
            plain("EXTENT: block extent 0+0 between 0 and 1") { short(extent("block") + 4, 0) },
            plain("EXTENT: block extent 1+1 between 0 and 1") { int(extent("block"), 1) },
            plain("EXTENT: unwritten extent 0+3 between 1 and 5") { int(extent("unwritten") + 12, 0) },
            plain("OVERLAP: block data at block 4+1") { int(extent("block") + 8, 4) },
            plain("OVERLAP: one data at block 17+1") { int(extent("one") + 8, block("block")) },
            plain("ALLOCATION: block data at block 200+1 is free in the bitmap") { int(extent("block") + 8, 200) },
            plain("EXTENT: block extent root 0 of depth 0") { short(extent("block") - 12, 0) },
            plain("EXTENT: block extent root 62218 of depth 6") { short(extent("block") - 6, 6) },
            plain("EXTENT: block extent node with 5 entries of 4") { short(extent("block") - 10, 5) },
            plain("EXTENT: block extent node with 5 entries of 5") { short(extent("block") - 10, 5); short(extent("block") - 8, 5) },
            plain("EXTENT: pieces extent node with 0 entries of 4") { short(extent("pieces") - 10, 0) },
            plain("EXTENT: pieces extent node with 0 entries of 340") { short(node("pieces") * PAGE + 2, 0) },
            plain("EXTENT: pieces extent node with 10 entries of 341") { short(node("pieces") * PAGE + 4, 341) },
            plain("EXTENT: pieces extent index 19 between 0 and 19") { int(extent("pieces"), 19) },
            plain("EXTENT: pieces extent 0+1 between 1 and 19") { int(extent("pieces"), 1) },
            plain("EXTENT: pieces extent 0+1 between 5 and 19") { int(node("pieces") * PAGE + 24, 4) ; int(node("pieces") * PAGE + 36, 0) },
            plain("EXTENT: block has a block map") { int(inode("block") + 0x20, 0) },
            plain("EXTENT: bin has a block map") { int(inode("bin") + 0x20, 0) },
            // A cycle: the node names itself. Either the depth does not fit or the block has an owner already.
            plain("EXTENT: pieces extent node 62218 of depth 1 below 1") {
                val node = node("pieces") * PAGE
                short(node + 2, 1); short(node + 6, 1); int(node + 16, node("pieces"))
            },
            plain("OVERLAP: pieces extent node at block 31+1") {
                val node = node("pieces") * PAGE
                short(extent("pieces") - 6, 2); short(node + 2, 1); short(node + 6, 1); int(node + 16, node("pieces")); int(node + 20, 0)
            },
            plain("OUT_OF_BOUNDS: pieces extent node at block 256+1 of 256") { int(extent("pieces") + 4, 256) },
            plain("OVERLAP: pieces data at block 31+1") { int(node("pieces") * PAGE + 20, node("pieces")) },
            Damage("shared", "OVERLAP: a data at block 4+2") { int(extent("a") + 8, 4) },
            Damage("shared", "OVERLAP: b data at block 11+2") { int(head(0x64), u32(head(0x64)) and 0x4000.inv()) },
        )
    }

    // The journal has no name, so only its inode says which blocks are taken. The checksums of this image are taken away first.
    @Test fun journal(): Unit = lab.run {
        fun bare(expected: String, change: Ext4Edit.() -> Unit) = Damage("sums", expected) { int(head(0x64), u32(head(0x64)) and 0x400.inv()); change() }
        val blocks = mutableListOf<Int>()
        image("sums").edited {
            check(u32(head(0x5c)) and 4 != 0 && u32(head(0xe0)) == 8 && u32(inode(8) + 4) == 1024 * PAGE)
            blocks += listOf(5, 1023).map { block(8, it) }
        }
        check(structure(image("sums").edited(bare("") {}.change)) == structure(image("sums").raw))
        all(
            bare("OVERLAP: one data at block ${blocks[0]}+1") { int(extent("one") + 8, blocks[0]) },
            bare("OVERLAP: one data at block ${blocks[1]}+1") { int(head(0x64), u32(head(0x64)) or 0x4000); int(extent("one") + 8, blocks[1]) },
            bare("OVERLAP: the journal data at block 1+9") { int(extent(8) + 8, 1) },
            bare("SUPERBLOCK: journal inode 9") { int(head(0xe0), 9) },
            bare("INODE: the journal is deleted") { short(inode(8) + 0x1a, 0) },
            Damage("sums", "CHECKSUM: the journal inode 8") { flip(inode(8) + 0x10) },
        )
        // Its length is bounded in the same way and is none of the content of the tree.
        Ext4Reader(PaxReaderArray(image("sums").raw), Ext4Limits(content = 1024L * PAGE)).read()
        refused("LIMIT: the journal of 4194304 bytes: more than 4194303 bytes in files", image("sums").raw, Ext4Limits(content = 1024L * PAGE - 1))
    }

    @Test fun inodes(): Unit = lab.run {
        all(*listOf(4 to "immutable", 11 to "encrypted", 20 to "verity", 21 to "ea_inode", 28 to "inline_data", 30 to "casefold", 9 to "unknown bit 9")
            .map { (bit, name) -> plain("INODE_FLAG: one flag $name") { int(inode("one") + 0x20, 0x80000 or (1 shl bit)) } }.toTypedArray())
        // A pipe, both devices, a socket and three numbers that stand for nothing.
        all(*listOf(0x1000, 0x2000, 0x6000, 0xc000, 0, 0x3000, 0xf000)
            .map { kind -> plain("INODE_TYPE: one mode ${(kind or 0x180).toString(8)}") { short(inode("one"), kind or 0x180) } }.toTypedArray())
        all(
            plain("INODE_TYPE: the root is no directory") { short(inode("."), 0x81ed) },
            plain("INODE_FLAG: one is no directory and has a hash tree") { int(inode("one") + 0x20, 0x81000) },
            plain("INODE: one is deleted") { int(inode("one") + 0x14, 1) },
            plain("INODE: one is deleted") { short(inode("one") + 0x1a, 0) },
            plain("INODE: one owner 4294902760:1000") { short(inode("one") + 0x78, 0xffff) },
            plain("INODE: one size") { int(inode("one") + 0x6c, Int.MIN_VALUE) },
            plain("LIMIT: one of 9223372032559808515 bytes: more than 4294967296 bytes in files") { int(inode("one") + 0x6c, Int.MAX_VALUE) },
            plain("LIMIT: none of 33558528 bytes: more than 33554432 bytes in directories") { int(inode("none") + 4, 33558528) },
            plain("INODE: one 2 extra bytes") { short(inode("one") + 0x80, 2) },
            plain("INODE: one 132 extra bytes") { short(inode("one") + 0x80, 132) },
            plain("LINKS: inode 27 links 2, found 1") { short(inode("one") + 0x1a, 2) },
            plain("LINKS: inode 13 links 1, found 2") { short(inode("bin/first") + 0x1a, 1) },
            plain("LINKS: /bin links 3, expected 2") { short(inode("bin") + 0x1a, 3) },
            plain("LINKS: /bin links 1, expected 2") { short(inode("bin") + 0x1a, 1) },
        )
        refused("LIMIT: one of 4294967299 bytes: more than 4294967296 bytes in files", image("plain").edited { int(inode("one") + 0x6c, 1) })
    }

    @Test fun directories(): Unit = lab.run {
        fun rename(name: String, to: String): Ext4Edit.() -> Unit = { record(".", name).let { byte(it + 6, to.length); text(it + 8, to) } }
        all(
            plain("DIRECTORY: / record of 0 bytes at 0") { short(block(".") * PAGE + 4, 0) },
            plain("DIRECTORY: / record of 0 bytes at 44") { short(record(".", "bin") + 4, 0) },
            plain("DIRECTORY: / record of 8 bytes at 44") { short(record(".", "bin") + 4, 8) },
            plain("DIRECTORY: / record of 14 bytes at 44") { short(record(".", "bin") + 4, 14) },
            plain("DIRECTORY: / record of 65532 bytes at 44") { short(record(".", "bin") + 4, 65532) },
            plain("DIRECTORY: / record of 0 bytes at 4088") { short(record(".", "bin") + 4, 4044); int(block(".") * PAGE + 4092, 12) },
            plain("DIRECTORY: / name of 5 bytes in a record of 12") { byte(record(".", "bin") + 6, 5) },
            plain("DIRECTORY: / name of 0 bytes in a record of 12") { byte(record(".", "bin") + 6, 0) },
            plain("ENTRY_NAME: / unsupported name", rename("one", "o/e")), plain("ENTRY_NAME: / unsupported name", rename("one", "/")),
            plain("ENTRY_NAME: / unsupported name", rename("one", "..")), plain("ENTRY_NAME: / unsupported name", rename("one", ".")),
            plain("ENTRY_NAME: / unsupported name", rename("one", "o\u0000e")), plain("ENTRY_NAME: / unsupported name", rename("one", "o\ne")),
            plain("ENTRY_NAME: / unsupported name", rename("one", "\u00e9")), plain("ENTRY_NAME: / has bin twice", rename("one", "bin")),
            // The first one is a cycle, the second one a second name.
            plain("REVISITED: etc/more inode 18: second name of a directory") { record("etc", "more").let { int(it, 18); byte(it + 7, 2) } },
            plain("REVISITED: none inode 12: second name of a directory") { int(record(".", "none"), 12) },
            plain("OUT_OF_BOUNDS: none inode 2") { int(record(".", "none"), 2) },
            plain("OUT_OF_BOUNDS: none inode 65") { int(record(".", "none"), 65) },
            plain("OUT_OF_BOUNDS: none inode 4294967295") { int(record(".", "none"), -1) },
            plain("ALLOCATION: none inode 40 is free in the bitmap") { int(record(".", "none"), 40) },
            plain("ALLOCATION: inode 27 is in use without a name") { int(record(".", "one"), 0) },
            plain("ENTRY_TYPE: one listed as type 2") { byte(record(".", "one") + 7, 2) },
            plain("ENTRY_TYPE: one listed as type 0") { byte(record(".", "one") + 7, 0) },
            plain("DIRECTORY: /bin wrong .") { int(record("bin", "."), 2) },
            plain("DIRECTORY: /bin wrong ..") { int(record("bin", ".."), 18) },
            plain("DIRECTORY: /bin wrong ..") { int(record("bin", ".."), 0) },
            plain("DIRECTORY: /bin size 8192 in 1 blocks") { int(inode("bin") + 4, 8192) },
            plain("DIRECTORY: /bin size 4000 in 1 blocks") { int(inode("bin") + 4, 4000) },
            plain("DIRECTORY: /bin size 4096 in 0 blocks") { short(extent("bin") + 4, 0x8001) },
        )
    }

    // The checksums of this image are taken away first, so that the tree itself is looked at.
    @Test fun hashTree(): Unit = lab.run {
        fun tree(expected: String, change: Ext4Edit.(Int) -> Unit) = Damage("names", expected) {
            int(head(0x64), u32(head(0x64)) and 0x400.inv()); int(head(0x60), u32(head(0x60)) and 0x2000.inv()); short(group(0x12), 0)
            val root = block("names") * PAGE
            short(root + 0x20, 508) // the room of the checksum is free again
            change(root)
        }
        check(structure(image("names").edited(tree("") {}.change)).lines().size == structure(image("names").raw).lines().size)
        all(
            tree("DIRECTORY: /names hash tree: 4 entries of 507") { short(it + 0x20, 507) },
            tree("DIRECTORY: /names hash tree: 0 entries of 508") { short(it + 0x22, 0) },
            tree("DIRECTORY: /names hash tree: 509 entries of 508") { short(it + 0x22, 509) },
            tree("DIRECTORY: /names hash tree: block 0") { root -> int(root + 0x24, 0) },
            tree("DIRECTORY: /names hash tree: block 1") { root -> int(root + 0x2c, 1) },
            tree("DIRECTORY: /names hash tree: block 5") { root -> int(root + 0x2c, 5) },
            tree("DIRECTORY: /names hash tree: 1 blocks without a place") { short(it + 0x22, 3) },
            tree("DIRECTORY: /names hash tree: hashes out of order") { root -> int(root + 0x28, -1) },
            tree("DIRECTORY: /names hash tree: 2 levels") { byte(it + 0x1e, 2) },
            tree("DIRECTORY: /names hash tree: inner block") { byte(it + 0x1e, 1) },
            tree("DIRECTORY: /names hash tree: root") { byte(it + 0x1d, 16) },
            tree("DIRECTORY: /names hash tree: root") { short(it + 16, 12) },
        )
    }

    @Test fun links(): Unit = lab.run {
        all(
            plain("LINK: link59 target of 58 bytes in the inode") { int(inode("link59") + 4, 58) },
            plain("LINK: link59 target of 0 bytes in the inode") { int(inode("link59") + 4, 0) },
            plain("LINK: link59 target of 60 bytes in the inode") { int(inode("link59") + 4, 60) },
            plain("LINK: link59 target of 59 bytes in the inode") { int(inode("link59") + 0x1c, 8) },
            plain("LINK: link59 target NUL") { byte(inode("link59") + 0x28 + 5, 0) },
            plain("LINK: link59 target TEXT") { byte(inode("link59") + 0x28 + 5, 0xff) },
            plain("LINK: link200 target NUL") { byte(block("link200") * PAGE + 199, 0) },
            plain("LINK: link200 target in 0 extents") { int(inode("link200") + 4, 0); short(extent("link200") - 10, 0) },
            plain("LINK: link200 target LIMIT") { int(inode("link200") + 4, 4096) },
            plain("LINK: link200 target in 0 extents") { short(extent("link200") + 4, 0x8001) },
        )
        // A target that Java cannot write as it is stored is refused, not repaired.
        for (target in listOf("..//one", "../on/")) {
            val raw = image("plain").edited { text(inode("etc/one") + 0x28, target); int(inode("etc/one") + 4, target.length) }
            nothingLeft("LINK: etc/one has a target that cannot be written unchanged", file(raw), sum(raw))
        }
    }

    @Test fun attributes(): Unit = lab.run {
        fun Ext4Edit.far() = u32(inode("bin/tool") + 0x68) * PAGE
        fun Ext4Edit.near(path: String) = inode(path) + 0x80 + u16(inode(path) + 0x80)
        fun Ext4Edit.value(path: String) = (near(path) + 4).let { it + u16(it + 2) }
        all(
            plain("ATTRIBUTE: one attribute 1:selinux") { byte(near("one") + 5, 1) },
            plain("ATTRIBUTE: one attribute 6:selinuX") { byte(near("one") + 4 + 16 + 6, 'X'.code) },
            plain("ATTRIBUTE: one attribute name") { byte(near("one") + 4, 255) },
            plain("ATTRIBUTE: one attribute selinux of 200 bytes at 228") { int(near("one") + 12, 200) },
            plain("ATTRIBUTE: one attribute selinux of 0 bytes at 228") { int(near("one") + 12, 0) },
            plain("ATTRIBUTE: one attribute list without an end") {
                val from = near("one")
                short(inode("one") + 0x80, 100) // moves the area so that one entry fills it
                val to = near("one")
                raw.copyInto(raw, to, from, from + 28)
                short(to + 6, 0); int(to + 12, 1)
            },
            plain("ATTRIBUTE: one attribute values overlap") { short(near("one") + 6, 8) },
            plain("ATTRIBUTE: one unexplained data behind the inode") { byte(near("one"), 1) },
            plain("LABEL: one malformed label") { byte(value("one") + u32(near("one") + 12) - 1, 'x'.code) },
            plain("LABEL: one malformed label") { byte(value("one") + 1, ' '.code) },
            plain("LABEL: one malformed label") { byte(value("one") + 9, 0) },
            plain("ATTRIBUTE: bin/tool attribute block") { int(far(), 0) },
            plain("ATTRIBUTE: bin/tool attribute block") { int(far() + 8, 2) },
            plain("ATTRIBUTE: block 42: 2 users claimed, 1 found") { int(far() + 4, 2) },
            plain("ATTRIBUTE: block 42: 1 users claimed, 2 found") { int(inode("block") + 0x68, 42); for (i in 0 until 96 step 4) int(near("block") + i, 0) },
            plain("ATTRIBUTE: bin/tool has an attribute in the inode and in its block") {
                val label = near("bin/tool") + 4
                raw.copyInto(raw, far() + 32, label, label + 24)
                for (i in 24 until 32 step 4) int(far() + 32 + i, 0)
                raw.copyInto(raw, far() + 1000, value("bin/tool"), value("bin/tool") + u32(label + 8))
                short(far() + 34, 1000)
            },
            plain("OUT_OF_BOUNDS: bin/tool attributes at block 256+1 of 256") { int(inode("bin/tool") + 0x68, 256) },
            plain("OVERLAP: bin/tool attributes at block 8+1") { int(inode("bin/tool") + 0x68, block(".")) },
            plain("CAPABILITY: bin/tool 19 bytes on a regular") { int(far() + 32 + 8, 19) },
            plain("CAPABILITY: bin/tool 20 bytes on a regular") { byte(far() + u16(far() + 34) + 3, 3) },
            plain("CAPABILITY: bin/tool 20 bytes on a regular") { byte(far() + u16(far() + 34), 2) },
        )
        // Bits that no mask shows are kept: another inheritable set gives another census.
        val changed = image("plain").edited { byte(far() + u16(far() + 34) + 8, 9) }
        check("Raw(hex=0100000205000000090000000000000000000000)" in structure(changed))
    }

    // One wrong bit in the structures of an image with checksums is refused, or it was in a place without a meaning.
    @Test fun oneBit(): Unit = lab.run {
        // In a run of equal bytes every 31st stands for its neighbours.
        fun places(raw: ByteArray) = raw.indices.filter { it > 0 && (raw[it] != raw[it - 1] || it % 31 == 0 && raw[it].toInt() != 0) ||
            it % 31 == 0 && (it / PAGE * PAGE until it / PAGE * PAGE + PAGE).any { at -> raw[at].toInt() != 0 } }
        for (name in listOf("sums", "names")) {
            val image = image(name)
            val raw = image.raw.clone()
            val sound = structure(raw)
            // ext4 has no checksum for file data, and none for the target of a long link either.
            val bare = mutableSetOf<Int>()
            if (name == "sums") image.edited { bare += listOf(block("link60"), block("link200")) }
            val count = sortedMapOf<String, Int>()
            for (at in places(raw)) {
                raw[at] = (raw[at].toInt() xor (1 shl at % 8)).toByte()
                val answer = try { if (structure(raw) == sound) "same" else "other" } catch (refusal: Ext4Refusal) { "${refusal.reason}" }
                check(answer != "other" || at / PAGE in bare) { "$name: another structure accepted after a change at $at" }
                count.merge(answer, 1, Int::plus)
                raw[at] = image.raw[at]
            }
            println("  $name $count")
            check(count.getValue("CHECKSUM") > 1000 && count.getValue("same") > 0)
        }
        // Without checksums a change may go unnoticed here, but it never ends in anything but a result or a refusal.
        val raw = image("plain").raw.clone()
        val sound = structure(raw)
        val count = sortedMapOf<String, Int>()
        for (at in places(raw)) for (value in listOf(0, 1, 0x7f, 0x80, 0xff)) {
            val before = raw[at]
            raw[at] = value.toByte()
            count.merge(try { if (structure(raw) == sound) "same" else "other" } catch (refusal: Ext4Refusal) { "${refusal.reason}" }, 1, Int::plus)
            raw[at] = before
        }
        println("  plain $count")
    }

    @Test fun limits(): Unit = lab.run {
        val raw = image("plain").raw
        val size = raw.size.toLong()
        check(Ext4Limits().run { listOf(image, content, nodes.toLong(), directories, depth.toLong(), path.toLong()) } == listOf(4L shl 30, 4L shl 30, 65536L, 32L shl 20, 32L, 1024L))
        refused("LIMIT: 1048576 bytes, at most 1048575", raw, Ext4Limits(image = size - 1))
        refused("LIMIT: more than 21 nodes", raw, Ext4Limits(nodes = 21))
        refused("LIMIT: bin/first is too deep or too long", raw, Ext4Limits(depth = 1))
        refused("LIMIT: lost+found is too deep or too long", raw, Ext4Limits(path = 9))
        refused("LIMIT: etc of 4096 bytes: more than 24576 bytes in directories", raw, Ext4Limits(directories = 24576))
        Ext4Reader(org.lumen.imageplan.paxreader.PaxReaderArray(raw), Ext4Limits(image = size, content = 201960, nodes = 22, directories = 32768, depth = 2, path = 12)).read()
        nothingLeft("LIMIT: 1048576 bytes, at most 1000", file(raw), "not even looked at", Ext4Limits(image = 1000))
        // Every name counts with its own path, its label and its target, as the census repeats them.
        val text = image("plain").rows.filter { it[0] == "node" }
            .sumOf { it[1].removePrefix(".").length + it[6].length + if (it[2] == "symlink") it[10].toInt() else 0 }.toLong()
        check(Ext4Limits().text == 16L shl 20)
        refused("LIMIT: etc/one: more than ${text - 1} bytes in paths, labels and link targets", raw, Ext4Limits(text = text - 1))
        Ext4Reader(PaxReaderArray(raw), Ext4Limits(text = text)).read()
        // A directory is left at the block that goes over the limit, whatever the others hold.
        val asked = mutableSetOf<Int>()
        val array = PaxReaderArray(image("names").raw)
        val source = object : PaxReaderSource by array {
            override fun bytes(start: Long, count: Int) = array.bytes(start, count).also { asked += (start / PAGE).toInt() }
        }
        refused("LIMIT: more than 4 nodes") { Ext4Reader(source, Ext4Limits(nodes = 4)).read() }
        image("names").edited { check((0..4).map { block("names", it) in asked } == listOf(true, true, false, false, false)) { "$asked" } }
        // Two names of one file are two files in the tree.
        nothingLeft("LIMIT: 201965 bytes to write, at most 201964", file(raw), sum(raw), Ext4Limits(content = 201964))
    }

    @Test fun digest(): Unit = lab.run {
        val raw = image("plain").raw
        val sha = sum(raw)
        val other = sum(byteArrayOf(1))
        nothingLeft("MISMATCH: SHA-256 $sha, expected $other", file(raw), other)
        nothingLeft("PIN: expected value is not a lowercase SHA-256", file(raw), sha.uppercase())
        nothingLeft("PIN: expected value is not a lowercase SHA-256", file(raw), "")
        val changed = image("plain").edited { flip(block("block") * PAGE + 9) }
        nothingLeft("MISMATCH: SHA-256 ${sum(changed)}, expected $sha", file(changed), sha)
        val linked = fresh().resolve("link").also { Files.createSymbolicLink(it, file(raw)) }
        nothingLeft("PATH: canonical absolute path of an existing file required", linked, sha)
        nothingLeft("PATH: canonical absolute path of an existing file required", Path.of("neutral.img"), sha)
        nothingLeft("KIND: not a regular file", fresh(), sha)
    }

    // The digest was right, and then the file changes: before the first structure, between two of them and while files are written.
    @Test fun meanwhile(): Unit = lab.run {
        val raw = image("plain").raw
        var requests = 0
        LargeFile.open(file(raw)).use { file ->
            val counting = object : org.lumen.imageplan.paxreader.PaxReaderSource {
                override val size get() = file.size
                override fun bytes(start: Long, count: Int) = file.bytes(start, count).also { requests++ }
                override fun cluster(start: Long, count: Int): ByteArray = error("not used")
                override fun isZero(start: Long, end: Long): Boolean = error("not used")
                override fun sha256(ranges: List<org.lumen.imageplan.largeio.LargeFileRange>): String = error("not used")
            }
            BaseTree.read(file, sum(raw), fresh().resolve("base"), Ext4Limits(), counting)
        }
        for (request in listOf(0, requests / 2, requests - 1)) for (what in listOf("same bytes", "other bytes", "replaced", "shorter")) {
            val path = file(raw)
            val parent = fresh()
            LargeFile.open(path).use { file ->
                val source = Ext4Meanwhile(file, request) {
                    Thread.sleep(20) // more than one tick of the clock that gives the file its times
                    when (what) {
                        "same bytes" -> Files.write(path, raw)
                        "other bytes" -> Files.write(path, image("plain").edited { flip(block("unwritten") * PAGE) })
                        "shorter" -> Files.write(path, raw.copyOf(PAGE))
                        else -> { Files.delete(path); Files.write(path, raw) }
                    }
                }
                val error = runCatching { BaseTree.read(file, sum(raw), parent.resolve("base"), Ext4Limits(), source) }.exceptionOrNull()
                check(error is LargeFileRefusal && error.reason == LargeFileReason.CHANGED ||
                    error is LargeFileRefusal && error.reason == LargeFileReason.TRUNCATED && what == "shorter" ||
                    error is Ext4Refusal && error.reason == Ext4Reason.TREE && what == "other bytes") { "request $request, $what: $error" }
            }
            check(Files.list(parent).use { it.toList() }.isEmpty()) { "left behind" }
        }
        // A writer through a mapping. The first store sets the times of the file, and the next one to the same page does not,
        // so nothing but the bytes can show it. Before the first structure the census is wrong, after the last one only the image.
        for (request in listOf(0, requests - 1)) {
            val path = file(raw)
            val parent = fresh()
            val map = FileChannel.open(path, READ, WRITE).use { it.map(FileChannel.MapMode.READ_WRITE, 0, raw.size.toLong()) }
            var owner = 0
            image("plain").edited { owner = inode("one") + 2 }
            map.put(owner, raw[owner])
            val before = Files.getAttribute(path, "unix:ctime")
            val error = LargeFile.open(path).use { file ->
                val source = Ext4Meanwhile(file, request) { map.put(owner, 7) }
                runCatching { BaseTree.read(file, sum(raw), parent.resolve("base"), Ext4Limits(), source) }.exceptionOrNull()
            }
            // The kernel may have written the page out in between, and then the times do say it.
            val seen = if (Files.getAttribute(path, "unix:ctime") == before) LargeFileReason.MISMATCH else LargeFileReason.CHANGED
            check(error is LargeFileRefusal && error.reason == seen) { "request $request through a mapping: $error, expected $seen" }
            check(Files.list(parent).use { it.toList() }.isEmpty()) { "left behind" }
            println("  mapping $seen")
        }
        println("  $requests requests")
    }

    @Test fun destination(): Unit = lab.run {
        val raw = image("plain").raw
        val image = file(raw)
        fun occupied(destination: Path) = refused("DESTINATION: a new directory in a real one required") { BaseTree.read(image, sum(raw), destination) }
        val parent = fresh()
        occupied(Files.createDirectory(parent.resolve("empty")))
        occupied(Files.createSymbolicLink(parent.resolve("dangling"), Path.of("nowhere")))
        Files.createSymbolicLink(parent.resolve("linked"), parent.resolve("empty"))
        occupied(parent.resolve("linked/base"))
        occupied(parent.resolve("empty/../base"))
        occupied(Path.of("base"))
        check(Files.list(parent).use { it.count() } == 3L && Files.list(parent.resolve("empty")).use { it.count() } == 0L)
        // Names that would leave the tree have no census, whoever makes it.
        for ((path, said) in listOf("../x" to "../x is below no directory", "a/.." to "path a/..", "a/../x" to "a/../x is below no directory", "/x" to "path /x",
            "a//x" to "a//x is below no directory", "a/" to "path a/", "a/." to "path a/.", "a\nb" to "path a\nb")) {
            refused("CENSUS: $said") { census(*listOf("" to folder, "a" to folder, path to empty).sortedBy { it.first }.toTypedArray()) }
        }
        refused("CENSUS: l/x is below no directory") { census("" to folder, "l" to Payload.Symlink("/tmp"), "l/x" to empty) }
        refused("CENSUS: order of a") { census("" to folder, "a" to empty, "a" to empty) }
        refused("CENSUS: root") { census("a" to folder) }
        // Nothing that exists is replaced or followed.
        val outside = Files.writeString(fresh().resolve("outside"), "kept")
        val root = fresh().resolve("tree")
        BaseTree.write(root, census("" to folder, "a" to empty)) { _, _ -> }
        check(runCatching { BaseTree.write(root, census("" to folder, "a" to empty)) { _, _ -> } }.exceptionOrNull() is FileAlreadyExistsException)
        val racing = fresh().resolve("tree")
        val raced = runCatching {
            BaseTree.write(racing, census("" to folder, "a" to empty, "b" to empty)) { index, _ -> if (index == 1) Files.createSymbolicLink(racing.resolve("b"), outside) }
        }.exceptionOrNull()
        check(raced is FileAlreadyExistsException && Files.readString(outside) == "kept") { "$raced" }
        // Free when the reading starts and taken when it ends. An empty directory would even be replaced by the move.
        val late = fresh()
        refused("DESTINATION: occupied meanwhile") {
            LargeFile.open(image).use { file ->
                BaseTree.read(file, sum(raw), late.resolve("base"), Ext4Limits(), Ext4Meanwhile(file, 0) { Files.createDirectory(late.resolve("base")) })
            }
        }
        check(Files.list(late).use { it.toList() } == listOf(late.resolve("base")) && Files.list(late.resolve("base")).use { it.count() } == 0L)
        // One file of 2^61 bytes more. The answer comes before the first of them is read, or this would take years.
        var data = 0
        val huge = image("plain").edited { int(inode("bin/high") + 0x6c, 1 shl 29); data = block("bin/high") }
        val full = fresh()
        refused("DESTINATION: no room for ${201965 + (1L shl 61)} bytes") {
            LargeFile.open(file(huge)).use { file ->
                val source = object : PaxReaderSource by PaxReaderFile(file) {
                    override fun bytes(start: Long, count: Int) = file.bytes(start, count).also { check(start / PAGE != data.toLong()) { "read without room" } }
                }
                BaseTree.read(file, sum(huge), full.resolve("base"), Ext4Limits(content = 1L shl 62), source)
            }
        }
        check(Files.list(full).use { it.count() } == 0L)
    }

    @Test fun writtenTree(): Unit = lab.run {
        val raw = image("plain").raw
        fun changed(expected: String, change: (Path) -> Unit) {
            val base = fresh().resolve("base")
            val census = BaseTree.read(file(raw), sum(raw), base)
            val tree = base.resolve("tree")
            BaseTree.check(tree, census)
            change(tree)
            refused(expected) { BaseTree.check(tree, census) }
        }
        changed("TREE: new is not in the census") { Files.createFile(it.resolve("new")) }
        changed("TREE: 1 nodes are missing") { Files.delete(it.resolve("one")) }
        changed("TREE: one: content") { Files.writeString(it.resolve("one"), "two") }
        changed("TREE: one: 4 bytes") { Files.writeString(it.resolve("one"), "ones") }
        changed("TREE: one: mode 100600 or 1 links") { Files.setPosixFilePermissions(it.resolve("one"), PosixFilePermissions.fromString("rw-------")) }
        changed("TREE: none: mode 40700") { Files.setPosixFilePermissions(it.resolve("none"), PosixFilePermissions.fromString("rwx------")) }
        changed("TREE: nowhere: link target") { Files.delete(it.resolve("nowhere")); Files.createSymbolicLink(it.resolve("nowhere"), Path.of("/nowhere")) }
        changed("TREE: none: mode 120777") { Files.delete(it.resolve("none")); Files.createSymbolicLink(it.resolve("none"), Path.of("etc")) }
        changed("TREE: bin/second: mode 100644 or 2 links") {
            Files.createLink(it.resolveSibling("another"), it.resolve("bin/second"))
        }
    }

    // Whatever is done with this census, it stays a repetition of the image.
    @Test fun origin(): Unit = lab.run {
        val image = image("plain")
        val census = Ext4Census.decode(image.census)
        check(census.origin == InventoryOrigin.READ_FROM_IMAGE && census.copy(nodes = census.nodes.take(1)).origin == InventoryOrigin.READ_FROM_IMAGE)
        check(Ext4Census::class.java.declaredConstructors.none { InventoryOrigin::class.java in it.parameterTypes })
        val subject = InputSubject("g0082", "neutral", census.imageSha256)
        val sources = listOf(SourceInput("neutral/base", digest("neutral base").take(40)))
        val revision = checkNotNull(InputRevision.id(sources))
        val record = census.record(subject, revision)
        check(record.origin == InventoryOrigin.READ_FROM_IMAGE && record.sha256 == sum(image.census))
        refused("CENSUS: of another image") { census.record(subject.copy(imageSha256 = "0".repeat(64)), revision) }
        for (use in InputUse.entries) {
            val receipt = InputReceipt(Registry.parse(Files.readString(registry)), listOf(RevisionRecord(subject, sources)), listOf(record),
                listOf(UseRecord(subject, revision, record.sha256, use, "neutral, not a decision")))
            val answer = receipt.verify(subject, use, PresentedInput(file(image.raw), sources, record.sha256))
            // Everything else agrees, so this is the only reason.
            check(answer == RefusedInput(setOf(InputReceiptIssue(InputReceiptPart.INVENTORY, InputReceiptProblem.NOT_INDEPENDENT)))) { "$answer" }
        }
        refused("document name or version") { PaxStreamDocuments.inventory(image.census) }
        val text = String(image.census)
        fun damaged(expected: String, from: String, to: String) {
            check(text.split(from).size == 2) { from }
            refused("CENSUS: $expected") { Ext4Census.decode(text.replace(from, to).toByteArray()) }
        }
        damaged("origin BUILD_STAGE", "\tREAD_FROM_IMAGE\n", "\tBUILD_STAGE\n")
        damaged("ext4-census row", "ext4-census\t1\n", "paxstream-inventory\t1\n")
        damaged("not in the form of this version", "ext4-census\t1\n", "ext4-census\t2\n")
        damaged("not in the form of this version", "end\t22\n", "end\t21\n")
        damaged("not in the form of this version", "0x5:01", "0x7:01")
        damaged("not in the form of this version", "\t27\t1\t3\t", "\t27\t1\t03\t")
        damaged("capability", "0x5:01", "0x5:0")
        damaged("node row", "node\tone\t", "nodes\tone\t")
        damaged("digest", "\t3\t7692c3", "\t3\t7692C3")
        // Rows in the right form with a value that no image has.
        fun cell(expected: String, path: String, vararg changes: Pair<Int, String>) {
            val rows = text.split('\n').map { it.split('\t').toMutableList() }
            for ((at, value) in changes) rows.single { it[0] == "node" && it[1] == path }[at] = value
            refused("CENSUS: $expected") { Ext4Census.decode(rows.joinToString("\n") { it.joinToString("\t") }.toByteArray()) }
        }
        for (mode in listOf("9x", "", "600", "00600", "0800")) cell("mode of one", "one", 3 to mode)
        for (at in 4..5) cell("owner of one", "one", at to "-1")
        for (label in listOf("x y", "", "u:object_r:neutral_file")) cell("label of one", "one", 6 to label)
        for (inode in listOf("-7", "0", "4294967296")) cell("inode of one", "one", 8 to inode)
        for (names in listOf("-5", "0")) cell("names of one", "one", 9 to names)
        cell("content of one", "one", 10 to "-3")
        for (raw in listOf("00000009", "01000003", "02000002")) cell("capability", "one", 7 to "0x0:$raw" + "0".repeat(32))
        for (path in listOf("etc/one", "etc")) cell("capability of $path", path, 7 to "0x5:01000002" + "05000000" + "0".repeat(24))
        cell("link target of etc/one", "etc/one", 10 to "0", 11 to "->")
        cell("link target of etc/one", "etc/one", 10 to "2", 11 to "->a\u0001")
        // The rows of one inode are one file with all of its names. The root has no second one.
        cell("rows of inode 27", "one", 9 to "7")
        cell("rows of inode 2", "one", 8 to "2")
        cell("rows of inode 13", "bin/second", 3 to "0750")
        cell("rows of inode 13", "bin/second", 9 to "1")
        refused("CENSUS: rows of inode 13") {
            Ext4Census.decode(text.lines().filterNot { it.startsWith("node\tbin/second\t") }.joinToString("\n").replace("end\t22\n", "end\t21\n").toByteArray())
        }
        refused("CENSUS: rows of inode 1") { Ext4Census.decode(census("" to folder, "a" to folder).encode()) }
        refused("CENSUS: node row") { Ext4Census.decode(text.substringBefore("node\tone").toByteArray() + "x\ny\nz\n".toByteArray()) }
        refused("CENSUS: ext4-census row") { Ext4Census.decode(ByteArray(0)) }
        for (other in listOf(image.census + 'x'.code.toByte(), image.census.copyOf(image.census.size - 1)))
            refused("CENSUS: not in the form of this version") { Ext4Census.decode(other) }
        refused("CENSUS: node row") { Ext4Census.decode(image.census + image.census) }
        check(census.entries().size == 22 && census.entries().first().run { path.isEmpty() && node.payload == folder })
    }
}
