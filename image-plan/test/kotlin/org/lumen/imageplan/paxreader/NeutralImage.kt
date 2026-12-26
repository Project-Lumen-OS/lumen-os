// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.SPARSE
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import org.lumen.imageplan.linkread.LinkTarget

/** [parts] by offset and zeros between them: neutral bytes of any length that take no memory and stay sparse on disk. */
internal class NeutralBytes(val size: Long, val parts: List<Pair<Long, ByteArray>>) {
    constructor(bytes: ByteArray) : this(bytes.size.toLong(), listOf(0L to bytes))

    /** The parts inside `[from, to)`, with offsets relative to [from]. */
    fun slice(from: Long, to: Long): List<Pair<Long, ByteArray>> = parts.mapNotNull { (at, bytes) ->
        val start = maxOf(from, at)
        val end = minOf(to, at + bytes.size)
        if (start >= end) null else start - from to bytes.copyOfRange((start - at).toInt(), (end - at).toInt())
    }

    fun array(): ByteArray = ByteArray(Math.toIntExact(size)).also { all ->
        for ((at, bytes) in parts) bytes.copyInto(all, at.toInt())
    }

    fun write(path: Path): Path = path.also {
        FileChannel.open(path, CREATE_NEW, WRITE, SPARSE).use { channel ->
            // The first one only sets the length.
            for ((at, bytes) in listOf(size - 1 to ByteArray(1)) + parts) {
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer, at + buffer.position())
            }
        }
    }

    /** Computed here from the parts, which must not overlap, and not with the reader under test. */
    fun sha256(): String {
        val sha = MessageDigest.getInstance("SHA-256")
        val zeros = ByteArray(1 shl 20)
        var next = 0L
        for ((at, bytes) in parts.sortedBy { it.first } + (size to ByteArray(0))) {
            check(next <= at) { "parts overlap" }
            while (next < at) minOf(at - next, zeros.size.toLong()).toInt().let { sha.update(zeros, 0, it); next += it }
            sha.update(bytes)
            next += bytes.size
        }
        return HexFormat.of().formatHex(sha.digest())
    }
}

/**
 * A directory if [data] is null, with [link] the target of a symbolic link. [inline] keeps the tail of the data behind
 * the inode, [shared] the label and the [capability] in the shared area. Nodes with another [copy] share a second one of them.
 */
internal class NeutralNode(
    val path: String, val data: NeutralBytes?, val inline: Boolean = data == null, val shared: Boolean = false,
    val label: String = "u:object_r:neutral_file:s0", val mode: Int = 0x1a4, val uid: Int = 0, val gid: Int = 0, val link: Boolean = false,
    val capability: ByteArray? = null, val copy: Int = 0,
) {
    /** The type as a directory entry spells it, and as the mode of the inode does. */
    val code = if (data == null) 2 else if (link) 7 else 1
    val bits = if (data == null) 0x4000 else if (link) 0xa000 else 0x8000
    val parent get() = path.substringBeforeLast('/').ifEmpty { "/" }
    val name get() = path.substringAfterLast('/')
}

/**
 * Lays out a neutral tree the way the reader expects it: superblock, inodes and labels, whole blocks. With [far] only
 * the root inode stays in front, and everything else lies behind the data. No packer is involved.
 * [ino] numbers the nodes in path order from 0. [packed] declares LZ4 without a single compressed file. [fits] decides where the
 * inline tail of a node may lie, from its position and length. No packer puts one across the end of a block.
 */
internal class NeutralImage(
    nodes: List<NeutralNode>, far: Boolean = false, private val uuid: UUID = UUID(0x0102030405060708, 0x090a0b0c0d0e0f10),
    private val packed: Boolean = false, private val fits: (String, Long, Long) -> Boolean = { _, tail, size -> tail % BLOCK + size <= BLOCK }, ino: (Int) -> Long = { it + 1L },
) {
    private class Attribute(val name: String, val bytes: ByteArray, val copy: Int) {
        val key get() = "$name $copy " + String(bytes, Charsets.ISO_8859_1)
    }
    private class Placed(val node: NeutralNode, val ino: Long, val names: List<List<String>>, val size: Long) {
        val whole = if (node.inline && size > 0) (size - 1) / BLOCK else (size + BLOCK - 1) / BLOCK
        val rest = if (node.inline) size - whole * BLOCK else 0L
        var inode = 0L
        var data = 0L
    }

    private val order = nodes.sortedBy { it.path }
    private val children = order.drop(1).groupBy { it.parent }
    private val placed = order.mapIndexed { i, node ->
        val names = if (node.data == null) pack((listOf(".", "..") + children[node.path].orEmpty().map { it.name }).sorted()) else emptyList()
        val size = node.data?.size ?: ((names.size - 1L) * BLOCK + names.last().sumOf { 12 + it.length })
        node.path to Placed(node, ino(i), names, size)
    }.toMap()
    private val shared = linkedMapOf<String, Pair<Long, ByteArray>>()
    private val parts = mutableListOf<Pair<Long, ByteArray>>()
    val bytes: NeutralBytes
    val expected: List<PaxReaderEntry> by lazy {
        placed.values.map {
            val target = if (it.node.link) checkNotNull(it.node.data).array() else null
            PaxReaderEntry(it.node.path, when (it.node.code) {
                2 -> PaxReaderType.DIRECTORY
                7 -> PaxReaderType.SYMLINK
                else -> PaxReaderType.FILE
            }, it.inode / 32, it.ino, links(it), if (it.node.inline) 2 else 0, it.node.uid, it.node.gid, it.node.mode, it.size,
                if (target == null) it.node.data?.sha256() else null, it.node.label, xattrSize(it.node),
                // The decoder has checks of its own with digests from sha256sum. Here only the position is in question.
                target?.let { text -> LinkTarget.read(it.node.bits, it.size, listOf(ByteBuffer.wrap(text))) },
                it.node.capability?.let { value -> PaxReaderCapability.read(it.node.path, value) })
        }
    }

    init {
        require(order.first().path == "/" && order.first().data == null)
        val near = if (far) order.take(1) else order
        var at = 1152L
        fun meta(group: List<NeutralNode>) {
            for (attribute in group.asSequence().filter { it.shared }.flatMap(::attributes).distinctBy { it.key }) {
                shared[attribute.key] = at to attribute.bytes
                at += attribute.bytes.size
            }
            for (item in group.map { placed.getValue(it.path) }) {
                val head = 32 + xattrSize(item.node)
                at = align(at, 32)
                while (item.rest > 0 && !fits(item.node.path, at + head, item.rest)) at += 32
                item.inode = at
                at += head + item.rest
            }
            at = align(at, BLOCK)
        }
        meta(near)
        for (item in placed.values.filter { it.whole > 0 }) {
            item.data = at
            at += item.whole * BLOCK
        }
        if (far) meta(order.drop(1))
        val size = at

        parts += shared.values
        placed.values.forEach(::write)
        // One part with its checksum, so that parts do not overlap and [NeutralBytes.sha256] covers a whole image.
        val head = SUPER.toLong() to superblock(size / BLOCK)
        val first = NeutralBytes(BLOCK.toLong(), NeutralBytes(size, parts + head).slice(0, BLOCK.toLong())).array()
        parts += head.also { little(4).putInt(paxReaderChecksum(first).toInt()).array().copyInto(it.second, 4) }
        bytes = NeutralBytes(size, parts)
    }

    fun inodeAt(path: String): Long = placed.getValue(path).inode

    private fun links(item: Placed) = if (item.node.data != null) 1 else 2 + children[item.node.path].orEmpty().count { it.data == null }

    private fun xattrSize(node: NeutralNode) = 12 + attributes(node).sumOf { if (node.shared) 4 else it.bytes.size }

    private fun attributes(node: NeutralNode) = listOfNotNull(attribute("selinux", node.label.toByteArray() + 0, node.copy), node.capability?.let { attribute("capability", it, node.copy) })

    private fun attribute(name: String, value: ByteArray, copy: Int): Attribute {
        val size = 4 + name.length + value.size
        return Attribute(name, little(align(size.toLong(), 4).toInt()).put(name.length.toByte()).put(6).putShort(value.size.toShort())
            .put(name.toByteArray()).put(value).array(), copy)
    }

    private fun write(item: Placed) {
        val node = item.node
        val size = xattrSize(node)
        val address = if (item.whole > 0) item.data / BLOCK else if (node.inline) 0xffffffffL else 0L
        val head = little(32 + size).putShort(if (node.inline) 4 else 0).putShort((1 + (size - 12) / 4).toShort())
            .putShort((node.mode or node.bits).toShort()).putShort(links(item).toShort())
            .putInt(item.size.toInt()).putInt(0).putInt(address.toInt()).putInt(item.ino.toInt())
            .putShort(node.uid.toShort()).putShort(node.gid.toShort()).putInt(0)
            .putInt(attributes(node).fold(-1) { all, it -> all and (1 shl (xxh32Short(it.name.toByteArray(), 0x25BBE08F + 6) and 31)).inv() })
        if (node.shared) {
            head.put(attributes(node).size.toByte()).position(32 + 12)
            for (it in attributes(node)) head.putInt(((shared.getValue(it.key).first - shared.values.first().first / BLOCK * BLOCK) / 4).toInt())
        } else for (it in attributes(node).also { head.position(32 + 12) }) head.put(it.bytes)
        parts += item.inode to head.array()
        val data = node.data ?: NeutralBytes(table(item))
        for ((at, bytes) in data.slice(0, item.whole * BLOCK)) parts += item.data + at to bytes
        if (node.inline) for ((at, bytes) in data.slice(item.whole * BLOCK, item.size)) parts += item.inode + 32 + size + at to bytes
    }

    private fun table(dir: Placed): ByteArray {
        val all = little(dir.size.toInt())
        val parent = placed.getValue(dir.node.parent)
        for ((i, names) in dir.names.withIndex()) {
            var name = names.size * 12
            for ((j, text) in names.withIndex()) {
                val child = when (text) {
                    "." -> dir
                    ".." -> parent
                    else -> placed.getValue(if (dir.node.path == "/") "/$text" else "${dir.node.path}/$text")
                }
                all.position(i * BLOCK + j * 12).putLong(child.inode / 32).putShort(name.toShort()).put(child.node.code.toByte())
                all.position(i * BLOCK + name).put(text.toByteArray())
                name += text.length
            }
        }
        return all.array()
    }

    private fun superblock(blocks: Long): ByteArray = little(128).putInt(0xE0F5E1E2L.toInt()).putInt(0).putInt(7).put(12).put(0)
        .putShort((placed.getValue("/").inode / 32).toShort()).putLong(placed.size.toLong()).putLong(946684800L).putInt(0)
        .putInt(blocks.toInt()).putInt(0).putInt(((shared.values.firstOrNull()?.first ?: 0L) / BLOCK).toInt())
        .put(ByteBuffer.allocate(16).putLong(uuid.mostSignificantBits).putLong(uuid.leastSignificantBits).flip())
        .apply { if (packed) putInt(0x50, 1).putShort(0x54, -1) }.array()

    private fun pack(names: List<String>): List<List<String>> {
        val blocks = mutableListOf(mutableListOf<String>())
        for (name in names) {
            if (blocks.last().sumOf { 12 + it.length } + 12 + name.length > BLOCK) blocks += mutableListOf<String>()
            blocks.last() += name
        }
        return blocks
    }

    companion object {
        fun little(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        private fun align(at: Long, unit: Int) = (at + unit - 1) / unit * unit
    }
}
