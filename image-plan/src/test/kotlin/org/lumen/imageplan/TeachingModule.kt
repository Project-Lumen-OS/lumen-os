// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import java.util.HexFormat

/** What assembleApps says about the teaching models. A real module has it in its build directory. */
internal const val PACKAGES = "packages.tsv"

/**
 * A module below [parent] with the tables of [teaching] in the places of the real ones, see src/test/fixtures/registry/README.md. [StandIns] answers the SHA-256 of each of them
 * with the reviewed one. So every program that takes reviewed tables alone reads them as a build would. Only the JVM of the suite does that, and a table that a case changes has
 * its own digest again.
 */
internal fun teachingModule(teaching: Path, parent: Path): Path {
    val module = Files.createTempDirectory(parent.toRealPath(), "teaching-")
    Files.copy(teaching.resolve(PACKAGES), module.resolve(PACKAGES))
    for (name in listOf("registry.toml", Planner.TABLE, LivePolicy.TABLE, AppLabels.TABLE)) {
        val text = Files.readString(teaching.resolve(name))
        Files.writeString(module.resolve(name), text)
        StandIns.pins[HexFormat.of().formatHex(StandIns.real().digest(text.encodeToByteArray()))] = Reviewed.digests.getValue(name)
    }
    return module
}

/**
 * A table of packages for the real registry in [module], made of the published version codes: every row there is a package for its models, with the code that went out, the lower one
 * that waits, or the next one after a package of the Store. So the suites about the real tables need no sources of the apps, and `matrixCheck` asks the real packages.
 */
internal fun publishedPackages(module: Path, scratch: Path): Path {
    val codes = PublishedCodes.load(module)
    val places = Planner.load(module.resolve("registry.toml")).registry.planned().map { it.profile }.distinct().flatMap { profile -> profile.apps.build.map { Triple(profile, it, codes.of(profile, it)) } }
    val rows = places.groupBy { (profile, app, row) -> if (app == "LumenProjector") "Projector-${profile.id}" else "${app.removePrefix("Lumen")}-${(row?.line ?: "*").replace("*", "every")}" }.map { (key, own) ->
        val (_, app, row) = own.first()
        // An app that only test images have never went out and has no row.
        AppRow(key, app, PackageIdentity(row?.owner ?: "org.lumen.test", row?.waits ?: row?.least ?: 1, row?.version ?: "1.0"), own.map { it.first.id }.toSet())
    }
    return Files.writeString(Files.createTempDirectory(scratch.toRealPath(), "table-").resolve(PACKAGES), AppRows.text(rows))
}

/** The packages that [pair] takes out of a neutral projection, as a stage gets them. */
internal fun AppProjection.taken(pair: String): PairPackages = jobs.getValue(pair).let { (layout, apks) -> PairPackages(layout, apks) }
