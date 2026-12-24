// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.AppAssignment
import org.lumen.imageplan.AppBundle
import org.lumen.imageplan.PairPackages
import org.lumen.imageplan.Planner
import org.lumen.imageplan.ReviewApk
import org.lumen.imageplan.digest
import org.lumen.imageplan.packinputs.PackInputsIssue.*

/**
 * The finished unsigned packages in one directory, with the table apps.tsv that the build of the packages has left beside them. No package is pinned: they come from the
 * sources of the same checkout, each of them has to be the one of its line in that table, and the image says which ones went in. A package that a pair does not have is not looked at.
 */
internal class PackPackages(private val directory: Path) {
    init { demand(directory.isAbsolute && Files.isDirectory(directory, NOFOLLOW_LINKS) && directory.toRealPath() == directory, DIRECTORY, "the packages, $directory") }

    private val rows = AppBundle.index(directory)
    private val lacks = mutableMapOf<String, String>()
    /** The packages that were read and are the ones of their line. Every pair takes the bytes of one reading. */
    private val read = mutableMapOf<String, ReviewApk>()

    /** Which package every app of every pair gets. A pair whose packages are not all in the table is refused when somebody asks for it. */
    fun assigned(planner: Planner): AppAssignment = AppAssignment(planner, rows) { row, failure -> lacks["${row.profile.id}-${row.stock}"] = "${failure.message}" }.also {
        demand(it.strangers.isEmpty(), VALUE, "${AppBundle.INDEX} has packages for ${it.strangers.sorted().joinToString(", ")}, which this registry does not have")
    }

    /** The packages of [pair], one for each of its apps. */
    fun of(assigned: AppAssignment, pair: String): PairPackages {
        val own = assigned.pairs[pair] ?: throw PackInputsRefused(MISSING, "the packages of $pair are not complete: ${lacks[pair] ?: "nobody has assigned them"}. ./gradlew apps makes them")
        return PairPackages(own.layout, own.producers.map { key -> synchronized(read) { read.getOrPut(key) { one(key) } } })
    }

    private fun one(key: String): ReviewApk {
        val row = rows.row(key)
        val file = directory.resolve("$key.apk")
        demand(Files.isRegularFile(file, NOFOLLOW_LINKS), MISSING, "the package $key.apk of ${row.app}, which ${AppBundle.INDEX} has")
        val sha256 = digest(Files.readAllBytes(file))
        demand(sha256 == row.sha256, VALUE, "$key.apk is not the package of ${AppBundle.INDEX}. ./gradlew apps makes both")
        return ReviewApk(row.app, key, file, sha256)
    }
}
