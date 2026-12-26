// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.ext4seen

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID
import kotlin.system.exitProcess
import org.lumen.imageplan.ext4reader.BaseTree
import org.lumen.imageplan.ext4reader.Ext4Census
import org.lumen.imageplan.ext4reader.Ext4Fields
import org.lumen.imageplan.ext4reader.Ext4Limits
import org.lumen.imageplan.ext4reader.Ext4Reader
import org.lumen.imageplan.ext4reader.Ext4Refusal
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.largeio.LargeFileRange
import org.lumen.imageplan.largeio.LargeFileRefusal
import org.lumen.imageplan.paxreader.PaxReaderFile
import org.lumen.imageplan.paxreader.PaxReaderSource

/**
 * What a written ext4 image says about itself, for a caller in another process: the census of BaseTree without its tree, and before
 * it the things that the census leaves out. Nothing expected comes in, so nothing here can agree with it by mistake.
 */
internal object Ext4Seen {
    private const val BLOCK = 4096
    /** Every time of an inode and its extra part: change, access, modification, creation. */
    private val TIMES = listOf(0x8 to 0x8c, 0xc to 0x84, 0x10 to 0x88, 0x90 to 0x94)

    fun table(image: LargeFile, limits: Ext4Limits = Ext4Limits()): String {
        val (head, census) = read(image, limits)
        return head.entries.joinToString("", "ext4-seen\t1\n") { (name, values) -> (listOf(name) + values).joinToString("\t", postfix = "\n") } + census.encode().decodeToString()
    }

    /** The values of the header by their name, and every node. */
    fun read(image: LargeFile, limits: Ext4Limits = Ext4Limits()): Pair<Map<String, List<String>>, Ext4Census> {
        val digest = image.sha256(listOf(LargeFileRange(0, image.size)))
        val source = PaxReaderFile(image)
        val reader = Ext4Reader(source, limits)
        val census = BaseTree.census(reader, reader.read(), digest, image.size)
        val head = header(source)
        // The reader looks at the file more than once. All of it has to be the one that was measured first.
        image.verify(listOf(LargeFileRange(0, image.size)), digest)
        return head.associate { row -> row.first().toString() to row.drop(1).map { "$it" } } to census
    }

    /** The superblock was accepted by [Ext4Reader] before, so its places are the known ones. */
    private fun header(source: PaxReaderSource): List<List<Any>> {
        val sb = Ext4Fields(source.bytes(1024, 1024))
        fun text(at: Int, room: Int) = String(sb.raw, at, room, Charsets.ISO_8859_1).substringBefore('\u0000').ifEmpty { "-" }
        val seed = java.nio.ByteBuffer.wrap(sb.raw).let { UUID(it.getLong(0xec), it.getLong(0xf4)) }
        val made = sb.u32(0x108)
        val (inodes, perGroup) = sb.u32(0) to sb.u32(0x28)
        val (size, wide) = sb.u16(0x58) to (sb.word(0x60) and 0x80 != 0)
        var foreign = if (sb.u32(0x30) == made && sb.u32(0x40) == made && sb.u32(0x2c) == 0L) 0 else 1
        for (number in 0 until inodes) {
            val group = Ext4Fields(source.bytes(BLOCK + number / perGroup * (if (wide) 64 else 32), 32))
            val inode = Ext4Fields(source.bytes(group.u32(8) * BLOCK + number % perGroup * size, size))
            // Without a name there is no node: the first ones are reserved, and later ones are free.
            if (inode.u16(0x1a) == 0) continue
            if (size < 256 || inode.u16(0x80) < 0x18 || TIMES.any { (whole, extra) -> inode.u32(whole) != made || inode.u32(extra) != 0L }) foreign++
        }
        return listOf(listOf("hash-seed", seed), listOf("volume", text(0x78, 16)), listOf("mounted", text(0x88, 64)), listOf("epoch", made), listOf("foreign-times", foreign),
            listOf("features", *listOf(0x5c, 0x60, 0x64).map { "0x" + sb.word(it).toUInt().toString(16) }.toTypedArray()),
            listOf("inodes", inodes, sb.u32(0x10), size), listOf("blocks", sb.u32(4), sb.u32(0xc), sb.u32(8)))
    }
}

/** Arguments: an image and the table, a new file. Exit 1 with one line about it when the image is refused. */
fun main(args: Array<String>) {
    require(args.size == 2) { "image and table required" }
    val table = try {
        LargeFile.open(Path.of(args[0])).use { Ext4Seen.table(it) }
    } catch (refusal: IllegalArgumentException) {
        if (refusal !is Ext4Refusal && refusal !is LargeFileRefusal) throw refusal
        println("REFUSED ${refusal.message}")
        exitProcess(1)
    }
    Files.writeString(Path.of(args[1]), table, CREATE_NEW, WRITE)
}
