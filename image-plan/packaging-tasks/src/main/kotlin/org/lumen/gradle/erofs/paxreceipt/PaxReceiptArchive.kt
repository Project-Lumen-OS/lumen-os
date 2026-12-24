// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxreceipt

import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Base64

/**
 * Compares an archive with the bytes that ErofsPax has to write for the expected entries. Only the length of a
 * regular file is taken from the archive; the digest from the inventory covers exactly that many bytes.
 */
internal object PaxReceiptArchive {
    class Summary(val size: Long, val sha256: String)

    private const val BLOCK = 512
    private const val NAME = 100
    private const val LABEL = "SCHILY.xattr.security.selinux"
    private const val CAPABILITY = "LIBARCHIVE.xattr.security.capability"
    private const val SIZE_OFFSET = 124
    private const val SIZE_DIGITS = 11
    private val PAX_MODE = "100644".toInt(8)
    private val NUL = Char(0)

    fun compare(source: InputStream, entries: List<PaxReceiptEntry>, epoch: Long): Summary {
        val whole = MessageDigest.getInstance("SHA-256")
        val input = DigestInputStream(source.buffered(1 shl 16), whole)
        var total = 0L

        fun next(length: Int) = input.readNBytes(length).also { total += it.size }
        entries.forEachIndexed { index, entry ->
            fun demand(ok: Boolean, what: String) = require(ok) { "Archive entry $index: $what differs from the current inventory" }
            val directory = entry.sha256 == null && entry.target == null
            val target = entry.target.orEmpty()
            val name = if (directory) entry.path.ifEmpty { "." } + "/" else entry.path
            // commons-compress moves names and targets of 100 bytes and more into records and writes them in HashMap order.
            val fields = HashMap<String, String>()
            if (name.length >= NAME) fields["path"] = name
            if (target.length >= NAME) fields["linkpath"] = target
            fields[LABEL] = entry.label + NUL
            if (entry.capability != 0uL) fields[CAPABILITY] = Base64.getEncoder().encodeToString(storedCapability(entry.capability))
            val records = fields.entries.joinToString("") { (key, value) -> record(key, value) }
            val extension = "./PaxHeaders.X/" + name.replace('/', '_')
            val pax = header(extension.take(NAME - 1), PAX_MODE, 0, 0, records.length.toLong(), epoch, 'x', "") + padded(records)
            demand(next(pax.size).contentEquals(pax), if (entry.capability == 0uL) "path or label" else "path, label or capability")

            val main = next(BLOCK)
            val size = if (entry.sha256 == null) 0L else size(main)
            demand(size >= 0 && main.contentEquals(header(name.take(NAME), entry.mode.toInt(8), entry.uid, entry.gid, size, epoch,
                if (directory) '5' else if (entry.target != null) '2' else '0', target)), "mode, owner, time, kind or target")
            if (entry.sha256 == null) return@forEachIndexed

            val content = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1 shl 16)
            var left = size
            while (left > 0) {
                val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                demand(count > 0, "length")
                content.update(buffer, 0, count)
                left -= count
            }
            total += size
            demand(hex(content.digest()) == entry.sha256, "content")
            val padding = ((BLOCK - size % BLOCK) % BLOCK).toInt()
            demand(next(padding).contentEquals(ByteArray(padding)), "padding")
        }
        require(next(2 * BLOCK).contentEquals(ByteArray(2 * BLOCK)) && input.read() < 0) { "Archive does not end after the current inventory" }
        return Summary(total, hex(whole.digest()))
    }

    /** -1 for anything that is not a number; another spelling of a number fails in the header comparison. */
    private fun size(header: ByteArray): Long =
        if (header.size < BLOCK) -1 else String(header, SIZE_OFFSET, SIZE_DIGITS, Charsets.ISO_8859_1).toLongOrNull(8) ?: -1

    private fun header(name: String, mode: Int, uid: Int, gid: Int, size: Long, epoch: Long, type: Char, target: String): ByteArray {
        val zeros = { count: Int -> NUL.toString().repeat(count) }
        val bytes = (name.padEnd(NAME, NUL) + octal(mode.toLong(), 7) + octal(uid.toLong(), 7) + octal(gid.toLong(), 7) +
            octal(size, SIZE_DIGITS) + octal(epoch, 11) + " ".repeat(8) + type + target.take(NAME).padEnd(NAME, NUL) + "ustar" + NUL + "00" +
            zeros(64) + octal(0, 7) + octal(0, 7) + zeros(167)).toByteArray(Charsets.US_ASCII)
        val sum = bytes.sumOf { it.toInt() }
        (sum.toString(8).padStart(6, '0') + NUL).toByteArray(Charsets.US_ASCII).copyInto(bytes, 148)
        return bytes
    }

    private fun octal(value: Long, digits: Int) = value.toString(8).padStart(digits, '0') + " "

    private fun padded(text: String) = text.toByteArray(Charsets.US_ASCII).let { it.copyOf((it.size + BLOCK - 1) / BLOCK * BLOCK) }

    /** "<length> <key>=<value>\n", where the length counts its own digits. */
    private fun record(key: String, value: String): String {
        val rest = " $key=$value\n"
        var length = rest.length
        while (length != rest.length + length.toString().length) length = rest.length + length.toString().length
        return "$length$rest"
    }
}
