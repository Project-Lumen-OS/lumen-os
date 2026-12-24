// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.ModelId
import org.lumen.imageplan.Stock

/** Fixed reasons and words of the registry only. A value of the form is never echoed into a log. */
class ImageRefused(reason: String) : IllegalArgumentException("BLOCKED: $reason")

internal fun refuse(reason: String): Nothing = throw ImageRefused(reason)
internal fun need(ok: Boolean, reason: String) { if (!ok) refuse(reason) }

internal val SHA = Regex("[0-9a-f]{64}")
internal val PAIR = Regex("${ModelId.FORM}-${Stock.FORM}")

/** SHA-256 and size of a plain file. A link is refused and not followed. */
internal data class Seen(val sha256: String, val size: Long)
internal fun look(file: Path): Seen {
    need(Files.isRegularFile(file, NOFOLLOW_LINKS), "missing or linked file ${file.fileName}")
    val digest = MessageDigest.getInstance("SHA-256")
    var size = 0L
    DigestInputStream(Files.newInputStream(file, NOFOLLOW_LINKS), digest).use { stream ->
        val buffer = ByteArray(1 shl 20)
        while (true) { val n = stream.read(buffer); if (n < 0) break; size += n }
    }
    return Seen(HexFormat.of().formatHex(digest.digest()), size)
}

/** Every file below [root] by its relative name, in order. Links and other special files are refused, also a second name of one file: the stage takes none. */
internal fun filesOf(root: Path): Map<String, Path> {
    need(Files.isDirectory(root, NOFOLLOW_LINKS), "missing or linked directory ${root.fileName}")
    return Files.walk(root).use { it.toList() }.filter { !Files.isDirectory(it, NOFOLLOW_LINKS) }.associateBy { file ->
        need(Files.isRegularFile(file, NOFOLLOW_LINKS), "not a plain file ${file.fileName}")
        need(Files.getAttribute(file, "unix:nlink", NOFOLLOW_LINKS) == 1, "${root.relativize(file)} is a hard link, the stage takes only a file of its own")
        root.relativize(file).joinToString("/")
    }.toSortedMap()
}

/** One SHA-256 over all files below [root], their names and their content. */
internal fun digestOf(root: Path): String {
    val text = filesOf(root).entries.joinToString("") { (name, file) -> "$name\t${look(file).sha256}\n" }
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()))
}

/**
 * What one job writes for the next one: the kind first, the number of rows last, so that a file that was cut is not read.
 * It is written in one move. Who wrote it is not established by this, only that it is whole and of the expected kind.
 */
internal class Table(val kind: String, val rows: List<List<String>>) {
    init { need(rows.flatten().none { cell -> cell.isEmpty() || cell.any(Char::isISOControl) }, "a cell of $kind is empty or has a control character") }

    val text: String get() = (listOf(listOf(kind)) + rows + listOf(listOf("END", "${rows.size}"))).joinToString("") { it.joinToString("\t", postfix = "\n") }
    fun all(name: String, size: Int): List<List<String>> = rows.filter { it[0] == name }.map { it.drop(1) }
        .onEach { need(it.size == size, "$kind has a damaged row $name") }
    fun one(name: String): String = all(name, 1).singleOrNull()?.single() ?: refuse("$kind has no single row $name")

    fun write(file: Path): Path {
        Files.createDirectories(file.parent)
        val draft = Files.writeString(file.resolveSibling(".${file.fileName}.draft"), text)
        return Files.move(draft, file, ATOMIC_MOVE, REPLACE_EXISTING)
    }

    companion object {
        fun parse(kind: String, text: String): Table {
            val lines = text.split('\n')
            val rows = lines.drop(1).dropLast(2).map { it.split('\t') }
            need(lines.size >= 3 && lines.first() == kind && lines.takeLast(2) == listOf("END\t${rows.size}", ""), "not a whole $kind")
            return Table(kind, rows)
        }
        fun read(kind: String, file: Path): Table {
            need(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) < 8_000_000, "no $kind from the job before")
            return parse(kind, Files.readString(file))
        }
    }
}

/** A table with a head that a person keeps, such as the lists on a runner. A repeated key is refused. */
internal fun listed(file: Path, vararg columns: String): List<Map<String, String>> {
    need(Files.isRegularFile(file, NOFOLLOW_LINKS), "missing or linked list ${file.fileName}")
    val lines = Files.readString(file).removeSuffix("\n").split('\n').map { it.split('\t') }
    need(lines.first() == columns.toList(), "${file.fileName} has another head than ${columns.joinToString(" ")}")
    return lines.drop(1).map { row ->
        need(row.size == columns.size && row.none(String::isBlank), "${file.fileName} has a damaged row")
        columns.zip(row).toMap()
    }.also { rows -> need(rows.distinct().size == rows.size, "${file.fileName} has a row twice") }
}

/** One start of the workflow. [number] grows with every start, so it says which form came first. [revision] is the one of these sources, not of the form. */
internal data class Run(val id: String, val number: Long, val attempt: Int, val revision: String) {
    val rows get() = listOf(listOf("run", id), listOf("number", "$number"), listOf("revision", revision))

    companion object {
        fun of(env: Map<String, String>): Run {
            fun value(name: String, form: String) = env[name]?.takeIf { it.matches(Regex(form)) } ?: refuse("$name of this run is missing")
            // A release is a run of its own about the images of an earlier one, which it names as ID.NUMBER. The queue counts those.
            val of = env["LUMEN_IMAGE_RUN"]?.takeIf { it.isNotBlank() }?.let { Regex("([0-9]{1,19})\\.([1-9][0-9]{0,9})").matchEntire(it)?.destructured ?: refuse("LUMEN_IMAGE_RUN is not the run of the images") }
            return Run(of?.component1() ?: value("GITHUB_RUN_ID", "[0-9]{1,19}"), (of?.component2() ?: value("GITHUB_RUN_NUMBER", "[1-9][0-9]{0,9}")).toLong(),
                value("GITHUB_RUN_ATTEMPT", "[1-9][0-9]{0,3}").toInt(), value("LUMEN_REVISION", "[0-9a-f]{40}"))
        }
    }
}
