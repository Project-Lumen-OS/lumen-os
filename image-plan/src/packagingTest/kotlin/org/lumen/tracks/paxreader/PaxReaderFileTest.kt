// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.paxreader

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.WRITE
import kotlin.random.Random
import kotlin.system.measureTimeMillis
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.largeio.LargeFile
import org.lumen.tracks.largeio.LargeFileReason
import org.lumen.tracks.largeio.LargeFileRefusal

// One parser behind two inputs. Every image is generated here from neutral bytes: no packer, mount or device.
private const val OTHER = "u:object_r:neutral_other:s0"

internal fun noise(size: Int, seed: Int = size) = NeutralBytes(Random(seed).nextBytes(size))
private fun directory(path: String, inline: Boolean = true) = NeutralNode(path, null, inline, mode = 0x1ed)
private fun link(path: String, target: String, inline: Boolean = true, shared: Boolean = false, label: String = OTHER) =
    NeutralNode(path, NeutralBytes(target.toByteArray()), inline, shared, label, 0x1ff, link = true)
private fun long(count: Int, parent: String, size: Int) = (0 until count).map { NeutralNode("$parent/${"$it".padStart(size, 'n')}", noise(0), inline = false) }

/** Together they take every accepting branch of the parser. */
internal fun neutralSamples(): Map<String, NeutralImage> = linkedMapOf(
    "small" to NeutralImage(listOf(directory("/"), directory("/d"), directory("/d/none"),
        NeutralNode("/d/one", noise(1), uid = 1000, gid = 2000, mode = 0x1ff), NeutralNode("/empty", noise(0)), NeutralNode("/tail", noise(5), inline = true))),
    "blocks" to NeutralImage(listOf(directory("/"), NeutralNode("/a", noise(BLOCK)), NeutralNode("/b", noise(BLOCK + 1)),
        NeutralNode("/c", noise(2 * BLOCK + 808), inline = true), NeutralNode("/d", noise(BLOCK + 1), inline = true))),
    "shared" to NeutralImage(listOf(directory("/"), NeutralNode("/a", noise(9), true, true), NeutralNode("/b", noise(9), true, true, OTHER),
        NeutralNode("/c", noise(0), false, true), NeutralNode("/d", noise(0), false, false, OTHER)), ino = { 5L - it }),
    // Directories of several blocks, and enough inodes for a label that crosses a block.
    "tables" to NeutralImage(listOf(directory("/"), directory("/inline"), directory("/plain", false)) +
        long(20, "/inline", 220) + long(36, "/plain", 230)),
    // The bytes of a file as targets of links, targets that lead nowhere, and the longest one in a block and behind an inode.
    "links" to NeutralImage(listOf(directory("/"), directory("/d"), NeutralNode("/d/file", NeutralBytes("file".toByteArray()), true),
        link("/d/inline", "file"), link("/d/plain", "file", false), link("/loop", "loop", shared = true), link("/name", "/нет такого"),
        link("/long", "x".repeat(4095), false), link("/edge", "y".repeat(4095), label = "u:object_r:neutral_link_that_fills_up:s0"))),
)

/** Only a refusal of the parser counts. Anything else, one of [LargeFile] included, fails the test. */
internal fun outcome(read: () -> PaxReaderImage): String = try { read().toString() } catch (e: PaxReaderRefusal) { e.toString() }

/** Changes [at] behind the first block, which has a checksum. */
private fun NeutralBytes.patched(at: Long, bytes: ByteBuffer) = NeutralBytes(size, parts + (at to bytes.array())).also { check(at >= BLOCK) }

internal class FileLab(private val scratch: Path) {
    private var serial = 0
    fun fresh(): Path = scratch.resolve("image${serial++}")

    fun <T> onDisk(bytes: NeutralBytes, use: (LargeFile) -> T): T {
        val path = bytes.write(fresh())
        try { return LargeFile.open(path).use(use) } finally { Files.delete(path) }
    }

    fun file(image: NeutralImage): PaxReaderImage = onDisk(image.bytes) { readPaxReaderImage(it) }.also {
        check(it.entries == image.expected) { "read ${it.entries}\nexpected ${image.expected}" }
    }

    fun both(image: NeutralImage): PaxReaderImage = file(image).also { check(it == readPaxReaderImage(image.bytes.array())) }

    fun refused(reason: PaxReaderReason, detail: String, read: () -> PaxReaderImage) {
        val expected = PaxReaderRefusal(reason, detail).toString()
        val actual = outcome(read)
        check(actual == expected) { "expected $expected, got ${actual.take(200)}" }
    }

    fun refusedByBoth(image: NeutralBytes, reason: PaxReaderReason, detail: String) {
        refused(reason, detail) { readPaxReaderImage(image.array()) }
        refused(reason, detail) { onDisk(image) { readPaxReaderImage(it) } }
    }

    fun lost(expected: Set<LargeFileReason>, image: NeutralBytes, change: (Path) -> Unit) {
        val path = image.write(fresh())
        LargeFile.open(path).use { file ->
            change(path)
            val error = runCatching { readPaxReaderImage(file) }.exceptionOrNull()
            check(error is LargeFileRefusal && error.reason in expected) { "expected $expected, got $error" }
        }
        Files.deleteIfExists(path)
    }
}

internal fun flat(count: Int, ino: (Int) -> Long = { it + 1L }) = NeutralImage(listOf(directory("/")) +
    (1 until count).map { NeutralNode("/f${"$it".padStart(5, '0')}", noise(0), shared = true) }, ino = ino)

private val cases: Map<String, FileLab.() -> Unit> = linkedMapOf(
    "equal" to {
        val read = neutralSamples().values.map { both(it) }
        check(read.flatMap { it.entries }.filter { it.type == PaxReaderType.SYMLINK }.map { it.link?.text?.length }.toSet() == setOf(4, 11, 4095))
        check(read.flatMap { it.regions }.any { it.owner.endsWith(" xattrs") && it.start / BLOCK != (it.end - 1) / BLOCK }) { "no label crosses a block" }
        val raw = neutralSamples().getValue("blocks").bytes.array()
        for (size in listOf(0, 1, SUPER, BLOCK - 1, BLOCK, raw.size - 1, raw.size + 1, raw.size + BLOCK)) {
            val array = outcome { readPaxReaderImage(raw.copyOf(size)) }
            check(LargeFile.open(Files.write(fresh(), raw.copyOf(size))).use { outcome { readPaxReaderImage(it) } } == array && "Refusal" in array) { "$size bytes" }
        }
    },
    // One damage for each refusal that belongs to every image. In a compressed one paxReaderPackedTest damages every single byte, in its case sweep.
    "damage" to {
        val samples = neutralSamples()
        // The first ones are not used by the parser or belong to compression, and LIMIT has cases of its own.
        val left = PaxReaderReason.entries.filter { it > PaxReaderReason.LIMIT }.toMutableSet()
        fun wrong(reason: PaxReaderReason, detail: String, sample: String = "small", sealed: Boolean = true, change: ByteBuffer.(NeutralImage) -> Unit) {
            val image = samples.getValue(sample)
            val raw = image.bytes.array()
            val view = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply { change(image) }
            // Otherwise nothing behind the checksum would be reached.
            if (sealed) view.putInt(SUPER + 4, paxReaderChecksum(raw).toInt())
            refusedByBoth(NeutralBytes(raw), reason, detail)
            check(left.remove(reason)) { "$reason twice" }
        }
        fun NeutralImage.inode(path: String) = inodeAt(path).toInt()
        fun NeutralImage.node(path: String) = expected.single { it.path == path }
        /** What is kept behind the inode and its attributes: here the table of the root or the target of a link. */
        fun NeutralImage.inline(path: String) = inode(path) + 32 + node(path).xattrSize
        /** The entries of the root are . .. d empty tail, with 12 bytes for each before the names. */
        fun NeutralImage.entry(index: Int) = inline("/") + index * 12

        wrong(PaxReaderReason.SIZE, "2 blocks present, 1 declared") { putInt(SUPER + 36, 1) }
        wrong(PaxReaderReason.BOOT_AREA, "data before the superblock") { put(0, 1) }
        wrong(PaxReaderReason.MAGIC, "not EROFS") { put(SUPER, 0) }
        wrong(PaxReaderReason.CHECKSUM, "superblock block CRC32C", sealed = false) { putInt(SUPER + 4, getInt(SUPER + 4) xor 1) }
        wrong(PaxReaderReason.SUPERBLOCK, "unsupported shared attribute block 2") { putInt(SUPER + 44, 2) }
        wrong(PaxReaderReason.ROOT, "root is not a directory") { putShort(SUPER + 14, it.node("/empty").nid.toShort()) }
        wrong(PaxReaderReason.INODE_COUNT, "7 declared, 6 reachable") { putLong(SUPER + 16, 7) }
        wrong(PaxReaderReason.OUT_OF_BOUNDS, "/empty nid 1048576") { putLong(it.entry(3), 1 shl 20) }
        wrong(PaxReaderReason.REVISITED, "/tail nid ${samples.getValue("small").node("/empty").nid}: hard link or cycle") { putLong(it.entry(4), it.node("/empty").nid) }
        wrong(PaxReaderReason.OVERLAP, "/b data and /a data", "blocks") { putInt(it.inode("/b") + 16, getInt(it.inode("/a") + 16)) }
        wrong(PaxReaderReason.UNACCOUNTED, "/d/one data after its end") { putShort(getInt(it.inode("/d/one") + 16) * BLOCK + 1, 1) }

        wrong(PaxReaderReason.INODE_FORMAT, "/empty format 6") { putShort(it.inode("/empty"), 6) }
        wrong(PaxReaderReason.INODE_TYPE, "/empty mode 10644") { putShort(it.inode("/empty") + 4, 0x11a4) }
        wrong(PaxReaderReason.INODE_FIELD, "/empty time offset or reserved field") { putInt(it.inode("/empty") + 28, 1) }
        wrong(PaxReaderReason.LINKS, "/empty links 2, expected 1") { putShort(it.inode("/empty") + 6, 2) }
        wrong(PaxReaderReason.DATA_LAYOUT, "/empty: block address 1") { putInt(it.inode("/empty") + 16, 1) }
        wrong(PaxReaderReason.LINK, "/d/inline target NUL", "links") { put(it.inline("/d/inline"), 0) }

        wrong(PaxReaderReason.XATTR_FILTER, "/empty name filter") { putInt(it.inode("/empty") + 32, 0) }
        wrong(PaxReaderReason.XATTR_SHARED, "/empty shared or reserved attribute header") { put(it.inode("/empty") + 37, 1) }
        wrong(PaxReaderReason.XATTR_NAME, "/empty has an attribute other than security.selinux") { put(it.inode("/empty") + 45, 1) }
        wrong(PaxReaderReason.XATTR_AREA, "/empty has unexplained attribute data") { putShort(it.inode("/empty") + 46, 1) }
        wrong(PaxReaderReason.LABEL, "/empty malformed label") { put(it.inode("/empty") + 55, 'x'.code.toByte()) }

        wrong(PaxReaderReason.DIRECTORY, "/ name table") { putShort(it.entry(0) + 8, 1) }
        wrong(PaxReaderReason.ENTRY_TYPE, "/tail listed as type 2") { put(it.entry(4) + 10, 2) }
        wrong(PaxReaderReason.ENTRY_NAME, "/ unsupported name") { put(it.entry(0) + it.node("/").size.toInt() - 1, 0x7f) }
        check(left.isEmpty()) { "no damage for $left" }
    },
    // Only the length of such a target may be looked at: a block, more than one read of LargeFile, more than an array.
    "longTargets" to {
        for (size in listOf(BLOCK.toLong(), LargeFile.WINDOW + 1L, Int.MAX_VALUE + 9L)) {
            val image = NeutralImage(listOf(directory("/"), NeutralNode("/target", NeutralBytes(size, listOf(0L to byteArrayOf(0x78))))), far = true)
            val turned = image.bytes.patched(image.inodeAt("/target") + 4, NeutralImage.little(2).putShort(0xa1ff.toShort()))
            if (turned.size <= PaxReaderLimits().bytes) refusedByBoth(turned, PaxReaderReason.LINK, "/target target LIMIT")
            else refused(PaxReaderReason.LINK, "/target target LIMIT") { onDisk(turned) { readPaxReaderImage(it) } }
        }
    },
    "overOneMebibyte" to {
        val limit = PaxReaderLimits().bytes
        check(limit == 1 shl 20) { "the limit of the array was changed to $limit" }
        fun image(size: Int) = NeutralImage(listOf(directory("/"), NeutralNode("/data", noise(size)), NeutralNode("/tail", noise(BLOCK + 700), true)))
        check(image(254 * BLOCK).also { both(it) }.bytes.size == limit.toLong())
        for (size in listOf(254 * BLOCK + 1, 3 * limit + 17)) {
            val image = image(size)
            refused(PaxReaderReason.LIMIT, "${image.bytes.size} bytes, at most $limit") { readPaxReaderImage(image.bytes.array()) }
            val read = file(image)
            println("  ${image.bytes.size} bytes, /data ${read.entries[1].size} ${read.entries[1].sha256}")
        }
    },
    "longOffsets" to {
        val gib = 1L shl 30
        val mark = noise(4099).parts.single().second
        val image = NeutralImage(listOf(directory("/"),
            NeutralNode("/a", NeutralBytes(3 * gib + 5, listOf(0L to mark, 2 * gib - 4100 to mark, 3 * gib + 5 - mark.size to mark))),
            NeutralNode("/b", NeutralBytes(2 * gib, listOf(gib - 77 to mark, 2 * gib - mark.size to mark))),
            directory("/far"), directory("/far/table", false), NeutralNode("/far/inline", noise(BLOCK + 900), true),
            NeutralNode("/far/one", noise(3), true, true), NeutralNode("/far/two", noise(2 * BLOCK + 1), false, true, OTHER),
            link("/far/link", "../a"), link("/far/plain", "/far/table", false)) +
            long(30, "/far/table", 200), far = true)
        val heap = Runtime.getRuntime().maxMemory()
        check(image.inodeAt("/far/one") > 5 * gib && heap < gib / 2) { "inode at ${image.inodeAt("/far/one")}, heap $heap" }
        val read = file(image)
        check(read.regions.last().end > 5 * gib && read.regions.any { it.owner.startsWith("shared attribute") && it.start > 5 * gib })
        println("  ${image.bytes.size} bytes in a heap of $heap")
    },
    "inodes" to {
        val limit = PaxReaderLimits().inodes
        val full = flat(limit)
        both(full)
        both(flat(limit) { (limit - it).toLong() })
        refusedByBoth(flat(limit + 1).bytes, PaxReaderReason.LIMIT, "${limit + 1} inodes, at most $limit")
        val last = "/f${"${limit - 1}".padStart(5, '0')}"
        for (ino in listOf(0, 1, 2, limit / 2, limit - 1, limit + 1, -1)) {
            refusedByBoth(full.bytes.patched(full.inodeAt(last) + 20, NeutralImage.little(4).putInt(ino)), PaxReaderReason.INODE_FIELD,
                "$last ino ${ino.toUInt()}")
        }
        // The number of a directory whose children are still being read.
        val nested = NeutralImage(listOf(directory("/"), directory("/d"), NeutralNode("/d/x", noise(2), true)), far = true)
        both(nested)
        refusedByBoth(nested.bytes.patched(nested.inodeAt("/d/x") + 20, NeutralImage.little(4).putInt(2)), PaxReaderReason.INODE_FIELD, "/d/x ino 2")
    },
    "directories" to {
        val limit = PaxReaderLimits().bytes
        val first = listOf(directory("/"), directory("/a")) + long(2300, "/a", 250)
        file(NeutralImage(first))
        val both = NeutralImage(first + directory("/b") + long(1750, "/b", 250))
        val sum = both.expected.filter { it.type == PaxReaderType.DIRECTORY }.sumOf { it.size }
        refused(PaxReaderReason.LIMIT, "/b: $sum bytes of directories so far, at most $limit") { onDisk(both.bytes) { readPaxReaderImage(it) } }
        // A directory of 2 GiB is refused by its size, before any of its blocks is read.
        val size = 1L shl 31
        val huge = NeutralImage(listOf(directory("/"), NeutralNode("/huge", NeutralBytes(size, emptyList()))), far = true)
        val turned = huge.bytes.patched(huge.inodeAt("/huge") + 4, NeutralImage.little(2).putShort(0x41ed))
        val root = huge.expected.first().size
        refused(PaxReaderReason.LIMIT, "/huge: ${root + size} bytes of directories so far, at most $limit") { onDisk(turned) { readPaxReaderImage(it) } }
    },
    "changed" to {
        val image = neutralSamples().getValue("blocks").bytes
        fun rewrite(path: Path) = FileChannel.open(path, WRITE).use { it.write(ByteBuffer.wrap(ByteArray(1)), 0) }
        // Without a file in the image only the last check of the reader itself is left to notice it.
        lost(setOf(LargeFileReason.CHANGED), NeutralImage(listOf(directory("/"), directory("/d"), link("/l", "d"))).bytes) { rewrite(it) }
        lost(setOf(LargeFileReason.CHANGED), image) { rewrite(it) }
        lost(setOf(LargeFileReason.CHANGED), image) { Files.delete(it) }
        lost(setOf(LargeFileReason.CHANGED, LargeFileReason.TRUNCATED), image) { path ->
            FileChannel.open(path, WRITE).use { it.truncate(BLOCK.toLong()) }
        }
        onDisk(image) { check(readPaxReaderImage(it) == readPaxReaderImage(it) && it.sha256() == NeutralBytes(image.array()).sha256()) { "file not usable afterwards" } }
    },
)

/** Arguments: scratch directory, then all or case names separated by commas. */
fun main(args: Array<String>) {
    val names = if (args[1] == "all") cases.keys else args[1].split(',').toSet()
    require(names.isNotEmpty() && names.all { it in cases }) { "unknown selection" }
    val lab = FileLab(Path.of(args[0]).toRealPath())
    val passed = mutableListOf<String>()
    for (name in names) {
        println("RUN $name")
        println("  ${measureTimeMillis { cases.getValue(name)(lab) }} ms")
        passed += name
    }
    println("PAXREADER FILE ${names.size}/${cases.size}")
    GateReceipt.asked()?.write(cases.keys, passed)
}
