// SPDX-License-Identifier: GPL-2.0
package org.lumen.kt.kmod

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.GZIPInputStream
import org.lumen.kt.hdr.Kabi

/**
 * The kernel of a stock boot image, as far as somebody needs it who builds a module for it: its banner, its config, every symbol that it exports with the CRC, and a module of its ramdisk, which
 * shows the size and the layout of struct module. Read only.
 */
class StockKernel private constructor(private val image: ByteArray, private val ramdisk: ByteArray) {
    class Export(val name: String, val crc: Long, val gpl: Boolean, val namespace: String)

    /** `Linux version 5.15.192-android14-... (user@host) (compiler) #1 SMP PREEMPT ...` */
    val banner: String = image.indexOf("Linux version ", 0) { it in '0'..'9' }.let { at ->
        require(at >= 0) { "no kernel that can be read. A packed one has to be unpacked first" }
        String(image, at, (at until image.size).first { image[it] == 0.toByte() || image[it] == '\n'.code.toByte() } - at, Charsets.ISO_8859_1)
    }
    val release: String = banner.split(' ')[2]
    val is64: Boolean = image.size > 0x3c && String(image, 0x38, 4, Charsets.ISO_8859_1) == "ARM\u0064"
    val sha256: String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(image))

    /** The configuration that the kernel was built with, null if it does not carry it (CONFIG_IKCONFIG). */
    val config: String? by lazy {
        image.indexOf("IKCFG_ST", 0).takeIf { it >= 0 }?.let { at -> gunzip(image.copyOfRange(at + 8, image.indexOf("IKCFG_ED", at).also { require(it > 0) { "the config of the kernel has no end" } })).decodeToString() }
    }

    /** By their names. Of two with one name the first. */
    val exports: List<Export> by lazy {
        (if (is64) Kabi.table(image).rows.map { Export(it.name, it.crc, it.gpl, it.ns) } else exports32()).distinctBy { it.name }.sortedBy { it.name }
    }

    /** What a build of a module takes as Module.symvers. */
    val symvers: String get() = exports.joinToString("") { "0x%08x\t%s\tvmlinux\t%s\t%s\n".format(it.crc, it.name, if (it.gpl) "EXPORT_SYMBOL_GPL" else "EXPORT_SYMBOL", it.namespace) }

    /** The smallest module of the ramdisk, null without one. */
    val module: ByteArray? by lazy { modules().toSortedMap().values.minByOrNull { it.size } }

    /** Writes the folder that `kt kmod accept` and the builds read, [out]/<release>_<the first digits of the SHA-256>. */
    fun write(out: File): File = File(out, "${release}_${sha256.take(8)}").also { folder ->
        folder.mkdirs()
        File(folder, "config").writeText(config.orEmpty())
        File(folder, "Module.symvers").writeText(symvers)
        module?.let(File(folder, "ref.ko")::writeBytes)
        // a banner has no character that JSON would write in another way
        File(folder, "profile.json").writeText("{\n \"arch\": \"${if (is64) "arm64" else "arm32"}\",\n \"banner\": \"$banner\",\n \"sha256\": \"$sha256\"\n}\n")
    }

    /**
     * The table of an arm32 kernel: entries with absolute addresses (value, name and, since 5.4, namespace), sorted by their names, first those for every module and then those for the GPL ones, and
     * behind them one CRC for each. Nothing says where the kernel lies in memory, so the usual places are tried until one gives a table.
     */
    private fun exports32(): List<Export> {
        val words = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        val size = if (release.startsWith("4.")) 2 else 3
        for (base in BASES) {
            fun name(address: Int): String? = Kabi.ident(image, address - base)
            fun isEntry(at: Int): Boolean = name(words[at + 1]) != null && (size == 2 || words[at + 2] == 0 || (words[at + 2] - base).let { it in image.indices && (image[it] == 0.toByte() || Kabi.ident(image, it) != null) })
            val (start, count) = (0 until size).flatMap { phase ->
                val runs = mutableListOf<Pair<Int, Int>>()
                var from = phase
                for (at in phase..words.limit() - size step size) if (!isEntry(at)) { runs += from to (at - from) / size; from = at + size }
                runs
            }.maxBy { it.second }
            if (count < ENOUGH) continue
            val names = List(count) { name(words[start + it * size + 1])!! }
            // One name can be there twice in a row, and that is no second list.
            val gplFrom = (1 until count).firstOrNull { names[it] < names[it - 1] } ?: count
            return names.mapIndexed { index, name -> Export(name, words[start + count * size + index].toLong() and 0xffffffffL, index >= gplFrom, if (size == 2) "" else words[start + index * size + 2].let { if (it == 0) "" else name(it).orEmpty() }) }
        }
        throw IllegalArgumentException("no table of exported symbols in the kernel $release")
    }

    /** The modules of the ramdisk, a cpio archive or several behind each other. */
    private fun modules(): Map<String, ByteArray> {
        val found = HashMap<String, ByteArray>()
        val archive = if (ramdisk.isEmpty()) return found else gunzip(ramdisk)
        fun field(at: Int, index: Int) = String(archive, at + 6 + 8 * index, 8, Charsets.ISO_8859_1).toInt(16)
        var at = 0
        while (at + 110 <= archive.size) {
            if (String(archive, at, 5, Charsets.ISO_8859_1) != "07070") { at += 4; continue }
            val data = (at + 110 + field(at, 11) + 3) / 4 * 4
            val name = String(archive, at + 110, field(at, 11) - 1, Charsets.ISO_8859_1)
            if (name.endsWith(".ko") && field(at, 1) and 0xf000 == 0x8000) found[name] = archive.copyOfRange(data, data + field(at, 6))
            at = (data + field(at, 6) + 3) / 4 * 4
        }
        return found
    }

    companion object {
        /** Where an arm32 kernel is usually linked to. */
        private val BASES = listOf(0xc0008000, 0xc0208000, 0xc0108000, 0x80008000, 0xc0000000).map { it.toInt() }
        /** A real kernel exports many thousands, and a run by chance is short. */
        private const val ENOUGH = 1000

        /** [file] is a boot image, or a kernel that somebody has taken out of one. */
        fun read(file: File): StockKernel {
            val bytes = file.readBytes()
            val kernel = Kabi.kernelBytes(file).let { if (isGzip(it)) gunzip(it) else it }
            return try { StockKernel(kernel, if (kernel.contentEquals(bytes)) ByteArray(0) else ramdisk(bytes)) } catch (wrong: IllegalArgumentException) { throw IllegalArgumentException("$file: ${wrong.message}") }
        }

        private fun ramdisk(boot: ByteArray): ByteArray {
            val head = ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN)
            val (page, size) = if (head.getInt(40) >= 3) 4096 to head.getInt(12) else head.getInt(36) to head.getInt(16)
            val at = page + (head.getInt(8) + page - 1) / page * page
            return boot.copyOfRange(at, at + size)
        }

        private fun isGzip(bytes: ByteArray) = bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()

        private fun gunzip(bytes: ByteArray): ByteArray {
            require(isGzip(bytes)) { "a part that is not packed with gzip" }
            return GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readAllBytes() }
        }

        private fun ByteArray.indexOf(text: String, from: Int, next: (Char) -> Boolean = { true }): Int {
            val word = text.toByteArray(Charsets.ISO_8859_1)
            return (from until size - word.size).firstOrNull { at -> this[at] == word[0] && word.indices.all { this[at + it] == word[it] } && next(Char(this[at + word.size].toInt() and 0xff)) } ?: -1
        }
    }
}
