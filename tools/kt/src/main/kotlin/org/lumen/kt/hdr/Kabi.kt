// SPDX-License-Identifier: GPL-2.0
package org.lumen.kt.hdr

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The exported symbol table of an arm64 Android kernel Image (or of the kernel in a boot image): ksymtab + kcrctab in
 * the 5.15 PREL32 layout (12-byte entries: value, name and namespace offsets relative to the field), found by the
 * longest run of entries whose name offset points at an identifier, then the CRCs right after the entries. Read only;
 * what the stock-kernel build of the Lumen HDR module needs (Module.symvers, the load gate).
 */
object Kabi {
    /** One export: [gpl] EXPORT_SYMBOL_GPL (the entries after the one sort reset), name, namespace ("" none), CRC. */
    data class Row(val gpl: Boolean, val name: String, val ns: String, val crc: Long)

    class Table(val start: Int, val count: Int, val normal: Int, val crcAt: Int, val rows: List<Row>)

    /** The kernel of a boot image (header ANDROID!, page size 4096 from header version 3), else the file itself. */
    fun kernelBytes(f: File): ByteArray {
        val d = f.readBytes()
        if (d.size >= 44 && String(d, 0, 8, Charsets.ISO_8859_1) == "ANDROID!") {
            val b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
            val ks = b.getInt(8).toLong() and 0xffffffffL
            val ver = b.getInt(40)
            val page = if (ver >= 3) 4096 else b.getInt(36)
            return d.copyOfRange(page, (page + ks).toInt().coerceAtMost(d.size))
        }
        return d
    }

    private fun identStart(c: Byte) = c.toInt().toChar().let { it == '_' || it in 'A'..'Z' || it in 'a'..'z' }
    private val IDENT = Regex("[A-Za-z0-9_.$]+")

    /** The identifier at [at] (NUL-terminated within 200 bytes), else null. */
    fun ident(k: ByteArray, at: Int): String? {
        if (at <= 0 || at >= k.size || !identStart(k[at])) return null
        val end = (at until minOf(at + 200, k.size)).firstOrNull { k[it] == 0.toByte() } ?: return null
        return String(k, at, end - at, Charsets.ISO_8859_1).takeIf(IDENT::matches)
    }

    /** The longest run of entries of [size] words each, below the word [end]: at which word it begins, and how many there are. Its first word can be any one. */
    fun longestRun(end: Int, size: Int, isEntry: (Int) -> Boolean): Pair<Int, Int> {
        var best = 0 to 0
        for (phase in 0 until size) {
            var count = 0
            for (at in phase until end step size) {
                count = if (isEntry(at)) count + 1 else 0
                if (count > best.second) best = at - (count - 1) * size to count
            }
        }
        return best
    }

    fun table(k: ByteArray): Table {
        val b = ByteBuffer.wrap(k).order(ByteOrder.LITTLE_ENDIAN)
        /** The place that the word [word] names, which counts from itself. */
        fun target(word: Int) = 4L * word + b.getInt(4 * word)
        val (first, count) = longestRun((k.size - 9) / 4, 3) { entry -> target(entry + 1).let { it in 1 until k.size && identStart(k[it.toInt()]) } }
        val (names, spaces) = (0 until count).map { first + 3 * it }.map { entry ->
            val space = target(entry + 2).toInt()
            (ident(k, target(entry + 1).toInt()) to if (k[space] == 0.toByte()) "" else ident(k, space)).also { (name, ns) -> check(name != null && ns != null) { "bad entry at %x".format(4 * entry) } }
        }.unzip()
        val resets = (1 until count).filter { names[it]!! < names[it - 1]!! }
        check(resets.size < 2) { "more than one sort reset: ${resets.take(5)}" }
        val normal = resets.firstOrNull() ?: count
        val crcAt = 4 * (first + 3 * count)
        return Table(4 * first, count, normal, crcAt, List(count) { Row(it >= normal, names[it]!!, spaces[it]!!, b.getInt(crcAt + 4 * it).toLong() and 0xffffffffL) })
    }
}
