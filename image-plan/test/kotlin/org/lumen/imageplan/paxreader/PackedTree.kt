// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat
import java.util.Random

// Synthetic trees for the real mkfs.erofs: contents from fixed seeds, neutral names, labels and owners. The reader under
// test takes no part in what is expected of it.

internal const val PACKED_EPOCH = 946684800L

/** [data] is made anew on every call, so a tree of any length takes no memory. Null for a directory, the target for a link. */
internal class PackedNode(
    val path: String, val type: PaxReaderType, val data: (() -> ByteArray)? = null, val mode: Int = if (data == null) 0x1ed else 0x1a4,
    val uid: Int = 0, val gid: Int = 0, val label: String = "u:object_r:neutral_file:s0", val capability: ByteArray? = null, val time: Long = PACKED_EPOCH,
)

/** What a node has to look like when it is read. The capability is spelled as `version:permitted:bytes`. */
internal data class PackedFact(
    val path: String, val type: PaxReaderType, val uid: Int, val gid: Int, val mode: Int, val size: Long?, val sha256: String?,
    val label: String, val link: String?, val capability: String?, val modified: Instant?,
)

/** The size of a directory is up to the packer, and that it has one at all is checked with its entries. */
internal fun PaxReaderEntry.fact() = PackedFact(path, type, uid, gid, mode, size.takeIf { type != PaxReaderType.DIRECTORY }, sha256, label, link?.text,
    capability?.let { "${it.version}:${it.permitted.toString(16)}:${it.hex}" }, modified)

internal fun digestOf(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

internal object PackedContent {
    private const val LETTERS = "abcdefghijklmnopqrstuvwxyz"

    /** java.util.Random is specified bit by bit, unlike the generator of Kotlin. */
    fun noise(size: Int, seed: Long): ByteArray = ByteArray(size).also { Random(seed).nextBytes(it) }

    fun text(size: Int, seed: Long, words: Int = 300): ByteArray {
        val random = Random(seed)
        val list = List(words) { ByteArray(2 + random.nextInt(8)) { LETTERS[random.nextInt(26)].code.toByte() } + ' '.code.toByte() }
        val all = ByteArray(size)
        var at = 0
        while (at < size) {
            val word = list[random.nextInt(words)]
            val part = minOf(word.size, size - at)
            word.copyInto(all, at, 0, part)
            at += part
        }
        return all
    }

    /** A long match of every offset up to [step] and of itself. */
    fun lines(size: Int, step: Int): ByteArray = ByteArray(size) { i -> if (i % step == step - 1) 10 else LETTERS[(i / step + i % step) % 26].code.toByte() }
}

/** `vfs_cap_data` written out word by word. */
internal fun capability(vararg words: Int): ByteArray =
    ByteBuffer.allocate(words.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { all -> words.forEach { all.putInt(it) } }.array()

internal class PackedTree(nodes: List<PackedNode>) {
    val nodes = nodes.sortedBy { it.path }

    init {
        val directories = nodes.filter { it.type == PaxReaderType.DIRECTORY }.map { it.path }.toSet()
        require("/" in directories && nodes.map { it.path }.toSet().size == nodes.size)
        require(nodes.all { it.path == "/" || it.path.substringBeforeLast('/').ifEmpty { "/" } in directories })
        require(nodes.all { (it.data == null) == (it.type == PaxReaderType.DIRECTORY) })
    }

    /** [ownTimes] if the packer kept the time of each file and not only the one of the image. */
    fun facts(ownTimes: Boolean = false): List<PackedFact> = nodes.map { fact(it, it.data?.invoke(), ownTimes) }

    private fun fact(node: PackedNode, data: ByteArray?, ownTimes: Boolean): PackedFact {
        val time = if (ownTimes) node.time else PACKED_EPOCH
        // The short inode has neither a time nor room for a large owner.
        val long = time != PACKED_EPOCH || node.uid > 0xffff || node.gid > 0xffff
        val file = node.type == PaxReaderType.FILE
        return PackedFact(node.path, node.type, node.uid, node.gid, node.mode, data?.size?.toLong(), if (file) digestOf(checkNotNull(data)) else null, node.label,
            if (node.type == PaxReaderType.SYMLINK) String(checkNotNull(data)) else null, node.capability?.let(::spelled), if (long) Instant.ofEpochSecond(time) else null)
    }

    /** Only for the values used here: revision 2 or 3. */
    private fun spelled(value: ByteArray): String {
        val words = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        return "${value[3]}:${(words[1].toUInt().toULong() + words[3].toUInt().toULong() * 0x100000000uL).toString(16)}:${HexFormat.of().formatHex(value)}"
    }

    /** A POSIX archive with every name, label and capability in an extended header, as mkfs.erofs --tar=f reads it. Returns its SHA-256 and the facts of [facts]. */
    fun tar(out: OutputStream, ownTimes: Boolean = false): Pair<String, List<PackedFact>> {
        val sum = DigestOutputStream(out, MessageDigest.getInstance("SHA-256"))
        val facts = nodes.map { node ->
            val data = node.data?.invoke()
            val link = data.takeIf { node.type == PaxReaderType.SYMLINK }
            val name = if (node.path == "/") "./" else node.path.drop(1) + if (data == null) "/" else ""
            val extra = ByteArrayOutputStream()
            extra.write(record("path", name.toByteArray()))
            link?.let { extra.write(record("linkpath", it)) }
            extra.write(record("SCHILY.xattr.security.selinux", node.label.toByteArray() + 0))
            node.capability?.let { extra.write(record("SCHILY.xattr.security.capability", it)) }
            sum.entry("pax", 0x1a4, 0, 0, extra.toByteArray(), PACKED_EPOCH, 'x', null)
            sum.entry(name, node.mode, node.uid, node.gid, if (node.type == PaxReaderType.FILE) checkNotNull(data) else ByteArray(0), node.time,
                when (node.type) { PaxReaderType.FILE -> '0'; PaxReaderType.SYMLINK -> '2'; PaxReaderType.DIRECTORY -> '5' }, link)
            fact(node, data, ownTimes)
        }
        sum.write(ByteArray(1024))
        sum.flush()
        return HexFormat.of().formatHex(sum.messageDigest.digest()) to facts
    }

    private fun record(key: String, value: ByteArray): ByteArray {
        val rest = " $key=".toByteArray() + value + '\n'.code.toByte()
        val length = generateSequence(rest.size) { rest.size + "$it".length }.zipWithNext().first { (a, b) -> a == b }.first
        return "$length".toByteArray() + rest
    }

    private fun OutputStream.entry(name: String, mode: Int, uid: Int, gid: Int, data: ByteArray, time: Long, type: Char, link: ByteArray?) {
        val head = ByteArray(512)
        fun put(at: Int, bytes: ByteArray, most: Int) = bytes.copyInto(head, at, 0, minOf(bytes.size, most))
        fun octal(at: Int, width: Int, value: Long) = put(at, value.toString(8).padStart(width - 1, '0').toByteArray(), width - 1)
        put(0, name.toByteArray(), 100)
        octal(100, 8, mode.toLong())
        octal(108, 8, uid.toLong())
        octal(116, 8, gid.toLong())
        octal(124, 12, data.size.toLong())
        octal(136, 12, time)
        head[156] = type.code.toByte()
        link?.let { put(157, it, 100) }
        put(257, "ustar".toByteArray(), 5)
        put(263, "00".toByteArray(), 2)
        head.fill(' '.code.toByte(), 148, 156)
        val sum = head.sumOf { it.toInt() and 0xff }
        put(148, (sum.toString(8).padStart(6, '0') + '\u0000').toByteArray(), 7)
        write(head)
        write(data)
        write(ByteArray((512 - data.size % 512) % 512))
    }
}

private fun dir(path: String, time: Long = PACKED_EPOCH) = PackedNode(path, PaxReaderType.DIRECTORY, label = "u:object_r:neutral_dir:s0", time = time)
private fun file(path: String, time: Long = PACKED_EPOCH, data: () -> ByteArray) = PackedNode(path, PaxReaderType.FILE, data, time = time)
private fun link(path: String, target: String) = PackedNode(path, PaxReaderType.SYMLINK, { target.toByteArray() }, 0x1ff, label = "u:object_r:neutral_link:s0")

/** Every shape of a file that the packer treats in its own way. */
private fun shapes(): List<PackedNode> = listOf(
    dir("/"),
    file("/aligned") { PackedContent.lines(5 * BLOCK, 90) },
    file("/block") { PackedContent.lines(BLOCK, 50) },
    file("/block-and-one") { PackedContent.lines(BLOCK + 1, 60) },
    file("/empty") { ByteArray(0) },
    file("/lines") { PackedContent.lines(60_001, 77) },
    link("/link", "aligned"),
    link("/link-astray", "/no/such/target"),
    // The noise is long enough for a plain extent of 4 KiB in the middle, which lies in two records.
    file("/mixed") { PackedContent.text(1_500, 4) + PackedContent.noise(8_200, 5) + ByteArray(30_000) + PackedContent.text(1_001, 6) },
    file("/noise") { PackedContent.noise(BLOCK + 1, 7) },
    // Three times the reach of an offset, and one extent over many records.
    file("/runs") { ByteArray(300_000) { 'x'.code.toByte() } },
    file("/runs-aligned") { ByteArray(64 * BLOCK) },
    file("/small") { PackedContent.text(700, 8) },
)

/** The tree of the golden images. */
internal fun goldenTree() = PackedTree(shapes() + listOf(
    PackedNode("/capability", PaxReaderType.FILE, { PackedContent.lines(5_000, 31) }, 0x1ed, 0, 2000, "u:object_r:neutral_exec:s0", capability(0x02000001, 0x3000, 0, 0x20, 0)),
    PackedNode("/capability-root", PaxReaderType.FILE, { PackedContent.text(300, 10) }, 0x1ed, 1000, 1000, "u:object_r:neutral_exec:s0", capability(0x03000000, 0x400, 0x400, 0, 0, 1000)),
    // Revision 2 with no bit at all: it grants nothing, but it is there.
    PackedNode("/capability-zero", PaxReaderType.FILE, { ByteArray(0) }, capability = capability(0x02000000, 0, 0, 0, 0)),
    PackedNode("/owner", PaxReaderType.FILE, { PackedContent.text(100, 11) }, uid = 100_000, gid = 70_000),
    dir("/table"), dir("/table/deep"), dir("/table/deep/deeper"), file("/table/deep/deeper/last") { PackedContent.lines(12_345, 30) },
) + (0 until 300).map { i -> file("/table/name-of-a-neutral-file-%03d".format(i)) { ByteArray(0) } })

/** Small enough to damage every byte of its image. */
internal fun tinyTree() = PackedTree(listOf(
    // Two times of their own and an owner too large for the short inode.
    dir("/"), dir("/d", PACKED_EPOCH + 86_400), link("/d/link", "plain"),
    PackedNode("/d/plain", PaxReaderType.FILE, { PackedContent.text(60, 1) }, uid = 100_000),
    // Records of all kinds: a head, some that refer back, a short plain extent, and the empty one at the end.
    file("/packed", PACKED_EPOCH - 1) { PackedContent.text(900, 2) + ByteArray(20_000) + PackedContent.noise(4_200, 3) },
    PackedNode("/tool", PaxReaderType.FILE, { PackedContent.lines(8_192, 9) }, 0x1ed, capability = capability(0x02000001, 0x3000, 0, 0, 0)),
))

/** Nothing that a user without rights cannot create: no capability and no owner. The packer reads it as a directory. */
internal fun plainTree() = PackedTree(shapes().map { PackedNode(it.path, it.type, it.data, it.mode, label = if (it.type == PaxReaderType.DIRECTORY) "u:object_r:neutral_dir:s0" else "u:object_r:neutral_file:s0") })
