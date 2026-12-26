// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.HexFormat
import java.util.Random
import java.util.zip.GZIPInputStream
import kotlin.system.measureTimeMillis
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.packchain.PackHandoff
import org.lumen.imageplan.packinputs.PackImageFacts
import org.lumen.imageplan.packinputs.PackInputsIssue
import org.lumen.imageplan.packinputs.PackInputsRefused
import org.lumen.imageplan.packread.PackReadCompare
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.packread.PackReadCompare.Difference
import org.lumen.imageplan.packread.PackReadCompare.Field
import org.lumen.imageplan.packread.PackReadCompare.Verdict
import org.lumen.imageplan.paxreader.PaxReaderProfile.LZ4_NOINLINE
import org.lumen.imageplan.paxreader.PaxReaderProfile.LZ4_NOINLINE_4K
import org.lumen.imageplan.paxreader.PaxReaderProfile.LZ4_PUBLISHED
import org.lumen.imageplan.paxreader.PaxReaderProfile.UNCOMPRESSED
import org.lumen.imageplan.paxreader.PaxReaderReason.*

// Compressed images. The golden ones come from the pinned mkfs.erofs and lie in src/packagingTest/fixtures/erofs-lz4 with
// their arguments and digests; paxReaderToolCheck makes them again. What they have to contain comes from PackedTree alone.
// All of it is synthetic. No tool, mount or device is used here.

/** One line of manifest.tsv. [source] is the SHA-256 of the archive of [tree], also for an image packed from a directory. */
internal class PackedGolden(val name: String, val tree: String, val source: String, val size: String, val sha256: String, val mkfs: String, val arguments: String) {
    val ownTimes get() = "--mkfs-time" in arguments
    val archive get() = "--tar=f" in arguments
    val full get() = "legacy-compress" in arguments
    fun nodes() = when (tree) { "golden" -> goldenTree(); "tiny" -> tinyTree(); "plain" -> plainTree(); else -> error("unknown tree $tree") }
}

internal fun packedGoldens(fixtures: Path): List<PackedGolden> {
    val rows = Files.readAllLines(fixtures.resolve("manifest.tsv")).filter { !it.startsWith("#") }.map { it.split('\t') }
    return rows.map { (name, tree, source, size, sha256, mkfs, arguments) -> PackedGolden(name, tree, source, size, sha256, mkfs, arguments) }
        .also { check(it.isNotEmpty() && it.map { golden -> golden.name }.toSet().size == it.size) }
}

private operator fun <T> List<T>.component6() = this[5]
private operator fun <T> List<T>.component7() = this[6]

/** Changes a copy of an image. Positions follow the format and are worked out here, not taken from the parser. */
private class Patch(val sound: ByteArray, val image: PaxReaderImage) {
    var raw = sound.clone()
        private set
    private val le get() = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

    fun entry(path: String) = image.entries.single { it.path == path }
    fun inode(path: String) = Math.toIntExact(entry(path).nid * 32)
    fun attributes(path: String) = inode(path) + if (u16(inode(path)) and 1 == 1) 64 else 32
    /** The header of the cluster map. */
    fun map(path: String) = (attributes(path) + entry(path).xattrSize + 7) / 8 * 8
    fun data(path: String) = Math.toIntExact(image.regions.single { it.owner == "$path data" }.start)
    fun u16(at: Int) = le.getShort(at).toInt() and 0xffff
    fun u32(at: Int) = le.getInt(at)
    fun u8(at: Int, value: Int) = apply { raw[at] = value.toByte() }
    fun u16(at: Int, value: Int) = apply { le.putShort(at, value.toShort()) }
    fun u32(at: Int, value: Int) = apply { le.putInt(at, value) }
    fun bytes(at: Int, value: ByteArray) = apply { value.copyInto(raw, at) }
    fun cut(size: Int) = apply { raw = raw.copyOf(size) }

    /** The records of a full index in which a plain extent begins, without the empty one at the end. */
    fun plain(path: String): List<Int> = (0 until ((entry(path).size + BLOCK - 1) / BLOCK).toInt())
        .filter { u16(map(path) + 16 + it * 8) == 0 && u32(map(path) + 16 + it * 8 + 4) != 0 }

    /** Of a compact map: its first record, how many of them come in pairs up to a multiple of 32 bytes, and in sixteens after that. */
    private fun shape(path: String): Triple<Int, Int, Int> {
        val count = ((entry(path).size + BLOCK - 1) / BLOCK).toInt()
        val from = map(path) + 8
        var pairs = 0
        while ((from + pairs * 4) % 32 != 0) pairs += 2
        return Triple(from, pairs, if (count > pairs) (count - pairs) / 16 * 16 else 0)
    }

    /** The address at the end of the first pack of a compact map. */
    fun address(path: String): Int = shape(path).let { (from, pairs, wide) -> from + if (pairs == 0 && wide > 0) 28 else 4 }

    /** Record [i] of a compact map as its position in bits and its width. */
    private fun cell(path: String, i: Int): Pair<Int, Int> {
        val (from, pairs, wide) = shape(path)
        return when {
            i < pairs -> (from + i / 2 * 8) * 8 + i % 2 * 16 to 16
            i < pairs + wide -> (from + pairs * 4 + (i - pairs) / 16 * 32) * 8 + (i - pairs) % 16 * 14 to 14
            else -> (from + pairs * 4 + wide * 2 + (i - pairs - wide) / 2 * 8) * 8 + (i - pairs - wide) % 2 * 16 to 16
        }
    }

    fun record(path: String, i: Int): Int = cell(path, i).let { (bit, width) -> (0 until width).sumOf { (raw[(bit + it) / 8].toInt() shr (bit + it) % 8 and 1) shl it } }
    fun record(path: String, i: Int, value: Int) = apply {
        val (bit, width) = cell(path, i)
        for (k in 0 until width) (bit + k).let { raw[it / 8] = (raw[it / 8].toInt() and (1 shl it % 8).inv() or ((value shr k and 1) shl it % 8)).toByte() }
    }

    /** The checksum covers the first block, and nothing behind it would be reached without a true one. */
    fun sealed(): ByteArray = raw.also { le.putInt(SUPER + 4, paxReaderChecksum(it).toInt()) }
}

internal class PackedLab(val fixtures: Path, val scratch: Path) {
    private var serial = 0
    private val images = mutableMapOf<String, ByteArray>()
    val goldens = packedGoldens(fixtures)
    fun golden(name: String) = goldens.single { it.name == name }

    fun fresh(): Path = scratch.resolve("packed${serial++}")

    fun raw(golden: PackedGolden): ByteArray = images.getOrPut(golden.name) {
        val raw = GZIPInputStream(Files.newInputStream(fixtures.resolve("${golden.name}.img.gz"))).use { it.readNBytes(golden.size.toInt() + 1) }
        check(raw.size == golden.size.toInt() && digestOf(raw) == golden.sha256) { "${golden.name}: not the image of the manifest" }
        raw
    }

    fun <T> onDisk(image: NeutralBytes, use: (LargeFile) -> T): T {
        val path = image.write(fresh())
        try { return LargeFile.open(path).use(use) } finally { Files.delete(path) }
    }

    fun <T> onDisk(raw: ByteArray, use: (Path) -> T): T {
        val path = Files.write(fresh(), raw)
        try { return use(path) } finally { Files.delete(path) }
    }

    fun both(raw: ByteArray): PaxReaderImage = readPaxReaderImage(raw, LZ4_NOINLINE).also { array ->
        check(onDisk(raw) { path -> LargeFile.open(path).use { readPaxReaderImage(it, LZ4_NOINLINE) } } == array) { "file and array disagree" }
    }

    fun refused(reason: PaxReaderReason, detail: String, raw: ByteArray, profile: PaxReaderProfile = LZ4_NOINLINE) {
        val expected = PaxReaderRefusal(reason, detail).toString()
        val array = outcome { readPaxReaderImage(raw, profile) }
        check(array == expected) { "expected $expected, got ${array.take(300)}" }
        val file = onDisk(raw) { path -> LargeFile.open(path).use { outcome { readPaxReaderImage(it, profile) } } }
        check(file == expected) { "expected $expected, got ${file.take(300)} from the file" }
        println("  ${expected.substringAfter(": ").take(150)}")
    }
}

private fun <T> same(what: String, expected: List<T>, actual: List<T>) {
    val pairs = expected.zip(actual).filter { (a, b) -> a != b }
    check(expected.size == actual.size && pairs.isEmpty()) { "$what: ${expected.size} expected, ${actual.size} read, first difference ${pairs.firstOrNull()}" }
}

/** Facts in the order of the reader, which sorts by path. */
internal fun requireFacts(what: String, expected: List<PackedFact>, image: PaxReaderImage) = same(what, expected.sortedBy { it.path }, image.entries.map { it.fact() })

/** Blocks written sequence by sequence, with their output built byte by byte beside them. Shares nothing with the decoder. */
private class Lz4Writer {
    private val block = ByteArrayOutputStream()
    private val plain = ByteArrayOutputStream()

    private fun more(value: Int) {
        var left = value - 15
        while (left >= 255) { block.write(255); left -= 255 }
        if (left >= 0) block.write(left)
    }

    fun sequence(literals: ByteArray, offset: Int, match: Int) = apply {
        last(literals, match - 4)
        block.write(offset and 0xff)
        block.write(offset shr 8)
        more(match - 4)
        var out = plain.toByteArray()
        if (offset in 1..out.size) {
            out = out.copyOf(out.size + match)
            for (i in out.size - match until out.size) out[i] = out[i - offset]
            plain.write(out, out.size - match, match)
        }
    }

    fun last(literals: ByteArray, match: Int = 0) = apply {
        block.write((minOf(literals.size, 15) shl 4) or minOf(match, 15))
        more(literals.size)
        block.write(literals)
        plain.write(literals)
    }

    fun block(): ByteArray = block.toByteArray()
    fun plain(): ByteArray = plain.toByteArray()
}

private fun unpacked(block: ByteArray, length: Long, before: Int = 0): ByteArray = ByteArrayOutputStream().also { out ->
    PaxReaderLz4().unpack(ByteArray(before) + block, before, length, "/x") { bytes, at, count -> out.write(bytes, at, count) }
}.toByteArray()

private fun lz4Refused(detail: String, block: ByteArray, length: Long) {
    val error = runCatching { unpacked(block, length) }.exceptionOrNull()
    check(error is PaxReaderRefusal && error.reason == CLUSTER_DATA && error.message == "CLUSTER_DATA: /x: LZ4 $detail") { "expected $detail, got $error" }
}

/** An image without a compressed file under the profile that allows one. No packer is involved. */
private fun packedNeutral(nodes: List<NeutralNode>) = NeutralImage(listOf(NeutralNode("/", null, mode = 0x1ed)) + nodes, packed = true)
private fun none(path: String, capability: ByteArray? = null, shared: Boolean = false, label: String = "u:object_r:neutral_file:s0", copy: Int = 0) =
    NeutralNode(path, NeutralBytes(0, emptyList()), inline = false, shared = shared, label = label, capability = capability, copy = copy)
private fun link(path: String, length: Int) = NeutralNode(path, NeutralBytes("t".repeat(length).toByteArray()), mode = 0x1ff, link = true)

private val cases: Map<String, PackedLab.() -> Unit> = linkedMapOf(
    "golden" to {
        for (golden in goldens) {
            val tree = golden.nodes()
            val (source, facts) = tree.tar(java.io.OutputStream.nullOutputStream(), golden.ownTimes)
            check(source == golden.source) { "${golden.name}: the generator has changed, its archive is $source" }
            val raw = raw(golden)
            val image = both(raw)
            requireFacts(golden.name, facts, image)
            check(image.epoch == PACKED_EPOCH && image.uuid.toString() in golden.arguments)
            val layouts = image.entries.filter { it.type == PaxReaderType.FILE }.associate { it.path to it.layout }
            val index = if (golden.full) 1 else 3
            check(layouts.values.toSet() == setOf(0, index)) { "${golden.name}: $layouts" }
            println("  ${golden.name} ${golden.size} bytes, nodes=${image.entries.size} compressed=${layouts.count { it.value == index }} ${layouts.filterValues { it == index }.keys.joinToString(" ")}")
        }
        // What the golden images are there for. The full index is read here once more, by hand.
        val tested = goldens.map { it.arguments }
        check(tested.count { "legacy-compress" in it } == 2 && tested.count { "-C" in it } == 2 && tested.count { "--file-contexts" in it } == 1)
        val full = Patch(raw(golden("full")), both(raw(golden("full"))))
        val kinds = full.image.entries.filter { it.layout == 1 }.flatMap { entry ->
            val at = full.map(entry.path) + 16
            (0 until ((entry.size + BLOCK - 1) / BLOCK).toInt()).map { full.u16(at + it * 8) }
        }.groupingBy { it }.eachCount()
        val plain = full.plain("/mixed")
        println("  records by kind: $kinds, plain extents with data in /mixed: $plain")
        check(kinds.keys == setOf(0, 1, 2) && kinds.getValue(2) > 100)
        check(plain.size == 1 && full.u16(full.map("/mixed") + 16 + plain.single() * 8 + 2) != 0)
        val entries = full.image.entries.associateBy { it.path }
        check(entries.getValue("/table").size > BLOCK && entries.getValue("/runs").size > 1 shl 18 && entries.getValue("/noise").layout == 0)
        fun long(name: String) = both(raw(golden(name))).entries.filter { it.modified != null }.map { it.path }
        check(long("tiny") == listOf("/d/plain") && long("tiny-own-time") == listOf("/d", "/d/plain", "/packed"))
        val shared = both(raw(golden("directory"))).regions.filter { it.owner.startsWith("shared attribute") }
        check(shared.size == 1) { "$shared" }
    },
    // The neutral profile refuses each compressed image at the superblock, and a compressed file even without that mark.
    "profiles" to {
        for (golden in goldens) refused(SUPERBLOCK, "unsupported incompatible features", raw(golden), UNCOMPRESSED)
        check(PaxReaderProfile.entries.size == 5 && outcome { readPaxReaderImage(raw(golden("compact"))) } == outcome { readPaxReaderImage(raw(golden("compact")), UNCOMPRESSED) })
        for (name in listOf("compact", "full")) {
            val patch = Patch(raw(golden(name)), both(raw(golden(name))))
            val format = patch.u16(patch.inode("/aligned"))
            refused(INODE_FORMAT, "/aligned format $format", patch.u32(SUPER + 0x50, 0).u16(SUPER + 0x54, 0).sealed(), UNCOMPRESSED)
        }
        // The narrow profile reads the same nodes, but only from an image with clusters of one block and the compact index.
        var narrow = 0
        for (golden in goldens) when {
            "-C" in golden.arguments -> refused(SUPERBLOCK, "unsupported clusters of more than one block", raw(golden), LZ4_NOINLINE_4K)
            "--file-contexts" in golden.arguments -> refused(LABEL, "/ malformed label", raw(golden), LZ4_NOINLINE_4K)
            golden.full -> refused(INODE_FORMAT, "${both(raw(golden)).entries.filter { it.layout == 1 }.minOf { it.path }} unsupported full index", raw(golden), LZ4_NOINLINE_4K)
            else -> check(readPaxReaderImage(raw(golden), LZ4_NOINLINE_4K) == both(raw(golden))).also { narrow++ }
        }
        check(narrow >= 3) { "$narrow" }
        // The other narrow profile is for one size of clusters, and an image without them is none of its own.
        refused(SUPERBLOCK, "unsupported clusters of 4 blocks", raw(golden("large")), PaxReaderProfile.LZ4_NOINLINE_64K)
        refused(SUPERBLOCK, "unsupported clusters of one block", raw(golden("compact")), PaxReaderProfile.LZ4_NOINLINE_64K)
        // A whole target at the start of the block after its inode. Only the narrow profile knows the kernel that refuses it.
        // Its attributes begin there too if the inode ends the block, as one at 4064 does: head and attributes have 84 bytes.
        fun linked(place: Long?) = NeutralImage(listOf(NeutralNode("/", null, mode = 0x1ed), NeutralNode("/link", NeutralBytes("neutral".toByteArray()), true, mode = 0x1ff, link = true)),
            packed = true, fits = { path, tail, size -> tail % BLOCK + size <= BLOCK && (path != "/link" || (if (place == null) tail % BLOCK >= 128 else tail % BLOCK == place)) }).bytes.array()
        for (place in listOf(null, 20L, 52L)) check(both(linked(place)).entries.single { it.path == "/link" }.run { link?.text == "neutral" && (place == null || nid * 32 % BLOCK == BLOCK + place - 84) }) { "$place" }
        for (place in listOf(20L, 52L)) refused(OUT_OF_BOUNDS, "/link target is not in the block of its inode", linked(place), LZ4_NOINLINE_4K)
        check(readPaxReaderImage(linked(null), LZ4_NOINLINE_4K) == both(linked(null)))
        // A second attribute and an inode with its own time are no part of the neutral profile either.
        val second = NeutralImage(listOf(NeutralNode("/", null, mode = 0x1ed), none("/a", capability(0x02000001, 1, 0, 0, 0)))).bytes.array()
        refused(XATTR_AREA, "/a has unexplained attribute data", second, UNCOMPRESSED)
        val time = raw(golden("tiny-own-time")).let { Patch(it, both(it)) }
        val plain = time.u32(SUPER + 0x50, 0).u16(SUPER + 0x54, 0).u16(time.inode("/"), 5).sealed()
        refused(INODE_FORMAT, "/ format 5", plain, UNCOMPRESSED)
        for (image in neutralSamples().values) refused(SUPERBLOCK, "unsupported image without padded LZ4 compression", image.bytes.array())
    },
    // Everything the profile leaves out is refused by its name.
    "named" to {
        val raw = raw(golden("compact"))
        val image = both(raw)
        fun patch() = Patch(raw, image)
        for ((bit, name) in mapOf(2 to "chunked files", 3 to "extra devices or second algorithm", 4 to "tail packing", 5 to "fragments or deduplication",
            6 to "attribute prefixes", 7 to "48-bit addresses", 8 to "metadata box", 9 to "feature 9", 31 to "feature 31"))
            refused(SUPERBLOCK, "unsupported incompatible features: $name", patch().u32(SUPER + 0x50, 1 or (1 shl bit)).sealed())
        refused(SUPERBLOCK, "unsupported incompatible features: tail packing, fragments or deduplication", patch().u32(SUPER + 0x50, 0x31).sealed())
        refused(SUPERBLOCK, "unsupported image without padded LZ4 compression", patch().u32(SUPER + 0x50, 0).sealed())
        refused(SUPERBLOCK, "unsupported LZ4 distance 4096", patch().u16(SUPER + 0x54, 4096).sealed())
        val large = raw(golden("large")).let { Patch(it, both(it)) }
        fun large() = Patch(large.sound, large.image)
        for ((bits, names) in mapOf(2 to "lzma", 4 to "deflate", 8 to "zstd", 3 to "lz4, lzma", 16 to "4"))
            refused(SUPERBLOCK, "unsupported algorithms: $names", large().u16(SUPER + 0x54, bits).sealed())
        for ((at, value) in listOf(128 to 12, 130 to 4096, 134 to 1)) refused(SUPERBLOCK, "unsupported compression settings", large().u16(SUPER + at, value).sealed())
        for (blocks in listOf(0, 1, 257)) refused(SUPERBLOCK, "unsupported clusters of $blocks blocks", large().u16(SUPER + 132, blocks).sealed())

        val path = "/mixed"
        for ((bit, name) in mapOf(0x01 to "sparse compact index", 0x02 to "size of clusters", 0x08 to "tail packing", 0x10 to "interlaced data", 0x20 to "fragments"))
            refused(CLUSTER_MAP, "$path: unsupported $name", patch().run { u16(map(path) + 4, 1 xor bit) }.sealed())
        refused(CLUSTER_MAP, "$path: unsupported advice 65", patch().run { u16(map(path) + 4, 65) }.sealed())
        refused(CLUSTER_MAP, "$path: unsupported fragment or inline size", patch().run { u16(map(path) + 2, 100) }.sealed())
        for ((value, names) in mapOf(1 to "lzma, lz4", 0x20 to "lz4, deflate", 3 to "zstd, lz4", 9 to "9, lz4"))
            refused(CLUSTER_MAP, "$path: unsupported algorithm $names", patch().run { u8(map(path) + 6, value) }.sealed())
        refused(CLUSTER_MAP, "$path: unsupported size of logical clusters", patch().run { u8(map(path) + 7, 1) }.sealed())
        refused(CLUSTER_MAP, "$path: unsupported second algorithm", patch().run { record(path, 0, 3 shl 12) }.sealed())
        refused(INODE_FORMAT, "$path unsupported chunks", patch().run { u16(inode(path), 8) }.sealed())
        refused(INODE_FORMAT, "$path format 16", patch().run { u16(inode(path), 16) }.sealed())
        refused(DATA_LAYOUT, "/small: inline data of a file", patch().run { u16(inode("/small"), 4) }.sealed())
        refused(DATA_LAYOUT, "/link: compressed symlink", patch().run { u16(inode("/link"), 6) }.sealed())
        refused(DATA_LAYOUT, "/table: compressed directory", patch().run { u16(inode("/table"), 6) }.sealed())

        val full = raw(golden("full")).let { Patch(it, both(it)) }
        fun full() = Patch(full.sound, full.image)
        refused(CLUSTER_MAP, "$path: unsupported extent index", full().run { u16(map(path) + 4, 1) }.sealed())
        refused(CLUSTER_MAP, "$path: unsupported partial reference", full().run { u16(map(path) + 16, 0x8001) }.sealed())
        refused(CLUSTER_MAP, "$path: unsupported second algorithm", full().run { u16(map(path) + 16, 3) }.sealed())
        refused(CLUSTER_MAP, "$path: unknown flags 5", full().run { u16(map(path) + 16, 5) }.sealed())
        refused(CLUSTER_MAP, "$path: data behind the header", full().run { u8(map(path) + 12, 1) }.sealed())
    },
    "damage" to {
        val raw = raw(golden("compact"))
        val image = both(raw)
        fun patch() = Patch(raw, image)
        val blocks = raw.size / BLOCK
        // The image itself: cut short, a wrong checksum, and a last block that the superblock no longer knows.
        refused(SIZE, "${raw.size - 1} bytes, not whole $BLOCK byte blocks", patch().cut(raw.size - 1).raw)
        refused(SUPERBLOCK, "unsupported block count: $blocks declared, ${blocks - 1} present", patch().cut(raw.size - BLOCK).raw)
        refused(CHECKSUM, "superblock block CRC32C", patch().u8(SUPER + 0x30, 0xff).raw)
        val last = image.regions.last()
        refused(OUT_OF_BOUNDS, "${last.owner} at ${last.start}+${last.end - last.start}", patch().cut(raw.size - BLOCK).u32(SUPER + 0x24, blocks - 1).sealed())

        // The address of a pack is one less than the first block that it speaks of.
        val runs = "/runs"
        val size = 300_000
        val used = Patch(raw, image).run { u32(inode(runs) + 16) }
        val address = patch().address(runs)
        check(patch().u32(address) == patch().data(runs) / BLOCK - 1 && patch().record(runs, 0) == 1 shl 12)
        for (far in listOf(blocks, 0x7ffffff0))
            refused(OUT_OF_BOUNDS, "$runs data at ${far * BLOCK.toLong()}+${used * BLOCK}", patch().u32(address, far - 1).sealed())
        refused(DATA_LAYOUT, "$runs: size $size in 0 compressed blocks", patch().run { u32(inode(runs) + 16, 0) }.sealed())
        refused(DATA_LAYOUT, "$runs: size $size in ${blocks + 1} compressed blocks", patch().run { u32(inode(runs) + 16, blocks + 1) }.sealed())
        refused(DATA_LAYOUT, "$runs: size 0 in $used compressed blocks", patch().run { u32(inode(runs) + 8, 0) }.sealed())
        refused(CLUSTER_MAP, "$runs: record 0 refers back before the start", patch().record(runs, 0, (2 shl 12) or 1).sealed())
        refused(CLUSTER_MAP, "$runs: record 0 begins at 5", patch().record(runs, 0, (1 shl 12) or 5).sealed())
        refused(CLUSTER_MAP, "$runs: record 2 refers 3 back, not 2", patch().record(runs, 2, (2 shl 12) or 3).sealed())
        refused(CLUSTER_MAP, "$runs: record 1 has an unexpected size", patch().record(runs, 1, (2 shl 12) or 0x801).sealed())
        refused(CLUSTER_MAP, "$runs: unsupported second algorithm", patch().record(runs, 2, 3 shl 12).sealed())
        // A wrong head cuts the extent short. Behind the first pack its records have told where the next one begins.
        refused(CLUSTER_DATA, "$runs: LZ4 match past the end of the extent", patch().record(runs, 2, 1 shl 12).sealed())
        refused(CLUSTER_MAP, "$runs: extent ends in record 20, not 73", patch().record(runs, 20, 1 shl 12).sealed())
        refused(CLUSTER_MAP, "$runs: record 73 begins behind the end", patch().record(runs, 73, 993 + 1).sealed())
        refused(CLUSTER_MAP, "$runs: record 73 goes on behind the end", patch().record(runs, 73, (2 shl 12) or 73).sealed())

        // The data of one extent: zeros, then one LZ4 block. It begins with one letter that is repeated from there on.
        val data = patch().data(runs)
        val from = data + (0 until BLOCK).first { raw[data + it].toInt() != 0 }
        val stop = data + BLOCK
        check(raw[from].toInt() == 0x1f && raw[from + 1] == 'x'.code.toByte() && patch().u16(from + 2) == 1 && raw[from + 4].toInt() == -1)
        fun data(detail: String, change: Patch.() -> Patch) = refused(CLUSTER_DATA, "$runs: $detail", patch().change().sealed())
        data("LZ4 offset zero") { u16(from + 2, 0) }
        data("LZ4 offset 2 before the start, after 1 bytes") { u16(from + 2, 2) }
        data("LZ4 literals past the end of the cluster") { bytes(from, ByteArray(4) { -1 }) }
        data("LZ4 literals past the end of the cluster") { bytes(from + 1, raw.copyOfRange(from, stop - 1)).u8(from, 0) }
        data("LZ4 length cut short") { bytes(from + 4, ByteArray(stop - from - 4) { -1 }) }
        data("$BLOCK zeros before the data of a cluster") { bytes(from, ByteArray(stop - from)) }
        // A letter that is not the same one is no damage that the format can show. The digest does.
        val other = both(patch().u8(from + 1, 'y'.code).sealed()).entries.single { it.path == runs }
        check(other.sha256 != image.entries.single { it.path == runs }.sha256 && other.sha256 == digestOf(ByteArray(size) { if (it < 299_995) 'y'.code.toByte() else 'x'.code.toByte() })) { "$other" }

        val full = raw(golden("full")).let { Patch(it, both(it)) }
        fun full() = Patch(full.sound, full.image)
        val mixed = "/mixed"
        val rows = full.map(mixed) + 16
        // A plain extent never reaches over several records, as the compressed one behind it does.
        val long = full.plain(mixed).single() + 1
        val length = full.entry(mixed).size - long * BLOCK - full.u16(rows + long * 8 + 2)
        refused(CLUSTER_MAP, "$mixed: plain extent of $length bytes", full().u16(rows + long * 8, 0).sealed())
        // The short one at the end of this file has its bytes in the front of its block and only zeros behind them.
        val tiny = raw(golden("tiny")).let { Patch(it, both(it)) }
        val end = tiny.data("/packed") + BLOCK + 1_030
        check(tiny.sound[end - 1].toInt() != 0 && (end until tiny.data("/packed") + 2 * BLOCK).all { tiny.sound[it].toInt() == 0 })
        refused(UNACCOUNTED, "/packed data after the end of a plain extent", Patch(tiny.sound, tiny.image).u8(end, 1).sealed())
        val first = full.u32(rows + 4)
        refused(OUT_OF_BOUNDS, "$mixed data at ${full.sound.size}+${full.u32(full.inode(mixed) + 16) * BLOCK}", full().u32(rows + 4, full.sound.size / BLOCK).sealed())
        val heads = (0 until 12).filter { full.u16(rows + it * 8) != 2 }
        refused(CLUSTER_MAP, "$mixed: record ${heads[1]} has another address", full().u32(rows + heads[1] * 8 + 4, first).sealed())
        val back = (1 until 12).first { it !in heads }
        refused(CLUSTER_MAP, "$mixed: record $back repeats another offset", full().run { u16(rows + back * 8 + 2, u16(rows + back * 8 + 2) xor 1) }.sealed())
        refused(CLUSTER_MAP, "$mixed: record $back refers 9 back, not 1", full().u16(rows + back * 8 + 4, 9).sealed())
        refused(CLUSTER_MAP, "$mixed: record 1 begins at $BLOCK", full().u16(rows + 8, 1).u16(rows + 10, BLOCK).sealed())

        // fsck.erofs finds nothing wrong with the next three. A block behind the last extent belongs to its file, but no reading shows it.
        val tail = image.regions.last()
        val file = tail.owner.removeSuffix(" data")
        val claimed = patch().u32(patch().inode(file) + 16)
        check(patch().entry(file).compressed && tail.end == raw.size.toLong())
        refused(CLUSTER_MAP, "$file: clusters use $claimed blocks of ${claimed + 1}", patch().cut(raw.size + BLOCK).bytes(raw.size, ByteArray(BLOCK) { '!'.code.toByte() })
            .u32(SUPER + 0x24, blocks + 1).u32(patch().inode(file) + 16, claimed + 1).sealed())
        // An extent of three blocks in an image that promises at most two.
        val large = raw(golden("large")).let { Patch(it, both(it)) }
        check(large.u16(SUPER + 132) == 4)
        refused(CLUSTER_MAP, "/mixed: extent of 3 blocks, at most 2", large.u16(SUPER + 132, 2).sealed())
        // The upper half of the size, both owners and the number of links in the long inode, each with its highest bit.
        for (field in listOf(12, 24, 28, 44)) refused(INODE_FIELD, "/owner size, owner or link count", patch().run { u32(inode("/owner") + field, u32(inode("/owner") + field) or Int.MIN_VALUE) }.sealed())

        // The packer of the images that went out before numbered from zero. Only the profile for those takes it.
        val fromZero = patch().u32(patch().inode("/") + 20, 0).sealed()
        refused(INODE_FIELD, "/ ino 0", fromZero)
        refused(INODE_FIELD, "/ ino 0", fromZero, LZ4_NOINLINE_4K)
        check(readPaxReaderImage(fromZero, LZ4_PUBLISHED).entries.map { it.copy(ino = 0) } == both(raw).entries.map { it.copy(ino = 0) })

        // A directory that lists the one above it again.
        val table = patch().inode("/table")
        val deep = patch().run { attributes("/table/deep") + entry("/table/deep").xattrSize + 2 * 12 }
        check(patch().u32(deep) * 32 == patch().inode("/table/deep/deeper"))
        refused(REVISITED, "/table/deep/deeper nid ${table / 32}: hard link or cycle", patch().u32(deep, table / 32).sealed())
    },
    // Linux 5.15 cannot read an inline tail that goes on in the next block. The reader refuses it for every kind of node that has one.
    "tails" to {
        val target = "t".repeat(200)
        val label = "u:object_r:neutral_file:s0"
        fun lay(packed: Boolean, length: Int, fits: (String, Long, Long) -> Boolean) = NeutralImage(listOf(NeutralNode("/", null, mode = 0x1ed),
            NeutralNode("/link", NeutralBytes(target.take(length).toByteArray()), true, label = label, link = true, mode = 0x1ff),
            NeutralNode("/table", null, label = label, mode = 0x1ed)) + (0 until 20).map { none("/table/neutral-$it") }, packed = packed, fits = fits).bytes.array()
        val inside = { tail: Long, size: Long -> tail % BLOCK + size <= BLOCK }
        for ((packed, profile) in listOf(true to LZ4_NOINLINE, false to UNCOMPRESSED)) {
            for (path in listOf("/link", "/table", "/")) {
                val raw = lay(packed, 200) { node, tail, size -> inside(tail, size) != (node == path) }
                refused(OUT_OF_BOUNDS, "$path inline data crosses a block", raw, profile)
            }
            // Up to the last byte of a block is still inside.
            val length = (1..32).single { (32 + 12 + (4 + 7 + label.length + 1 + 3) / 4 * 4 + it) % 32 == 0 } + 96
            val full = lay(packed, length) { node, tail, size -> if (node == "/link") tail % BLOCK + size == BLOCK.toLong() else inside(tail, size) }
            check(readPaxReaderImage(full, profile).entries.single { it.path == "/link" }.link?.text == target.take(length))
        }
    },
    // The limits for a whole system image, and what lies just above each of them.
    "limits" to {
        fun flat(count: Int, name: (Int) -> String) = packedNeutral((1 until count).map { none(name(it)) })
        fun file(image: NeutralImage) = image.bytes.let { bytes -> bytes.write(fresh()).let { path -> try { LargeFile.open(path).use { readPaxReaderImage(it, LZ4_NOINLINE) } } finally { Files.delete(path) } } }
        fun refused(detail: String, image: NeutralImage) = outcome { file(image) }.let {
            check(it == PaxReaderRefusal(LIMIT, detail).toString()) { "expected $detail, got ${it.take(200)}" }
            println("  $detail")
        }
        check(MANY_INODES == 65536 && MANY_ENTRIES == 4 shl 20 && MANY_PATHS == 16L shl 20)
        val number: (Int) -> String = { "/n%06d".format(it) }
        println("  ${measureTimeMillis { check(file(flat(MANY_INODES, number)).entries.size == MANY_INODES) }} ms for $MANY_INODES nodes in a heap of ${Runtime.getRuntime().maxMemory()}")
        refused("${MANY_INODES + 1} inodes, at most $MANY_INODES", flat(MANY_INODES + 1, number))
        val names = flat(60_000) { "/" + "$it".padStart(60, 'n') }
        refused("/: ${names.expected.first().size} bytes of directories so far, at most $MANY_ENTRIES", names)
        val deep = (1..4).map { level -> NeutralNode((1..level).joinToString("") { "/" + "d".repeat(250) }, null, mode = 0x1ed) }
        val paths = packedNeutral(deep + (1..17_000).map { none(deep.last().path + number(it)) })
        val sum = generateSequence(1L + deep.sumOf { it.path.length }) { it + deep.last().path.length + 8 }.first { it > MANY_PATHS }
        refused("$sum characters of paths so far, at most $MANY_PATHS", paths)
        // One extent over 2049 records. Its data is not looked at any more, and no packer makes such an extent.
        val small = packedNeutral(listOf(none("/z")))
        val inode = small.inodeAt("/z")
        val map = (inode + 32 + small.expected.last().xattrSize + 7) / 8 * 8 + 16
        val records = ByteBuffer.allocate(2049 * 8).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 2049) records.putShort(if (i == 0) 1 else 2).putShort(0).putShort((if (i == 0) 6 else minOf(i, 2047)).toShort()).putShort((if (i == 0) 0 else 2049 - i).toShort())
        val raw = small.bytes.array().copyOf(7 * BLOCK)
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).putInt(SUPER + 0x24, 7).putShort(inode.toInt(), 2).putInt(inode.toInt() + 8, 2049 * BLOCK).putInt(inode.toInt() + 16, 1)
        records.array().copyInto(raw, map.toInt())
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).putInt(SUPER + 4, paxReaderChecksum(raw).toInt())
        refused(LIMIT, "/z: extent of more than 2048 records, at most 2048", raw)
        // The neutral profile keeps the limits it had.
        val neutral = PaxReaderProfile.UNCOMPRESSED.limits
        check(neutral.bytes == 1 shl 20 && neutral.inodes == 4096 && neutral.directories == neutral.bytes && neutral.depth == 32 && neutral.path == 1024)
    },
    // A long value on every node would fill the heap although each of the numbers above is kept.
    "values" to {
        val number: (Int) -> String = { "/n%06d".format(it) }
        fun label(size: Int) = "u:object_r:".padEnd(size - 4, 'a') + ":s0" // with the NUL behind it
        check(PaxReaderProfile.entries.all { it.limits.label == 256 } && MANY_TARGETS == 4L shl 20 && UNCOMPRESSED.limits.targets == 4096L * BLOCK)
        for ((packed, profile) in listOf(true to LZ4_NOINLINE, false to UNCOMPRESSED)) for (shared in listOf(false, true)) {
            fun image(size: Int) = NeutralImage(listOf(NeutralNode("/", null, mode = 0x1ed)) + listOf("/a", "/b").map { none(it, shared = shared, label = label(size)) }, packed = packed).bytes.array()
            val (_, a, b) = readPaxReaderImage(image(256), profile).entries
            check(a.label == label(256) && a.label === b.label) { "equal labels are kept twice" }
            refused(LIMIT, "/a label of 257 bytes, at most 256", image(257), profile)
        }
        fun file(image: NeutralImage) = onDisk(image.bytes) { readPaxReaderImage(it, LZ4_NOINLINE) }
        fun refused(detail: String, image: NeutralImage) = outcome { file(image) }.let {
            check(it == PaxReaderRefusal(LIMIT, detail).toString()) { "expected $detail, got ${it.take(200)}" }
            println("  $detail")
        }
        // One long label in the shared area for all nodes of a small image. Every node had a String of its own.
        val one = label(4_016)
        val long = packedNeutral((1..65_000).map { none(number(it), shared = true, label = one) })
        check(long.bytes.size < 6 shl 20) { "${long.bytes.size} bytes" }
        refused("/n000001 label of 4016 bytes, at most 256", long)
        // As many different labels as there are nodes, each of them as long as it may be.
        val labels = file(packedNeutral((1 until MANY_INODES).map { none(number(it), label = "u:object_r:n%06d_".format(it).padEnd(252, 'a') + ":s0") })).entries
        check(labels.drop(1).map { it.label }.toSet().size == MANY_INODES - 1 && labels.last().label.length == 255)
        val full = (1..1024).map { link(number(it), 4095) } + link(number(1025), 1024)
        check(file(packedNeutral(full)).entries.sumOf { it.link?.text?.length?.toLong() ?: 0L } == MANY_TARGETS)
        refused("/n001026: ${MANY_TARGETS + 1} bytes of link targets so far, at most $MANY_TARGETS", packedNeutral(full + link(number(1026), 1)))
        refused("/n001076: ${1076 * 3900} bytes of link targets so far, at most $MANY_TARGETS", packedNeutral((1..1100).map { link(number(it), 3900) }))
    },
    // Absent, present with nothing in it, and present: three answers that stay apart up to the comparison with an audited tree.
    "capability" to {
        val golden = golden("compact")
        val raw = raw(golden)
        val image = both(raw)
        val read = image.entries.filter { it.capability != null }.associate { it.path to checkNotNull(it.capability) }
        check(read == mapOf(
            "/capability" to PaxReaderCapability("0100000200300000000000002000000000000000", 2, true, 0x2000003000uL, 0uL, null),
            "/capability-root" to PaxReaderCapability("00000003000400000004000000000000" + "00000000e8030000", 3, false, 0x400uL, 0x400uL, 1000),
            "/capability-zero" to PaxReaderCapability("0000000200000000000000000000000000000000", 2, false, 0uL, 0uL, null))) { "$read" }

        val v2 = capability(0x02000001, 0x3000, 0, 0, 0)
        for (shared in listOf(false, true)) {
            val made = packedNeutral(listOf(none("/a", v2, shared), none("/b", v2, shared), none("/c", null, shared), none("/d", capability(0x01000000, 1, 2), shared)))
            val entries = both(made.bytes.array()).entries
            check(entries == made.expected && entries.map { it.capability?.permitted } == listOf(null, 0x3000uL, 0x3000uL, null, 1uL) && entries.last().capability?.version == 1)
        }
        // Two copies of one value in the shared area say the same in two ways. The first case has nothing but the capability twice.
        fun twice(label: String) = packedNeutral(listOf(none("/a", v2, true), none("/b", v2, true, label, 1))).bytes.array()
        refused(XATTR_SHARED, "/b refers to a second copy of a shared capability", twice("u:object_r:neutral_other:s0"))
        refused(XATTR_SHARED, "/b refers to a second copy of a shared label", twice("u:object_r:neutral_file:s0"))
        fun one(value: ByteArray) = packedNeutral(listOf(none("/a", value))).bytes.array()
        refused(CAPABILITY, "/a capability of 0 bytes", one(ByteArray(0)))
        refused(CAPABILITY, "/a capability version 4", one(capability(0x04000001, 0, 0, 0, 0)))
        refused(CAPABILITY, "/a capability of 24 bytes in version 2", one(capability(0x02000001, 0, 0, 0, 0, 0)))
        refused(CAPABILITY, "/a capability of 19 bytes in version 2", one(v2.copyOf(19)))
        refused(CAPABILITY, "/a capability with unknown flags", one(capability(0x02000003, 0, 0, 0, 0)))
        // Header, label and capability of /capability lie in this order behind its inode.
        fun patch() = Patch(raw, image)
        val area = patch().attributes("/capability")
        val second = area + 12 + (4 + 7 + "u:object_r:neutral_exec:s0".length + 1 + 3) / 4 * 4
        check(raw[second].toInt() == 10 && raw[second + 1].toInt() == 6)
        refused(XATTR_NAME, "/capability has an attribute other than security.selinux and security.capability", patch().u8(second + 4, 'C'.code).sealed())
        refused(XATTR_NAME, "/capability has an attribute other than security.selinux and security.capability", patch().u8(second + 1, 1).sealed())
        refused(XATTR_NAME, "/capability has security.selinux twice",
            patch().bytes(second, byteArrayOf(7, 6, 25, 0) + "selinux".toByteArray() + "u:object_r:neutral_e:s0".padEnd(25, '\u0000').toByteArray()).sealed())
        refused(XATTR_FILTER, "/capability name filter", patch().u32(area, -1).sealed())
        refused(XATTR_AREA, "/capability attribute area too short", patch().u16(second + 2, 40).sealed())

        // The comparison demands an empty mask of every node, and only the absence of the attribute is one.
        val entries = image.entries.map { it.fact() }
        val nodes = entries.map {
            val payload = when (it.type) {
                PaxReaderType.DIRECTORY -> Payload.Directory
                PaxReaderType.FILE -> Payload.Regular(checkNotNull(it.size), checkNotNull(it.sha256))
                PaxReaderType.SYMLINK -> Payload.Symlink(checkNotNull(it.link))
            }
            PrepackTreeAudit.Entry(it.path.drop(1), PrepackTreeAudit.Node(payload, ImageAttributes(it.mode.toString(8).padStart(4, '0'), it.uid, it.gid, it.label)))
        }
        fun compare(masks: Map<String, ULong>): PackReadCompare.Report {
            val subject = PackReadCompare.Subject("demo01", PrepackTreeAudit.Binding("1a".repeat(32), "2b".repeat(32), "system"), golden.sha256)
            val metadata = ImageMetadataWriter.VerifiedInventory(with(subject.binding) { ImageMetadataWriter.Binding(layoutId, baseArtifactSha256, partition) },
                nodes.map { (path, node) -> ImageMetadataWriter.VerifiedNode(path, when (node.payload) {
                    Payload.Directory -> ImageMetadataWriter.Kind.DIRECTORY
                    is Payload.Regular -> ImageMetadataWriter.Kind.REGULAR
                    is Payload.Symlink -> ImageMetadataWriter.Kind.SYMLINK
                }, masks["/$path"] ?: 0uL) }, setOf("neutral_file"))
            val readback = onDisk(raw) { path -> LargeFile.open(path).use { PackHandoff.readback(it, "system", LZ4_NOINLINE) } }
            return PackReadCompare.compare(PackReadCompare.Reference(subject, nodes, metadata), readback)
        }
        val report = compare(emptyMap())
        check(report.verdict == Verdict.DIFFERENT && report.differences == read.entries.sortedBy { it.key }.map { (path, value) -> Difference(path.drop(1), Field.CAPABILITY, "absent", value.hex) }) { report.summary() }
        check(runCatching { report.requireExact() }.isFailure)
        println("  ${report.summary()}")
        // Evidence of the same bits explains the first one only: the others differ in more than their mask.
        check(compare(read.mapValues { it.value.permitted }).differences.map { it.path } == listOf("capability-root", "capability-zero"))
        check(onDisk(raw) { path -> LargeFile.open(path).use { runCatching { PackHandoff.readback(it, "system") } } }.exceptionOrNull() is PaxReaderRefusal)
        val seen = onDisk(raw) { path -> LargeFile.open(path).use { PackHandoff.readback(it, "system", LZ4_NOINLINE) } }.nodes.associate { it.path to it.capability }
        check(seen["capability-zero"] == Capability.Raw("0000000200000000000000000000000000000000") && seen["small"] == Capability.Absent && null !in seen.values)
    },
    // No comparison with an audited tree knows a time. So the readback, the table and the check of a local image have to agree on it.
    "times" to {
        fun agree(raw: ByteArray, vararg own: String) {
            val rows = onDisk(NeutralBytes(raw)) { paxReaderTable(it, LZ4_NOINLINE) }.lines().map { it.split('\t') }
            check(rows.filter { it.first() == "node" && it.last() == "own" }.map { "/" + it[1].removePrefix(".") } == own.toList()) { "table" }
            var seen: PaxReaderImage? = null
            val read = runCatching { onDisk(NeutralBytes(raw)) { file -> PackHandoff.readback(file, "system", LZ4_NOINLINE) { seen = it } } }
            val image = checkNotNull(seen)
            val local = runCatching { PackImageFacts(image).requireProfile() }.exceptionOrNull()
            if (own.isEmpty()) check(read.getOrThrow().nodes.size == image.entries.size && local == null) { "$local" } else {
                val expected = "NODE_TIME: ${own.size} nodes have a time of their own, the first is ${own.first()}"
                val error = read.exceptionOrNull()
                check(error is PaxReaderRefusal && error.reason == NODE_TIME && error.message == expected) { "expected $expected, got $error" }
                check(local is PackInputsRefused && local.issue == PackInputsIssue.IMAGE_TIMES) { "$local" }
                println("  $expected")
            }
        }
        for (golden in goldens) if (golden.ownTimes) agree(raw(golden), "/d", "/packed") else agree(raw(golden))
        // /d/plain has a large owner and so the time of the image in its own inode. One second or one nanosecond makes it another.
        fun tiny() = raw(golden("tiny")).let { Patch(it, both(it)) }
        check(tiny().entry("/d/plain").modified?.epochSecond == PACKED_EPOCH)
        for (field in listOf(32, 40)) agree(tiny().run { u32(inode("/d/plain") + field, u32(inode("/d/plain") + field) + 1) }.sealed(), "/d/plain")
        agree(tiny().u32(SUPER + 0x18, PACKED_EPOCH.toInt() + 1).sealed(), "/d/plain")
        // Apart from their times the two images say the same of every node.
        val twins = listOf("tiny", "tiny-own-time").map { both(raw(golden(it))).entries.map { entry -> entry.fact().copy(modified = null) } }
        check(twins[0] == twins[1]) { "the two images differ in more than their times" }
    },
    // An extent longer than one read of LargeFile. No golden image has one, so both sources are asked for it directly.
    "window" to {
        val raw = PackedContent.noise((1 shl 20) + 3 * BLOCK, 12)
        onDisk(NeutralBytes(raw)) { file ->
            for (size in listOf(BLOCK, LargeFile.WINDOW, LargeFile.WINDOW + BLOCK, 3 * LargeFile.WINDOW - BLOCK, 1 shl 20)) for (start in listOf(0, 3 * BLOCK)) {
                val want = raw.copyOfRange(start, start + size)
                check(PaxReaderArray(raw).cluster(start.toLong(), size).contentEquals(want)) { "$size bytes at $start of the array" }
                check(PaxReaderFile(file).cluster(start.toLong(), size).contentEquals(want)) { "$size bytes at $start of the file" }
            }
        }
    },
    "lz4" to {
        val abc = "abcdefghijklmnopqrstuvwxyz".toByteArray()
        val five = abc.copyOf(5)
        // The last match begins at least twelve bytes before the end, and the shortest one has four.
        val eight = abc.copyOf(8)
        check(HexFormat.of().formatHex(Lz4Writer().sequence(abc.copyOf(1), 1, 20).last(five).block()) == "1f610100015061626364" + "65")
        val random = Random(1)
        var bytes = 0L
        fun sound(writer: Lz4Writer) {
            val plain = writer.plain()
            for (before in listOf(0, 17)) check(unpacked(writer.block(), plain.size.toLong(), before).contentEquals(plain)) { "${plain.size} bytes" }
            bytes += plain.size
        }
        for (size in listOf(1, 4, 14, 15, 16, 269, 270, 271, 100_000)) sound(Lz4Writer().last(ByteArray(size) { 'z'.code.toByte() }))
        for (offset in listOf(1, 2, 3, 23, 24, 25, 26)) for (match in listOf(4, 18, 19, 20, 24, 25, 26, 273, 274, 300_000)) sound(Lz4Writer().sequence(abc, offset, match).last(eight))
        // Over the borders of the window, as far back as an offset reaches.
        for (literals in listOf(65_535, 65_536, 262_143, 262_144, 262_145)) for (offset in listOf(1, 65_535)) for (match in listOf(4, 70_000, 262_144))
            sound(Lz4Writer().sequence(PackedContent.noise(literals, 3), offset, match).last(eight))
        repeat(200) {
            val writer = Lz4Writer()
            repeat(1 + random.nextInt(40)) {
                val literals = PackedContent.noise(1 + random.nextInt(if (random.nextInt(8) == 0) 5_000 else 30), random.nextLong())
                val most = minOf(65_535, writer.plain().size + literals.size)
                writer.sequence(literals, 1 + random.nextInt(most), 4 + random.nextInt(if (random.nextInt(8) == 0) 20_000 else 40))
            }
            sound(writer.last(PackedContent.noise(8 + random.nextInt(20), 4)))
        }
        println("  $bytes bytes from written sequences")

        val writer = Lz4Writer().sequence(five, 5, 20).last(five)
        val block = writer.block()
        check(unpacked(block, 30).contentEquals(writer.plain()))
        lz4Refused("sequence cut short", ByteArray(0), 30)
        lz4Refused("offset zero", Lz4Writer().sequence(five, 0, 20).last(five).block(), 30)
        lz4Refused("offset 6 before the start, after 5 bytes", Lz4Writer().sequence(five, 6, 20).last(five).block(), 30)
        lz4Refused("offset cut short", block.copyOf(7), 30)
        lz4Refused("length cut short", block.copyOf(8), 30)
        lz4Refused("sequence cut short", block.copyOf(9), 30)
        lz4Refused("literals past the end of the cluster", block.copyOf(block.size - 1), 30)
        lz4Refused("literals past the end of the cluster", byteArrayOf(-16, -1, -1, -1, 0), 1 shl 20)
        lz4Refused("match past the end of the extent", block, 29)
        lz4Refused("literals past the end of the extent", block, 4)
        lz4Refused("match past the end of the extent", block, 24)
        lz4Refused("gives 30 bytes of 31", block, 31)
        lz4Refused("gives 29 bytes of 30", Lz4Writer().sequence(five, 5, 20).last(five.copyOf(4)).block(), 30)
        lz4Refused("match too close to the end of the extent", Lz4Writer().sequence(five, 5, 6).last(five).block(), 16)
        // Nothing is kept from the block before.
        val decoder = PaxReaderLz4()
        decoder.unpack(block, 0, 30, "/x") { _, _, _ -> }
        check(runCatching { decoder.unpack(Lz4Writer().sequence(five, 9, 20).last(five).block(), 0, 30, "/x") { _, _, _ -> } }.exceptionOrNull() is PaxReaderRefusal)
    },
    // Every byte of small images damaged in turn: a refusal by name, another reading, or bytes that unpack to the same file.
    "sweep" to {
        val reasons = sortedSetOf<PaxReaderReason>()
        for (golden in goldens.filter { it.tree == "tiny" }) {
            val raw = raw(golden)
            val image = both(raw)
            val sound = image.toString()
            val meaning = java.util.TreeMap(image.regions.associateBy { it.start })
            var refused = 0
            var other = 0
            var equal = 0
            val time = measureTimeMillis {
                damagedBytes(raw) { at, copy ->
                    val outcome = outcome { readPaxReaderImage(copy, LZ4_NOINLINE) }
                    when {
                        "Refusal: " in outcome -> { refused++; reasons += PaxReaderReason.valueOf(outcome.substringAfter(": ").substringBefore(":")) }
                        outcome != sound -> other++
                        else -> {
                            // A byte of a match can say the same in another way, the length of a label can leave out
                            // its NUL, and the most blocks of an extent are only a bound. No other byte can.
                            val region = checkNotNull(meaning.floorEntry(at.toLong())).value
                            val known = when (region.owner) {
                                "/packed data", "/tool data" -> true
                                "compression settings" -> at - region.start in 4L..5L
                                else -> region.owner.endsWith(" xattrs") && at - region.start == 14L
                            }
                            check(known) { "byte $at of ${region.owner} at ${region.start} has no meaning" }
                            equal++
                        }
                    }
                }
            }
            println("  ${golden.name} refused=$refused other=$other equal=$equal in $time ms")
        }
        println("  $reasons")
        check(reasons.containsAll(listOf(CLUSTER_MAP, CLUSTER_DATA, CAPABILITY)) && LIMIT !in reasons)
    },
)

/** Three wrong values for every byte, with the checksum repaired. */
private fun damagedBytes(image: ByteArray, use: (Int, ByteArray) -> Unit) {
    val raw = image.clone()
    for (at in raw.indices) for (mask in listOf(1, 0x80, 0xff)) {
        raw[at] = (image[at].toInt() xor mask).toByte()
        if (at < BLOCK && at !in SUPER + 4 until SUPER + 8) NeutralImage.little(4).putInt(paxReaderChecksum(raw).toInt()).array().copyInto(raw, SUPER + 4)
        use(at, raw)
        raw[at] = image[at]
        image.copyInto(raw, SUPER + 4, SUPER + 4, SUPER + 8)
    }
}

/** Arguments: directory of the fixtures, scratch directory, then all or case names separated by commas. */
fun main(args: Array<String>) {
    val names = if (args[2] == "all") cases.keys else args[2].split(',').toSet()
    require(names.isNotEmpty() && names.all { it in cases }) { "unknown selection" }
    val lab = PackedLab(Path.of(args[0]).toRealPath(), Path.of(args[1]).toRealPath())
    for (name in names) {
        println("RUN $name")
        println("  ${measureTimeMillis { cases.getValue(name)(lab) }} ms")
    }
    println("PAXREADER PACKED ${names.size}/${cases.size} synthetic images only")
}
