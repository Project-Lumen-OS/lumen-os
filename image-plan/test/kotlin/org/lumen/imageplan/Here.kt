// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Models
import org.lumen.models.Table

/** What assembleApps says about the teaching models. A real module has it in its build directory. */
internal const val PACKAGES = "packages.tsv"

/**
 * Where the tests find their files. A suite about packaging takes the teaching models, see the README beside them, and a suite about the models the real ones: so a model that somebody is adding turns no suite
 * about packaging red. What of the checkout the tests read is said in build.gradle.kts, and a file that is missing there would leave an old answer standing.
 */
internal object Here {
    val checkout: Path = Path.of(System.getProperty("lumen.tree")).toRealPath()
    /** image-plan, with the real models beside it. */
    val module: Path = checkout.resolve("image-plan")
    private val fixtures = module.resolve("test/fixtures")
    /** A small checkout with the teaching models. They have one for each decision of the owner, also for one that no real model has today. */
    val teachingCheckout: Path = fixtures.resolve("teaching")
    /** Images of the pinned mkfs.erofs, all of synthetic trees. */
    val erofs: Path = fixtures.resolve("erofs-lz4")
    /** Small ext4 file systems. */
    val ext4: Path = fixtures.resolve("ext4")
    /** What a synthetic Android build leaves. */
    val buildout: Path = fixtures.resolve("buildout")
    /** The neutral base of [org.lumen.gradle.imagetasks.NeutralCheckout]. */
    val base: Path = fixtures.resolve("base")

    val planner: Planner by lazy { Planner.load(module) }
    val teaching: Planner by lazy { planner(teachingCheckout) }

    /** The planner of the models of [root] with some of their files changed, see [changed]. The places of the apps are the real ones. */
    fun planner(root: Path, vararg change: Pair<String, (String) -> String>): Planner = Planner(Registry.of(changed(root, *change)), AppPlaces.load(module))

    /** The folder image-plan of a new checkout below [parent], with the teaching models beside it, their [PACKAGES] and the places of the apps in it. */
    fun teachingModule(parent: Path): Path {
        val root = Files.createTempDirectory(parent.toRealPath(), "teaching-")
        for (folder in listOf("devices", "vendors")) teachingCheckout.resolve(folder).toFile().copyRecursively(root.resolve(folder).toFile())
        val module = Files.createDirectories(root.resolve("image-plan"))
        Files.copy(teachingCheckout.resolve(PACKAGES), module.resolve(PACKAGES))
        this.module.resolve(AppPlaces.TABLE).let { from -> module.resolve(AppPlaces.TABLE).let { Files.createDirectories(it.parent); Files.copy(from, it) } }
        return module
    }
}

/** The models of the checkout [root] with these files changed, each by its name there. A new one has an empty text before. */
internal fun changed(root: Path, vararg change: Pair<String, (String) -> String>): Models {
    val (files, edits) = Models.reader(root) to change.toMap()
    val folders = Models.folders(root) + edits.keys.filter { it.startsWith("devices/") }.map { it.split('/')[1] }
    return Models(folders.distinct(), { name -> edits[name]?.invoke(files(name).orEmpty()) ?: files(name) })
}

/** This text with [old] changed, which stands in it once. */
internal fun String.planted(old: String, new: String): String { check(split(old).size == 2) { "a planted fault does not apply once: $old" }; return replace(old, new) }

/** The same models with LumenHome at another place, so every layout is another one with the same apps. */
internal fun Planner.moved() = Planner(registry, AppPlaces(Table.read(AppPlaces.TABLE, Files.readString(Here.module.resolve(AppPlaces.TABLE)).planted("priv-app/LumenHome/LumenHome.apk", "app/LumenHome/LumenHome.apk"), "app", "recipe", "path")))

/** This model.toml with [items] as the list [key] of its table release, and without that list if there are none. */
internal fun String.released(key: String, vararg items: String): String = replace(Regex("(?ms)^$key = \\[.*?]\n"), "").let { text ->
    if (items.isEmpty()) text else text.planted("[release]\n", "[release]\n$key = [${items.joinToString { "'$it'" }}]\n")
}

/**
 * A table of packages for the real models beside [module], made of the published version codes: every row there is a package for its models, with the code that went out, the lower one
 * that waits, or the next one after a package of the Store. So the suites about the real tables need no sources of the apps, and `matrixCheck` asks the real packages.
 */
internal fun publishedPackages(module: Path, scratch: Path): Path {
    val codes = PublishedCodes.load(module)
    val places = Registry.load(module).planned().flatMap { profile -> profile.apps.build.map { Triple(profile, it, codes.of(profile, it)) } }
    val rows = places.groupBy { (profile, app, row) -> if (app == "LumenProjector") "Projector-${profile.id}" else "${app.removePrefix("Lumen")}-${(row?.line ?: "*").replace("*", "every")}" }.map { (key, own) ->
        val (_, app, row) = own.first()
        // An app that only test images have never went out and has no row.
        AppRow(key, app, PackageIdentity(row?.owner ?: "org.lumen.test", row?.waits ?: row?.least ?: 1, row?.version ?: "1.0"), own.map { it.first.id }.toSet())
    }
    return Files.writeString(Files.createTempDirectory(scratch.toRealPath(), "table-").resolve(PACKAGES), AppRows.text(rows))
}

/** The packages that [model] takes out of a neutral projection, as a stage gets them. */
internal fun AppProjection.taken(model: String): ModelPackages = jobs.getValue(model).let { (layout, apks) -> ModelPackages(layout, apks) }
