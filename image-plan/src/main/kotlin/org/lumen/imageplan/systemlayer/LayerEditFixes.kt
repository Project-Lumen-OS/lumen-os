// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.ZipFile
import org.lumen.imageplan.Json
import org.lumen.imageplan.digest

/**
 * The fixes of tools/base_patch in a package of the base: other classes, and for some of them another manifest. A task has made both, and here they are held to the recorded digests once more.
 * Every other entry keeps its bytes, its order and its place in a word. Both signatures go, because they are about the old classes, so the package is as unsigned as our own ones.
 */
internal object LayerEditFixes {
    const val CLASSES = "classes.dex"
    const val MANIFEST = "AndroidManifest.xml"
    private const val TABLE = "patches.tsv"
    private val sha = Regex("[0-9a-f]{64}")

    /** What a row brings: the [table] of the fixes, the made [classes] and [manifest], and the digests of that one, [pins], if a fix changes it. */
    class Made(val table: ByteArray, val classes: ByteArray, val manifest: ByteArray, val pins: ByteArray?)

    /**
     * The fixes for the classes with the digest [base] in the package at [path], in the order of the table, and the digest of what they make of them. Each fix is written for the classes
     * that the one before it leaves, and one package can have several such chains, one for each build of it.
     */
    fun chain(table: ByteArray, path: String, base: String): Pair<List<String>, String> {
        var now = base
        val fixes = mutableListOf<String>()
        for ((line, text) in layerRows(TABLE, table)) text.split('\t').let { cells ->
            layerDemand(cells.size == 5 && sha.matches(cells[3]) && sha.matches(cells[4])) { "$TABLE line $line: no row of a fix" }
            if (cells[0] == "system/$path" && cells[3] == now) { fixes += cells[1]; now = cells[4] }
        }
        layerDemand(fixes.isNotEmpty()) { "$TABLE has no fix for the classes that ${path.substringAfterLast('/')} has in this base" }
        return fixes to now
    }

    /** The content of the package [file] at [path] with its fixes. Nothing of it but the two entries is held in memory. */
    fun apply(path: String, file: Path, made: Made): (OutputStream) -> Unit {
        val name = "${file.fileName}"
        val (classes, manifest) = listOf(CLASSES, MANIFEST).map { entry(file, it) }
        val (fixes, wanted) = chain(made.table, path, digest(classes))
        layerDemand(digest(made.classes) == wanted) { "$name: the classes are not those that ${fixes.last()} leaves" }
        val changed = mutableMapOf(CLASSES to made.classes)
        if (made.pins == null) layerDemand(made.manifest.contentEquals(manifest)) { "$name: a fix changes the manifest, and the row does not name its digests" }
        else {
            val pins = (try { Json.parse(made.pins) } catch (_: IllegalArgumentException) { null } as? Json.Table)?.of.orEmpty()
            for ((what, bytes) in listOf("base" to manifest, "out" to made.manifest)) layerDemand((pins[what] as? Json.Text)?.of == digest(bytes)) { "$name: the manifest is not the one of $what" }
            changed[MANIFEST] = made.manifest
        }
        return LayerArchive(file).with(changed)
    }

    private fun entry(file: Path, name: String): ByteArray = try {
        ZipFile(file.toFile()).use { zip -> zip.getInputStream(zip.entries().asSequence().filter { it.name == name }.toList().singleOrNull() ?: layerRefuse("${file.fileName}: not one $name")).use { it.readAllBytes() } }
    } catch (_: IOException) {
        layerRefuse("${file.fileName}: not a readable package")
    }
}

/**
 * A package as the Android build writes it: one entry behind the other, then its signing block, the directory and the end. Anything else in it is refused, because nobody could say
 * what becomes of it when an entry gets another length.
 */
internal class LayerArchive(private val file: Path) {
    /** From [start] its head, from [data] its bytes, up to [end] what follows them. [row] is what the directory says about it. */
    private class Entry(val name: String, val row: ByteArray, val start: Long, val data: Long, val packed: Long, val flags: Int, val stored: Boolean) { var end = 0L }

    private val name = file.fileName
    private val entries = mutableListOf<Entry>()
    private val end: ByteArray

    init {
        fun sound(ok: Boolean, what: String) = layerDemand(ok) { "$name: $what" }
        FileChannel.open(file).use { channel ->
            fun read(from: Long, count: Int) = channel.part(from, count)
            val last = channel.size() - END
            val tail = read(last, END)
            val start = tail.word(16)
            sound(tail.getInt(0) == TAIL && tail.getInt(4) == 0 && tail.getShort(20).toInt() == 0 && start + tail.word(12) == last, "no plain end")
            end = tail.array()
            val rows = read(start, (last - start).toInt())
            val directory = rows.array()
            var row = 0
            while (row < directory.size) {
                sound(row + ROW <= directory.size && rows.getInt(row) == LISTED, "a damaged directory")
                val length = rows.short(row + 28)
                val next = row + ROW + length + rows.short(row + 30) + rows.short(row + 32)
                sound(next <= directory.size, "a damaged directory")
                val at = rows.word(row + 42)
                val head = read(at, HEAD)
                val title = String(directory, row + ROW, length, Charsets.UTF_8)
                sound(head.getInt(0) == HEADED && head.short(26) == length && read(at + HEAD, length).array().contentEquals(directory.copyOfRange(row + ROW, row + ROW + length)), "$title has another head")
                val (method, flags) = rows.short(row + 10) to rows.short(row + 8)
                sound((method == 0 || method == 8) && flags and 1 == 0 && head.short(6) == flags && head.short(8) == method, "$title is packed in another way")
                entries += Entry(title, directory.copyOfRange(row, next), at, at + HEAD + length + head.short(28), rows.word(row + 20), flags, method == 0)
                row = next
            }
            sound(entries.size == tail.short(10) && entries.map { it.name }.distinct().size == entries.size && entries.firstOrNull()?.start == 0L, "a damaged directory")
            for ((entry, next) in entries.zip(entries.drop(1).map { it.start } + 0L)) {
                // Behind the bytes of an entry its sum and its lengths can stand once more.
                val behind = if (entry.flags and SUMMED == 0) 0 else if (read(entry.data + entry.packed, 4).getInt(0) == SUM) 16 else 12
                entry.end = entry.data + entry.packed + behind
                sound(next == 0L || entry.end == next, "something lies behind ${entry.name}")
            }
            // Between the last entry and the directory lie zeros and the signing block, which begins and ends with its length.
            val gap = start - entries.last().end
            if (gap != 0L) {
                sound(gap in 32..BLOCK, "something lies before the directory")
                val rest = read(start - gap, gap.toInt())
                val length = rest.getLong(rest.limit() - 24)
                val from = rest.limit() - 8 - length
                sound(String(rest.array(), rest.limit() - 16, 16, Charsets.US_ASCII) == MAGIC && from in 0..rest.limit() - 32 && rest.getLong(from.toInt()) == length && (0 until from.toInt()).all { rest.get(it).toInt() == 0 },
                    "something lies before the directory")
            }
        }
    }

    /**
     * The same package with other contents of the entries [changed], and without its signing block and the three files of a signature of the first kind. A content that is packed in the base stands there in plain blocks of the same packing:
     * they are the same bytes on every computer, and a packer has as many answers as versions.
     */
    fun with(changed: Map<String, ByteArray>): (OutputStream) -> Unit {
        layerDemand(changed.keys.all { wanted -> entries.any { it.name == wanted } }) { "$name: one of ${changed.keys} is not in it" }
        val rows = mutableListOf<ByteArray>()
        // Each piece is new, or a part of the file.
        val pieces = mutableListOf<Pair<ByteArray?, LongRange>>()
        var at = 0L
        for (entry in entries.filterNot { signature.matches(it.name) }) {
            val moved = at - entry.start
            // Android maps these out of the package, and only from the right places.
            if (entry.stored) layerDemand(moved % (if (entry.name.endsWith(".so")) PAGE else WORD) == 0L) { "$name: ${entry.name} would lie at another place of a ${if (entry.name.endsWith(".so")) "page" else "word"}" }
            val row = ByteBuffer.wrap(entry.row.clone()).order(LITTLE_ENDIAN).putInt(42, at.toInt())
            rows += row.array()
            val content = changed[entry.name]
            if (content == null) {
                val before = pieces.lastOrNull()?.takeIf { it.first == null && it.second.last + 1 == entry.start }?.also { pieces.removeLast() }
                pieces += null to ((before?.second?.first ?: entry.start) until entry.end)
                at += entry.end - entry.start
            } else {
                val packed = if (entry.stored) content else plain(content)
                val numbers = listOf(CRC32().apply { update(content) }.value.toInt(), packed.size, content.size)
                val head = FileChannel.open(file).use { it.part(entry.start, (entry.data - entry.start).toInt()) }
                // With the sum behind the bytes the head has zeros in its place.
                if (entry.flags and SUMMED == 0) numbers.forEachIndexed { index, number -> head.putInt(14 + 4 * index, number) } else layerDemand((14..22 step 4).all { head.getInt(it) == 0 }) { "$name: ${entry.name} has its lengths twice" }
                val behind = ByteBuffer.allocate((entry.end - entry.data - entry.packed).toInt()).order(LITTLE_ENDIAN).apply { if (capacity() == 16) putInt(SUM); if (hasRemaining()) numbers.forEach(::putInt) }.array()
                numbers.forEachIndexed { index, number -> row.putInt(16 + 4 * index, number) }
                pieces += (head.array() + packed + behind) to LongRange.EMPTY
                at += head.capacity() + packed.size + behind.size
            }
        }
        val tail = ByteBuffer.wrap(end.clone()).order(LITTLE_ENDIAN).putShort(8, rows.size.toShort()).putShort(10, rows.size.toShort()).putInt(12, rows.sumOf { it.size }).putInt(16, at.toInt()).array()
        return { out ->
            FileChannel.open(file).use { channel ->
                val sink = Channels.newChannel(out)
                for ((bytes, part) in pieces) if (bytes != null) out.write(bytes) else {
                    var from = part.first
                    while (from <= part.last) channel.transferTo(from, part.last + 1 - from, sink).let { count -> layerDemand(count > 0) { "$name: it is cut off" }; from += count }
                }
            }
            rows.forEach(out::write)
            out.write(tail)
        }
    }

    private fun FileChannel.part(from: Long, count: Int): ByteBuffer {
        layerDemand(from >= 0 && count >= 0 && from + count <= size()) { "$name: it is cut off" }
        val buffer = ByteBuffer.allocate(count).order(LITTLE_ENDIAN)
        while (buffer.hasRemaining()) layerDemand(read(buffer, from + buffer.position()) > 0) { "$name: it is cut off" }
        return buffer.flip()
    }

    /** Deflate without a packer: each block has its length, the same once more with every bit turned, and the bytes as they are. */
    private fun plain(content: ByteArray): ByteArray {
        val blocks = maxOf(1, (content.size + PLAIN - 1) / PLAIN)
        return ByteBuffer.allocate(content.size + 5 * blocks).order(LITTLE_ENDIAN).apply {
            for (block in 0 until blocks) {
                val from = block * PLAIN
                val count = minOf(PLAIN, content.size - from)
                put(if (block == blocks - 1) 1 else 0).putShort(count.toShort()).putShort(count.inv().toShort()).put(content, from, count)
            }
        }.array()
    }

    private companion object {
        const val END = 22
        const val ROW = 46
        const val HEAD = 30
        const val TAIL = 0x06054b50
        const val LISTED = 0x02014b50
        const val HEADED = 0x04034b50
        const val SUM = 0x08074b50
        /** The flag of an entry whose sum and lengths stand behind it. */ const val SUMMED = 8
        const val WORD = 4L
        const val PAGE = 16384L
        const val PLAIN = 65535
        const val BLOCK = 1L shl 20
        const val MAGIC = "APK Sig Block 42"
        val signature = Regex("META-INF/(MANIFEST\\.MF|[^/]+\\.(SF|RSA|DSA|EC))")
        fun ByteBuffer.word(at: Int) = getInt(at).toLong() and 0xffffffffL
        fun ByteBuffer.short(at: Int) = getShort(at).toInt() and 0xffff
    }
}
