// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package paxstream

import org.lumen.imageplan.FileCapability
import java.io.BufferedInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat

/**
 * Import side of the archive, deliberately not based on commons-compress, which wrote it.
 * Accepts only the ustar + PAX subset produced by ErofsPax and accounts for every byte of the file,
 * so a change of writer behaviour is reported here instead of reaching the native packer.
 */
internal object PaxStreamReader {
    /**
     * [path] is the inventory key: "" for the root and no trailing slash. [sha256] is set for files only, [target] for links only.
     * [capability] is the whole stored value in lowercase hex, null when the entry has no such record.
     */
    data class Entry(
        val path: String, val mode: String, val uid: Int, val gid: Int, val label: String,
        val epoch: Long, val size: Long, val sha256: String?, val target: String? = null, val capability: String? = null,
    )

    private const val BLOCK = 512
    private const val LABEL = "SCHILY.xattr.security.selinux"
    private const val CAPABILITY = "LIBARCHIVE.xattr.security.capability"
    private const val PAX_LIMIT = 65536L
    private const val TARGET_LIMIT = 4095

    fun read(archive: Path): List<Entry> {
        require(Files.isRegularFile(archive, NOFOLLOW_LINKS)) { "archive is not a file" }
        return BufferedInputStream(Files.newInputStream(archive, NOFOLLOW_LINKS), 1 shl 16).use(::read)
    }

    fun read(input: InputStream): List<Entry> {
        val entries = mutableListOf<Entry>()
        while (true) {
            val extension = block(input)
            if (extension.all { it == 0.toByte() }) break
            val pax = Header(extension, "PAX header")
            pax.demand(pax.type == 0x78 && pax.mode == "0100644" && pax.uid == 0 && pax.gid == 0 &&
                pax.link.isEmpty() && pax.size in 1..PAX_LIMIT, "fields")
            val records = records(content(input, pax.size))
            val main = Header(block(input), "entry header")
            val name = records["path"] ?: main.name
            // The writer moves names of 100 bytes and more into the record and keeps their prefix.
            main.demand(main.name == name.take(100) && ("path" in records) == (name.length >= 100), "name")
            pax.demand(pax.name == ("./PaxHeaders.X/" + name.replace('/', '_')).take(99), "name")
            pax.demand(pax.epoch == main.epoch, "time")
            main.demand(records.keys == setOf(LABEL) + listOf("path", "linkpath", CAPABILITY).filter { it in records }, "records")
            val capability = records[CAPABILITY]?.let { capability(it) { issue -> main.demand(false, "records, capability $issue") } }
            val label = records.getValue(LABEL)
            main.demand(label.length > 1 && label.indexOf(Char(0)) == label.lastIndex, "label termination")
            main.demand(main.mode.startsWith("000"), "mode")
            val directory = main.type == 0x35
            val regular = main.type == 0x30
            val link = main.type == 0x32
            main.demand(directory || regular || link, "type")
            main.demand(capability == null || regular, "records, capability of another type than a file")
            main.demand(directory == name.endsWith("/") && (regular || main.size == 0L), "directory")
            // The same rule as for names: a long target is complete only in its record.
            val target = records["linkpath"] ?: main.link
            main.demand(main.link == target.take(100) && ("linkpath" in records) == (target.length >= 100) &&
                link == target.isNotEmpty() && target.length <= TARGET_LIMIT && target.all { it in '!'..'~' }, "target")
            entries += Entry(
                if (directory) name.dropLast(1).let { if (it == ".") "" else it } else name,
                main.mode.drop(3), main.uid, main.gid, label.dropLast(1), main.epoch, main.size,
                if (regular) payload(input, main.size) else null, target.takeIf { link }, capability)
        }
        require(block(input).all { it == 0.toByte() } && input.read() < 0) { "archive end" }
        return entries
    }

    private class Header(private val raw: ByteArray, private val what: String) {
        val name = text(0, 100)
        val mode = octal(100, 7)
        val uid = octal(108, 7).toInt(8)
        val gid = octal(116, 7).toInt(8)
        val size = octal(124, 11).toLong(8)
        val epoch = octal(136, 11).toLong(8)
        val type = raw[156].toInt()
        val link = text(157, 100, empty = true)

        init {
            val sum = raw.indices.sumOf { if (it in 148..155) 0x20 else raw[it].toInt() and 0xff }
            demand(String(raw, 148, 8, Charsets.ISO_8859_1) == sum.toString(8).padStart(6, Char(0x30)) + Char(0) + " ", "checksum")
            demand(String(raw, 257, 8, Charsets.ISO_8859_1) == "ustar" + Char(0) + "00", "magic")
            demand(octal(329, 7).toInt(8) == 0 && octal(337, 7).toInt(8) == 0, "device")
            // user name, group name, prefix and padding
            demand(listOf(265..328, 345..511).all { range -> range.all { raw[it] == 0.toByte() } }, "unused field")
        }

        private fun text(offset: Int, width: Int, empty: Boolean = false): String {
            val end = (offset until offset + width).firstOrNull { raw[it] == 0.toByte() } ?: (offset + width)
            demand((offset until end).all { raw[it] in 0x21..0x7e } && (end > offset || empty) &&
                (end until offset + width).all { raw[it] == 0.toByte() }, "text")
            return String(raw, offset, end - offset, Charsets.US_ASCII)
        }

        private fun octal(offset: Int, digits: Int): String {
            demand((offset until offset + digits).all { raw[it] in 0x30..0x37 } && raw[offset + digits] == 0x20.toByte(), "number")
            return String(raw, offset, digits, Charsets.US_ASCII)
        }

        fun demand(ok: Boolean, field: String) = require(ok) { "$what: $field" }
    }

    private fun block(input: InputStream) = input.readNBytes(BLOCK).also { require(it.size == BLOCK) { "archive is truncated" } }

    private fun content(input: InputStream, size: Long): ByteArray {
        val bytes = input.readNBytes(size.toInt())
        require(bytes.size.toLong() == size) { "archive is truncated" }
        padding(input, size)
        return bytes
    }

    private fun payload(input: InputStream, size: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 16)
        var left = size
        while (left > 0) {
            val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            require(count > 0) { "archive is truncated" }
            digest.update(buffer, 0, count)
            left -= count
        }
        padding(input, size)
        return HexFormat.of().formatHex(digest.digest())
    }

    private fun padding(input: InputStream, size: Long) {
        val length = ((BLOCK - size % BLOCK) % BLOCK).toInt()
        val bytes = input.readNBytes(length)
        require(bytes.size == length && bytes.all { it == 0.toByte() }) { "archive padding" }
    }

    /** The stored bytes of the only accepted form, in the only accepted spelling. [refuse] gets the name of any other one. */
    private fun capability(text: String, refuse: (String) -> Unit): String {
        val raw = try { Base64.getDecoder().decode(text) } catch (_: IllegalArgumentException) { ByteArray(0) }
        if (Base64.getEncoder().encodeToString(raw) != text) refuse("ENCODING")
        try { FileCapability.decode(raw) } catch (error: FileCapability.Rejected) { refuse("${error.issue}") }
        return HexFormat.of().formatHex(raw)
    }

    /** "<length> <key>=<value>\n", where length covers the whole record. */
    private fun records(bytes: ByteArray): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var start = 0
        while (start < bytes.size) {
            var space = start
            while (space < bytes.size && bytes[space] in 0x30..0x39) space++
            require(space in start + 1..start + 6 && space < bytes.size && bytes[space] == 0x20.toByte() &&
                bytes[start] != 0x30.toByte()) { "PAX record length" }
            val end = start + String(bytes, start, space - start, Charsets.US_ASCII).toInt()
            require(end in space + 2..bytes.size && bytes[end - 1] == 0x0a.toByte()) { "PAX record end" }
            val record = bytes.copyOfRange(space + 1, end - 1)
            require(record.all { it in 0x20..0x7e || it == 0.toByte() }) { "PAX record encoding" }
            val text = String(record, Charsets.US_ASCII)
            require(text.indexOf(Char(0x3d)) > 0 &&
                result.put(text.substringBefore(Char(0x3d)), text.substringAfter(Char(0x3d))) == null) { "PAX record key" }
            start = end
        }
        return result
    }
}
