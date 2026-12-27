// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Neutral archives in the place of the packages of [table], as `apps` would leave them. This proves nothing about a real package. */
internal class Bench(private val source: Path, private val scratch: Path, private val table: Path = source.resolve(PACKAGES)) {
    /** What `apps` leaves: a neutral archive for every package, and apps.tsv with its size and its SHA-256. */
    fun bundle(): Path {
        val bundle = Files.createTempDirectory(scratch, "packages-").toRealPath()
        val rows = Files.readAllLines(table).drop(1).map { line ->
            val key = line.substringBefore('\t')
            val file = bundle.resolve("$key.apk")
            // Two packages can have the same bytes. Then only the key tells them apart.
            archive(file, if (key in twins) twins.first() else key)
            "$line\t${Files.size(file)}\t${digest(Files.readAllBytes(file))}\t-"
        }
        Files.write(bundle.resolve(AppBundle.INDEX), listOf((AppRows.head + AppRows.finished).joinToString("\t")) + rows)
        return bundle
    }

    private fun archive(file: Path, name: String) = ZipOutputStream(Files.newOutputStream(file)).use { zip ->
        // Without compression the size follows from the length of the name alone.
        zip.setLevel(java.util.zip.Deflater.NO_COMPRESSION)
        zip.putNextEntry(ZipEntry("neutral.txt").also { it.time = 946684800000 })
        zip.write(name.padEnd(40).encodeToByteArray())
    }

    private companion object { val twins = listOf("UpdaterB", "UpdaterC", "UpdaterD") }
}
