// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.File
import org.gradle.api.GradleException
import org.lumen.models.Table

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

    /** What only LumenSpeech is made of. Its own build brings it in the same way. */
    val forSpeech: Boolean get() = name.startsWith(SPEECH)

    /** A kernel module of the add-on Lumen HDR. The build of lumen-modules brings it by its row here, and nothing else needs it. */
    val forAddOn: Boolean get() = name.startsWith(ADD_ON)

    /** Only an app or an add-on of the Store needs it, so nobody gets it who does not build that one. */
    val forStore: Boolean get() = forAirPlay || forSpeech || forAddOn

    /** What helps somebody who lacks it. */
    val way: String get() = address?.let { "from $it" } ?: if (forRelease) "only a release needs it: docs/RELEASE.md" else InputStore.OWN

    companion object {
        const val RELEASE = "ota-tools"
        const val AIRPLAY = "airplay-"
        const val SPEECH = "speech-"
        const val ADD_ON = "lumen-hdr-"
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
        val COLUMNS = arrayOf("name", "file", "size", "sha256", "content-size", "content-sha256", "licence", "address", "purpose")
        private val SHA256 = Regex("[0-9a-f]{64}")
        private val NAME = Regex("[a-z0-9][a-z0-9-]*")
        private val FILE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
        private val ADDRESS = Regex("https?://\\S+")

        fun read(file: File): InputLock = parse(file.readText(), file.name)

        fun parse(text: String, where: String = FILE): InputLock {
            val table = Table.read(where, text, *COLUMNS)
            for (once in listOf("name", "file")) table.by(once)
            val files = table.rows.map { row ->
                fun cell(name: String, shape: Regex) = row[name].also { if (!shape.matches(it)) row.refuse("$name '$it' is not valid") }
                fun fingerprint(size: String, sha256: String) = Fingerprint(row[size].toLongOrNull()?.takeIf { it > 0 } ?: row.refuse("$size '${row[size]}' is not valid"), cell(sha256, SHA256))
                val whole = row.said("content-size") == null && row.said("content-sha256") == null
                InputFile(cell("name", NAME), cell("file", FILE_NAME), fingerprint("size", "sha256"), if (whole) null else fingerprint("content-size", "content-sha256"),
                    row["licence"], row.said("address")?.let { cell("address", ADDRESS) }, row["purpose"])
            }
            files.groupBy { it.used.sha256 }.entries.firstOrNull { it.value.size > 1 }?.let { (sha256, all) -> throw GradleException("$where: ${all.joinToString(" and ") { it.name }} have the same content $sha256") }
            return InputLock(files)
        }
    }
}
