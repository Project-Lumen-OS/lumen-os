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

    private fun identStart(c: Int) = c == 95 || c in 65..90 || c in 97..122

    /** The identifier at [at] (NUL-terminated within 200 bytes), else null. */
    fun ident(k: ByteArray, at: Int): String? {
        if (at <= 0 || at >= k.size) return null
        if (!identStart(k[at].toInt() and 0xff)) return null
        var e = -1
        val lim = minOf(at + 200, k.size)
        for (i in at until lim) if (k[i] == 0.toByte()) { e = i; break }
        if (e < 0) return null
        for (i in at until e) {
            val c = k[i].toInt() and 0xff
            val ok = identStart(c) || c in 48..57 || c == '.'.code || c == '$'.code
            if (!ok) return null
        }
        return String(k, at, e - at, Charsets.ISO_8859_1)
    }

    fun table(k: ByteArray): Table {
        val n = k.size
        val b = ByteBuffer.wrap(k).order(ByteOrder.LITTLE_ENDIAN)
        val good = BooleanArray(n / 4 + 1)
        var p = 0
        while (p < n - 12) {
            val q = p.toLong() + 4 + b.getInt(p + 4)
            if (q in 1 until n && identStart(k[q.toInt()].toInt() and 0xff)) good[p / 4] = true
            p += 4
        }
        var bestStart = 0
        var bestRun = 0
        for (r in 0 until 3) {
            var run = 0
            var start = 0
            var i = r
            while (i < good.size) {
                if (good[i]) {
                    if (run == 0) start = i
                    run++
                } else {
                    if (run > bestRun) { bestStart = start; bestRun = run }
                    run = 0
                }
                i += 3
            }
            if (run > bestRun) { bestStart = start; bestRun = run }
        }
        val start = bestStart * 4
        val cnt = bestRun
        val names = ArrayList<String>(cnt)
        val nss = ArrayList<String>(cnt)
        for (j in 0 until cnt) {
            val e = start + 12 * j
            val no = b.getInt(e + 4)
            val so = b.getInt(e + 8)
            val name = ident(k, e + 4 + no)
            val nsAt = e + 8 + so
            val ns = if (k[nsAt] == 0.toByte()) "" else ident(k, nsAt)
            if (name == null || ns == null) throw IllegalStateException("bad entry at %x".format(e))
            names += name
            nss += ns
        }
        val resets = (1 until cnt).filter { compareBytes(names[it], names[it - 1]) < 0 }
        if (resets.size > 1) throw IllegalStateException("more than one sort reset: ${resets.take(5)}")
        val normal = resets.firstOrNull() ?: cnt
        val crcAt = start + 12 * cnt
        val rows = (0 until cnt).map { j -> Row(j >= normal, names[j], nss[j], b.getInt(crcAt + 4 * j).toLong() and 0xffffffffL) }
        return Table(start, cnt, normal, crcAt, rows)
    }

    /** Python's bytes order of two identifiers (ASCII). */
    private fun compareBytes(a: String, b: String): Int = a.compareTo(b)
}
