// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.privacy

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import org.lumen.kt.Tree
import org.lumen.privacy.LumenServers

/**
 * Domains Lumen used once and gave up (2026-12-16: the test domain of the first builds; every Lumen server is a name under lumen-os.net). Builds already shipped
 * call it, some as their only address, so the server keeps answering it. No tracked file of this tree names it, a part of `kt net-endpoints check`.
 *
 * This stops an ACCIDENTAL return: a copy-paste, an old doc or config, a generated file, an archive or an image checked in, a path named after it. It is no defence
 * against somebody with commit rights who hides it. So it reads the checkout as it is, and check.yml first makes sure that this is the commit it asks: every path, the target of a link, every file by
 * its bytes whatever its type (UTF-16 too), and what a gzip or a zip (jar, apk) holds. A packed format that it cannot open, or a broken one, is red.
 */
object RetiredNames {
    /** Each letter rotated by 13, so that not even this guard spells a name that it forbids. */
    val NAMES: List<String> = listOf("cebzcg.nm").map(::rot13)

    internal fun rot13(text: String): String = text.map { if (it in 'a'..'z') 'a' + (it - 'a' + 13) % 26 else it }.joinToString("")

    /** How a file writes the dot of a name: as it is, escaped for a regex or a string, in brackets, encoded for an address, a string or HTML, or as a word. */
    private const val DOT = """(?:\.|\\{1,4}\.|\[\.\]|\(\.\)|%2e|\\{1,2}x2e|\\{1,2}u002e|&#0{0,4}46;|&#x0{0,4}2e;|\s{0,2}[\[(]dot[\])]\s{0,2})"""
    private fun written(labels: List<String>) = labels.joinToString(DOT) { Regex.escape(it) }
    private fun forms(form: (List<String>) -> List<String>) = NAMES.flatMap { form(it.split('.')) }.joinToString("|")

    /** The whole name, also below it, or turned round as in the name of a package. It begins behind a character that no name has, or behind an escaped one (%2F, \x2f, \u002f). */
    private val textForm = Regex("""(?:(?<![A-Za-z0-9-])|(?<=%[0-9A-Fa-f]{2})|(?<=\\x[0-9A-Fa-f]{2})|(?<=\\u[0-9A-Fa-f]{4}))(?:${forms { listOf(written(it), written(it.reversed())) }})(?![A-Za-z0-9-])""", RegexOption.IGNORE_CASE)
    /** A path names it inside of a longer word too: a folder backup-<name>-copy. */
    private val pathForm = Regex(forms { listOf(written(it)) }, RegexOption.IGNORE_CASE)
    /** Without its longest word a text does not have the name, and most texts are asked no more than this. */
    private val words = NAMES.map { name -> name.split('.').maxBy { it.length } }

    /** Whether the path names it in any way, its separators read as dots too. */
    fun inPath(path: String): Boolean = path.replace('/', '.').replace('\\', '.').let { pathForm.containsMatchIn(it) || textForm.containsMatchIn(it) }

    /** What is wrong with the tracked files of [root], empty if nothing is. */
    fun inTree(root: File): List<String> = Tree.git(root, "ls-files", "-z").split('\u0000').filter { it.isNotEmpty() }.distinct().sorted().flatMap { path ->
        if ('\uFFFD' in path) return@flatMap listOf("$path: a tracked file whose name is no valid UTF-8, so it cannot be opened: rename it")
        (if (inPath(path)) listOf(" (path)") else emptyList()).plus(try { inFile(File(root, path)) } catch (_: NoSuchFileException) { emptyList() /* deleted here, and no commit has it then */ } catch (e: IOException) {
            return@flatMap listOf("$path: its content cannot be searched, so it is not proven clean: ${e.message ?: e}")
        }).map { "$path$it: names a retired domain: every Lumen server is a name under ${LumenServers.DOMAINS.joinToString()} (LumenServers); only the server keeps the old name for builds already shipped" }
    }

    private fun inFile(file: File): List<String> {
        val kind = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        return when {
            kind.isSymbolicLink -> if (inPath("${Files.readSymbolicLink(file.toPath())}")) listOf(" (link target)") else emptyList()
            kind.isRegularFile -> inBytes(file.readBytes(), 0)
            kind.isDirectory -> emptyList()   // a repository of its own
            else -> throw IOException("neither a file nor a symbolic link")
        }
    }

    /** Where the name stands: `:LINE`, and `!MEMBER:LINE` in what is packed. */
    private fun inBytes(bytes: ByteArray, depth: Int): List<String> {
        // one character for each byte, so a word is found wherever its bytes are
        val text = String(bytes, Charsets.ISO_8859_1)
        val plain = lines(text).map { ":$it" }
        val wide = if ('\u0000' in text) lines(text.replace("\u0000", "")).map { ":$it (NUL bytes dropped)" }.filter { it.substringBefore(' ') !in plain } else emptyList()
        return plain + wide + packed(bytes, text, depth)
    }

    private fun packed(bytes: ByteArray, text: String, depth: Int): List<String> {
        val zip = text.startsWith("PK\u0003\u0004")
        if (!zip && !text.startsWith("\u001f\u008b")) {
            CLOSED.entries.firstOrNull { text.startsWith(it.value) }?.let { throw IOException("${it.key} data, which this guard cannot open: keep it unpacked") }
            return emptyList()
        }
        if (depth == DEPTH) throw IOException("packed more than $DEPTH times")
        if (!zip) return GZIPInputStream(bytes.inputStream()).use { inBytes(it.readBytes(), depth + 1) }.map { "!gunzip$it" }
        return ZipInputStream(bytes.inputStream(), Charsets.ISO_8859_1).use { all ->
            generateSequence { all.nextEntry }.map { member -> (if (inPath(member.name)) listOf(" (member name)") else emptyList()).plus(inBytes(all.readBytes(), depth + 1)).map { "!${member.name}$it" } }.toList()
        }.ifEmpty { throw IOException("a zip without a member") }.flatten()
    }

    private fun lines(text: String): List<Int> = if (words.none { text.contains(it, ignoreCase = true) }) emptyList() else
        textForm.findAll(text).map { found -> (0 until found.range.first).count { text[it] == '\n' } + 1 }.distinct().toList()

    private const val DEPTH = 4
    private val CLOSED = mapOf("xz" to "\u00fd7zXZ\u0000", "bzip2" to "BZh", "zstd" to "(\u00b5/\u00fd", "7z" to "7z\u00bc\u00af'\u001c", "lz4" to "\u0004\"M\u0018", "rar" to "Rar!\u001a\u0007", "lzip" to "LZIP\u0001", "woff2" to "wOF2", "woff" to "wOFF")
}
