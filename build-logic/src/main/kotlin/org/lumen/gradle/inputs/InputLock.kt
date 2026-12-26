// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.File
import org.gradle.api.GradleException

/** The size and the SHA-256 of a file, which is all that says whether it is the right one. */
data class Fingerprint(val size: Long, val sha256: String)

/**
 * One row of `inputs.lock`: a file that the build needs and Git cannot hold.
 * [packed] is the file as it is offered under [address]. A row with [content] is packed with zstd, and only what is in it
 * is used. [name] is how tasks, tables and people call it. Without an [address] the project does not give the file out.
 */
data class InputFile(
    val name: String,
    val file: String,
    val packed: Fingerprint,
    val content: Fingerprint?,
    val licence: String,
    val address: String?,
    val purpose: String,
) {
    /** What the build reads, and with its SHA-256 the name of the file in the store. */
    val used: Fingerprint get() = content ?: packed

    /** The programs that make and read an update package. Nothing but a release starts them. */
    val forRelease: Boolean get() = name == RELEASE

    /** Sources of others that only LumenAirPlay is made of. Its own build brings them ([OthersSources]). */
    val forAirPlay: Boolean get() = name.startsWith(AIRPLAY)

    /** What helps somebody who lacks it. */
    val way: String get() = address?.let { "from $it" } ?: if (forRelease) "only a release needs it: docs/RELEASE.md" else InputStore.OWN

    companion object {
        const val RELEASE = "ota-tools"
        const val AIRPLAY = "airplay-"
    }
}

/**
 * The list `inputs.lock` in the root of the repository (docs/ENVIRONMENT.md): a table with tabs between its columns, one
 * row for each file. A line that begins with # is a remark.
 */
class InputLock(val files: List<InputFile>) {
    /** The files called [names], all of them for no name. */
    fun select(names: Collection<String>): List<InputFile> {
        val unknown = names - files.map { it.name }.toSet()
        if (unknown.isNotEmpty()) {
            throw GradleException("inputs.lock has no ${unknown.joinToString(", ")}. It has " + files.joinToString(", ") { it.name })
        }
        return if (names.isEmpty()) files else files.filter { it.name in names }
    }

    companion object {
        const val FILE = "inputs.lock"
        val COLUMNS = listOf("name", "file", "size", "sha256", "content-size", "content-sha256", "licence", "address", "purpose")
        private val SHA256 = Regex("[0-9a-f]{64}")
        private val NAME = Regex("[a-z0-9][a-z0-9-]*")
        private val FILE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
        private val ADDRESS = Regex("https?://\\S+")

        fun read(file: File): InputLock = parse(file.readText(), file.name)

        fun parse(text: String, where: String = FILE): InputLock {
            val lines = text.lines().withIndex().filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") }
            fun refuse(line: Int, what: String): Nothing = throw GradleException("$where, line ${line + 1}: $what")
            val head = lines.firstOrNull() ?: throw GradleException("$where has no table")
            if (head.value.split('\t') != COLUMNS) refuse(head.index, "the columns are ${COLUMNS.joinToString(" ")}")
            val files = lines.drop(1).map { (at, line) ->
                val cells = line.split('\t')
                if (cells.size != COLUMNS.size) refuse(at, "${cells.size} columns, ${COLUMNS.size} are wanted")
                val row = COLUMNS.zip(cells).toMap()
                fun cell(name: String, shape: Regex) =
                    row.getValue(name).also { if (!shape.matches(it)) refuse(at, "$name '$it' is not valid") }
                fun fingerprint(size: String, sha256: String) = Fingerprint(
                    row.getValue(size).toLongOrNull()?.takeIf { it > 0 } ?: refuse(at, "$size '${row[size]}' is not valid"),
                    cell(sha256, SHA256))
                val whole = row["content-size"] == "-" && row["content-sha256"] == "-"
                InputFile(cell("name", NAME), cell("file", FILE_NAME), fingerprint("size", "sha256"),
                    if (whole) null else fingerprint("content-size", "content-sha256"),
                    row.getValue("licence"), if (row["address"] == "-") null else cell("address", ADDRESS), row.getValue("purpose"))
            }
            for ((what, of) in listOf<Pair<String, (InputFile) -> String>>("name" to { it.name }, "file" to { it.file },
                "content" to { it.used.sha256 })) {
                files.groupBy(of).filter { it.value.size > 1 }.keys.firstOrNull()?.let {
                    throw GradleException("$where has the $what $it twice")
                }
            }
            return InputLock(files)
        }
    }
}
