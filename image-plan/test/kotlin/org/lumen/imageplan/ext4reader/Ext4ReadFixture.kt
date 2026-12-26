// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.ext4reader

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.GZIPInputStream
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.paxreader.PaxReaderArray
import org.lumen.imageplan.paxreader.PaxReaderSource

// Neutral images only. How they were made and what they have to be read as is in src/packagingTest/ext4/MANIFEST.txt.
internal const val PAGE = 4096
private const val HEAD = 1024

internal fun sum(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

/** Changes at places that follow from the format and from the inode numbers of debugfs. */
internal class Ext4Edit(val raw: ByteArray, private val numbers: Map<String, Int>) {
    private val view = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

    fun u8(at: Int) = raw[at].toInt() and 0xff
    fun u16(at: Int) = view.getShort(at).toInt() and 0xffff
    fun u32(at: Int) = view.getInt(at)
    fun byte(at: Int, value: Int) { raw[at] = value.toByte() }
    fun short(at: Int, value: Int) { view.putShort(at, value.toShort()) }
    fun int(at: Int, value: Int) { view.putInt(at, value) }
    fun text(at: Int, value: String) = value.toByteArray().copyInto(raw, at)
    fun flip(at: Int) = byte(at, u8(at) xor 1)

    /** A field of the superblock and of the descriptor of one group. */
    fun head(at: Int) = HEAD + at
    fun group(at: Int, group: Int = 0) = PAGE + group * (if (u32(head(0x60)) and 0x80 != 0) 64 else 32) + at
    /** The checksum of a descriptor of 32 bytes once more, for images that have no other checksums. */
    fun seal(group: Int = 0) = short(group(0x1e, group), Ext4Crc.C16.run { of(of(of(0xffff, raw, head(0x68), head(0x78)), group), raw, group(0, group), group(0x1e, group)) })

    fun number(path: String) = numbers.getValue(path)
    fun inode(path: String) = inode(number(path))
    fun inode(number: Int) = u32(head(0x28)).let { u32(group(8, (number - 1) / it)) * PAGE + (number - 1) % it * u16(head(0x58)) }
    /** The first entry of the extent root, and where the block [logical] is if the root has no index. */
    fun extent(path: String) = extent(number(path))
    fun extent(number: Int) = inode(number) + 0x28 + 12
    fun block(path: String, logical: Int = 0) = block(number(path), logical)
    fun block(number: Int, logical: Int) = (0 until u16(extent(number) - 10)).map { extent(number) + 12 * it }
        .first { logical in u32(it) until u32(it) + u16(it + 4) }.let { u32(it + 8) + logical - u32(it) }
    /** The same for an extent root that is an index. */
    fun node(path: String) = u32(extent(path) + 4)

    /** The record of [name] in the first block of [directory]. */
    fun record(directory: String, name: String): Int {
        var at = block(directory) * PAGE
        val end = at + PAGE
        while (at < end) {
            if (u8(at + 6) == name.length && String(raw, at + 8, name.length) == name) return at
            at += u16(at + 4)
        }
        error("no record of $name")
    }

    /** Without the feature that covers the group descriptors with a checksum. */
    fun bare() = int(head(0x64), u32(head(0x64)) and 0x10.inv())
}

internal class Ext4Image(val name: String, val raw: ByteArray, val census: ByteArray) {
    val rows = String(census).lines().map { it.split('\t') }
    private val numbers = rows.filter { it[0] == "node" }.associate { it[1] to it[8].toInt() }

    fun edited(change: Ext4Edit.() -> Unit): ByteArray = raw.clone().also { Ext4Edit(it, numbers).change() }
}

internal class Ext4Lab(private val fixtures: Path, private val scratch: Path, val registry: Path) {
    private var serial = 0
    private val manifest = Files.readAllLines(fixtures.resolve("MANIFEST.txt")).mapNotNull {
        Regex("([0-9a-f]{64}) {2}(\\w+[.](?:img|tsv))").matchEntire(it)?.destructured?.let { (sum, name) -> name to sum }
    }.toMap()
    private val images = mutableMapOf<String, Ext4Image>()
    val names = manifest.keys.map { it.substringBefore('.') }.distinct()

    fun image(name: String): Ext4Image = images.getOrPut(name) {
        val raw = GZIPInputStream(Files.newInputStream(fixtures.resolve("$name.img.gz"))).use { it.readAllBytes() }
        val census = Files.readAllBytes(fixtures.resolve("$name.tsv"))
        check(sum(raw) == manifest["$name.img"] && sum(census) == manifest["$name.tsv"]) { "$name differs from the manifest" }
        Ext4Image(name, raw, census)
    }

    /** A new empty directory. */
    fun fresh(): Path = Files.createDirectory(scratch.resolve("case${serial++}"))
    fun file(raw: ByteArray): Path = Files.write(fresh().resolve("neutral.img"), raw)

    fun refused(expected: String, block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull() ?: error("accepted, expected $expected")
        check(error !is AssertionError && error.message == expected) { "expected $expected\n     got $error" }
    }

    fun refused(expected: String, raw: ByteArray, limits: Ext4Limits = Ext4Limits()) = refused(expected) { Ext4Reader(PaxReaderArray(raw), limits).read() }
}

/** All that the reader says about an image before it looks at file data. */
internal fun structure(raw: ByteArray): String = Ext4Reader(PaxReaderArray(raw)).read().run {
    names.joinToString("\n", "$uuid $bytes\n") { (path, i) ->
        listOf(path, i.number, i.type, i.mode, i.uid, i.gid, i.links, i.size, i.label, i.capability, i.runs, i.target).joinToString("|")
    }
}

/** Reads from [file] and calls [change] once, before the request with that number. */
internal class Ext4Meanwhile(private val file: LargeFile, private val request: Int, private val change: () -> Unit) : PaxReaderSource {
    private var count = 0
    override val size get() = file.size
    override fun bytes(start: Long, count: Int): ByteArray {
        if (this.count++ == request) change()
        return file.bytes(start, count)
    }
    override fun cluster(start: Long, count: Int): ByteArray = error("not used")
    override fun isZero(start: Long, end: Long): Boolean = error("not used")
    override fun sha256(ranges: List<org.lumen.imageplan.largeio.LargeFileRange>): String = error("not used")
}
