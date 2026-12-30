// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.HexFormat

/** Why a question, an order, a key or a file is not taken. */
open class Refused(message: String) : IllegalArgumentException(message)

/** The other computer does not answer. That says nothing about what it asks. */
internal class LineBroken(message: String) : Refused(message)

internal inline fun need(good: Boolean, why: () -> String) { if (!good) throw Refused(why()) }

/** What is refused about [what] says its name. */
internal inline fun <T> naming(what: String, block: () -> T): T = try { block() } catch (refused: IllegalArgumentException) { throw Refused("$what: ${refused.message}") }

/** What a table says about a file. */
data class FileFact(val sha256: String, val size: Long) {
    companion object {
        fun of(file: Path): FileFact {
            need(Files.isRegularFile(file, NOFOLLOW_LINKS)) { "$file is missing or no plain file" }
            val sha = MessageDigest.getInstance("SHA-256")
            val size = Files.newInputStream(file).use { it.transferTo(DigestOutputStream(OutputStream.nullOutputStream(), sha)) }
            return FileFact(HexFormat.of().formatHex(sha.digest()), size)
        }
    }
}

/** Every file below a folder by its relative name. A link is one too, wherever it leads. */
internal fun Path.names(): List<String> = Files.walk(this).use { all -> all.filter { !Files.isDirectory(it, NOFOLLOW_LINKS) }.map { "${relativize(it)}" }.toList() }.sorted()

/** The entries of a folder by their names, without those that begin with a dot: somebody is still at work on them. */
internal fun Path.entries(): List<String> = Files.list(this).use { all -> all.map { "${it.fileName}" }.filter { !it.startsWith(".") }.toList() }.sorted()

/** Takes a file or a whole folder away, if it is there. Links in it are not followed. */
internal fun Path.wipe() { if (Files.exists(this, NOFOLLOW_LINKS)) Files.walk(this).use { it.toList() }.asReversed().forEach(Files::delete) }

/** A new folder below this one that is gone afterwards. */
internal inline fun <T> Path.scratch(use: (Path) -> T): T = Files.createTempDirectory(this, ".work-").let { folder -> try { use(folder) } finally { folder.wipe() } }

/** In one move, so nobody reads a half of it. */
internal fun Path.writeWhole(text: String) { Files.move(Files.writeString(resolveSibling("$fileName.part"), text), this, ATOMIC_MOVE) }

internal fun table(rows: List<List<String>>): String = rows.joinToString("") { it.joinToString("\t", postfix = "\n") }
