// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask

/**
 * The packages in [directory] become what an image takes: `apps.tsv` beside them says which ones there are, with the name, the version, the models, the size and the
 * SHA-256 of each. A package without a line there is refused by the image.
 */
@UntrackedTask(because = "It copies a few lines, takes away what does not belong here, and says each time what the packages lack")
abstract class AppIndex : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val facts: ConfigurableFileCollection
    @get:Input abstract val keys: ListProperty<String>

    /** The table of assembleApps: what the sources say about each package, and which models get it. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val sources: RegularFileProperty
    @get:Internal abstract val directory: DirectoryProperty
    @get:OutputFile val index get() = directory.map { it.file(INDEX) }

    @TaskAction
    fun write() {
        val rows = AppsTable.joined(sources.get().asFile.readText(), facts.files.sortedBy { it.name }.map { it.readText() })
        val own = keys.get().map { "$it.apk" } + INDEX
        // A package of an app that is no longer in the table.
        directory.get().asFile.listFiles().orEmpty().filter { it.name !in own }.forEach { it.erase() }
        index.get().asFile.writeText(AppsTable.text(rows))
        logger.lifecycle("PACKAGES ${rows.size} in ${directory.get().asFile}, unsigned")
        AppsTable.lacks(rows)?.let(logger::lifecycle)
    }

    companion object {
        const val INDEX = "apps.tsv"
        const val HOME = "LumenHome"
    }
}

/** The keys of the packages that one of [models] gets, by the table packages.tsv of assembleApps. */
fun packagesOf(table: String, models: Set<String>): Set<String> = table.lines().drop(1).filter(String::isNotEmpty).map { it.split('\t') }
    .filter { cells -> cells[5].split(',').any { it in models } }.map { it[0] }.toSet()

/**
 * The packages that the images of [models] get, alone in one directory, with an apps.tsv of their own in the form of `apps`. So an image waits for no package that it does not have.
 */
@UntrackedTask(because = "It copies a few small files, and says each time what the packages lack")
abstract class ImagePackages : DefaultTask() {
    @get:Input abstract val models: SetProperty<String>

    /** The table of assembleApps, and what the tasks of the packages have left. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val sources: RegularFileProperty
    @get:Internal abstract val facts: DirectoryProperty
    @get:Internal abstract val packages: DirectoryProperty
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun collect() {
        val table = sources.get().asFile.readText()
        val keys = packagesOf(table, models.get()).sorted()
        val out = destination.get().asFile.fresh()
        val rows = AppsTable.joined(table, keys.map { facts.get().file("$it.tsv").asFile.readText() })
        for (key in keys) packages.get().file("$key.apk").asFile.copyTo(out.resolve("$key.apk"))
        out.resolve(AppIndex.INDEX).writeText(AppsTable.text(rows))
        logger.lifecycle("PACKAGES ${rows.size} for ${models.get().sorted().joinToString(", ")}, unsigned")
        AppsTable.lacks(rows)?.let(logger::lifecycle)
    }
}

/** The table apps.tsv. */
internal object AppsTable {
    /** The planner reads this table with AppRows. */
    val HEAD = listOf("key", "app", "package", "code", "version", "models", "size", "sha256", "tmdb")

    fun text(rows: List<List<String>>): String = (listOf(HEAD) + rows).joinToString("") { it.joinToString("\t", postfix = "\n") }

    /** What a person has to know about these packages. */
    fun lacks(rows: List<List<String>>): String? = if (rows.none { it[1] == AppIndex.HOME && it.last() == "-" }) null else
        "${AppIndex.HOME} has no key of the film database and shows no posters. -PtmdbKeyFile=<file> puts one in."

    /** The line of each package by the table [sources] and by its own [facts]. Both have the name and the version, and aapt2 has read the second ones out of the package. */
    fun joined(sources: String, facts: List<String>): List<List<String>> {
        val known = sources.lines().map { it.split('\t') }.associateBy { it[0] }
        return facts.map { line ->
            val made = line.trimEnd().split('\t')
            val said = known[made[0]] ?: throw GradleException("${made[0]}: assembleApps does not know this package")
            if (said.take(5) != made.take(5)) throw GradleException("${made[0]}: the package is ${made.slice(2..4).joinToString(" ")}, and its sources say ${said.slice(2..4).joinToString(" ")}")
            said.take(6) + made.drop(5)
        }
    }
}

/** Says which packages were asked for by name, and where they are. */
@UntrackedTask(because = "It only speaks")
abstract class ShowPackages : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val facts: ConfigurableFileCollection

    /** The packages of [facts], each `<key>.apk`. */
    @get:Internal abstract val packages: ConfigurableFileCollection

    @TaskAction
    fun show() {
        val places = packages.files.associateBy { it.nameWithoutExtension }
        for (file in facts.files.sortedBy { it.name }) file.readText().trimEnd().split('\t').let { row ->
            logger.lifecycle("${row[1]}: ${row[2]} ${row[4]} (${row[3]}), unsigned, ${places[row[0]]}")
        }
    }
}
