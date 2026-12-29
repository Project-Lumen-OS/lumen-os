// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.lumen.imageplan.paxreader.BLOCK
import org.lumen.imageplan.paxreader.PaxReaderClusters
import org.lumen.imageplan.paxreader.PaxReaderLz4
import org.lumen.imageplan.paxreader.PaxReaderSource
import org.lumen.imageplan.paxreader.SUPER

/** Single files of an image that is far away. */
internal interface FarFiles {
    fun has(path: String): Boolean
    /** The text of the file [path], null if there is none. */
    fun text(path: String): String?
}

/** Finds single files in an EROFS image and reads nothing else of it, because the image is far away. A structure that no image of ours has is refused with an [IllegalArgumentException]. */
internal class ErofsLookup(private val raw: PaxReaderSource) : FarFiles {
    private class Node(val mode: Int, val layout: Int, val size: Long, val address: Long, /** The end of its attributes. */ val end: Long)

    private fun field(at: Long, size: Int) = ByteBuffer.wrap(raw.bytes(at, size)).order(ByteOrder.LITTLE_ENDIAN)
    private fun u16(at: Long) = field(at, 2).getShort().toInt() and 0xffff
    private fun u32(at: Long) = field(at, 4).getInt().toLong() and 0xffffffffL

    init {
        require(u32(SUPER.toLong()) == 0xE0F5E1E2L && raw.bytes(SUPER + 12L, 1)[0].toInt() == 12) { "no EROFS with blocks of $BLOCK bytes" }
    }

    private val nodes = u32(SUPER + 40L) * BLOCK
    /** The most blocks of one piece of compressed data. Only an image with larger ones than one block says it. */
    private val largest = if (u32(SUPER + 80L) and 2L == 0L) 1 else u16(SUPER + 128L + 4)

    private fun node(id: Long): Node {
        val at = nodes + id * 32
        val format = u16(at)
        val long = format and 1 == 1
        val attributes = u16(at + 2).let { if (it == 0) 0 else 12 + (it - 1) * 4 }
        val mode = u16(at + 4).also { require(it and TYPE in types) { "a damaged node" } }
        return Node(mode, format shr 1 and 7, if (long) field(at + 8, 8).getLong() else u32(at + 8), u32(at + 16), at + (if (long) 64 else 32) + attributes)
    }

    private fun find(path: String): Node? = path.split('/').fold(node(u16(SUPER + 14L).toLong()) as Node?) { folder, name -> folder?.let { child(it, name) }?.let(::node) }

    /** Each block of a directory has a table of its own: where the names begin, and behind it the names. */
    private fun child(folder: Node, name: String): Long? {
        if (folder.mode and TYPE != DIRECTORY) return null
        for (from in 0 until folder.size step BLOCK.toLong()) {
            val block = piece(folder, from, minOf(BLOCK.toLong(), folder.size - from).toInt())
            val table = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN)
            val count = table.getShort(8).toInt() / ENTRY
            require(count > 0 && count * ENTRY < block.size) { "a damaged directory" }
            for (n in 0 until count) {
                val start = table.getShort(n * ENTRY + 8).toInt()
                val end = if (n + 1 < count) table.getShort((n + 1) * ENTRY + 8).toInt() else block.size
                require(start in 0..end && end <= block.size) { "a damaged directory" }
                if (block.copyOfRange(start, end).decodeToString().substringBefore('\u0000') == name) return table.getLong(n * ENTRY)
            }
        }
        return null
    }

    /** Uncompressed data lies in whole blocks, and with the layout [INLINE] what is left of it behind the attributes. */
    private fun piece(node: Node, from: Long, count: Int): ByteArray = when {
        node.layout == PLAIN || node.layout == INLINE && from / BLOCK < node.size / BLOCK -> raw.bytes(node.address * BLOCK + from, count)
        node.layout == INLINE -> raw.bytes(node.end, count)
        else -> throw IllegalArgumentException("the unknown layout ${node.layout}")
    }

    override fun has(path: String): Boolean = find(path) != null

    override fun text(path: String): String? {
        val node = find(path)?.takeIf { it.mode and TYPE == FILE } ?: return null
        require(node.size <= LIMIT) { "$path has ${node.size} bytes" }
        val out = ByteArrayOutputStream()
        if (node.layout == FULL || node.layout == COMPACT) PaxReaderClusters(raw, PaxReaderLz4(), path, node.size, node.address, node.layout == COMPACT, largest, node.end, out).also { it.open() }.sha256()
        else for (from in 0 until node.size step BLOCK.toLong()) out.write(piece(node, from, minOf(BLOCK.toLong(), node.size - from).toInt()))
        return out.toString(Charsets.UTF_8)
    }

    private companion object {
        const val PLAIN = 0
        const val FULL = 1
        const val INLINE = 2
        const val COMPACT = 3
        const val ENTRY = 12
        const val TYPE = 0xf000
        const val DIRECTORY = 0x4000
        const val FILE = 0x8000
        const val LIMIT = 1L shl 20
        /** Files, folders and links, pipes, sockets and devices. */
        val types = setOf(FILE, DIRECTORY, 0xa000, 0x1000, 0xc000, 0x2000, 0x6000)
    }
}

/** What an image says about itself, null if it cannot be read. */
internal fun factsOf(image: PaxReaderSource): ImageFacts? = try {
    val files = if (Ext4Lookup.isOne(image)) Ext4Lookup(image) else ErofsLookup(image)
    if (!files.has("system/build.prop")) null else ImageFacts(INSTALLER.all(files::has), files.has(READER), words(files))
} catch (_: IllegalArgumentException) { null }

/** The installer for good, and the line of init that starts it. */
private val INSTALLER = listOf("system/priv-app/LumenDsuInstall/LumenDsuInstall.apk", "system/etc/init/lumen_dsu_install.rc")
/** The settings of lumen_blobs.sh, which gives a trial the files of the stock. */
private const val READER = "system/etc/lumen/blobs.conf"

/** The models that the image is for. Init reads these files in this order, and the last word counts. */
private fun words(files: FarFiles): List<String> = listOf("system/build.prop", "system/system_ext/etc/build.prop", "system/product/etc/build.prop").flatMap { files.text(it).orEmpty().lines() }
    .lastOrNull { it.substringBefore('=').trim() == "ro.lumen.models" && '=' in it }?.let { org.lumen.models.words(it.substringAfter('=')) }.orEmpty()
