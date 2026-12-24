// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.lang.reflect.InvocationTargetException
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor

/**
 * Puts the source tree of every package together, as the recipe of its app in the checkout says. The rules are in the package appsource of the
 * planner. First it is asked which trees there are, then each one is a work item of its own.
 */
@DisableCachingByDefault(because = "The trees of all models are 500 MB, and to make them takes no longer than to fetch them. The packages made of them are what is worth keeping")
abstract class AssembleApps : DefaultTask() {
    @get:Inject protected abstract val workers: WorkerExecutor
    @get:Inject protected abstract val storage: FileSystemOperations

    /** The planner and what it runs with. */
    @get:Classpath abstract val runtime: ConfigurableFileCollection

    /** The files below [places], see [takes]. The recipes reach nothing else. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories
    abstract val sources: ConfigurableFileCollection

    /** The models and their apps. The tables beside it are read together with it. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val registry: RegularFileProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val tables: ConfigurableFileCollection

    /** The keys of the packages, by its name in the checkout. It is one of [sources]. */
    @get:Input abstract val packages: Property<String>

    @get:Internal abstract val checkout: DirectoryProperty
    @get:Input abstract val places: ListProperty<String>
    @get:Input abstract val without: ListProperty<String>

    /** Keys of packages, or apps. Empty for all that the images need. */
    @get:Input abstract val names: SetProperty<String>

    /** Refuse a copy whose origin has changed since somebody looked at it, as a release has to. */
    @get:Input abstract val strict: Property<Boolean>

    /** One directory for each package, by its key. */
    @get:OutputDirectory abstract val destination: DirectoryProperty

    /** trees.tsv, models.tsv and for each tree its files with their origins. */
    @get:OutputDirectory abstract val reports: DirectoryProperty

    init {
        names.convention(emptySet())
        strict.convention(false)
    }

    /** The folders and files of [checkout] that apps are made of, without the folders [without] and without outputs. */
    fun takes(places: List<String>, without: List<String>) {
        this.places.set(places)
        this.without.set(without)
        sources.from(checkout.map { root ->
            root.asFileTree.matching {
                it.include(places.flatMap { place -> listOf(place, "$place/**") })
                it.exclude(without.map { place -> "$place/**" } + "**/build/**")
            }
        })
    }

    @TaskAction
    fun assemble() {
        val (out, about) = listOf(destination, reports).map { it.get().asFile }
        storage.delete { it.delete(out, about) }
        out.mkdirs()
        start("plan", registry.get().asFile.path, packages.get(), named(names.get().sorted()))
        workers.await()
        val trees = about.resolve("trees.tsv").readLines().drop(1).map { it.substringBefore('\t') }
        for (tree in trees) start("tree", tree, strict.get().toString())
        workers.await()
        start("join")
        workers.await()
        logger.lifecycle("ASSEMBLED ${out.list().orEmpty().size} apps in $out")
    }

    private fun named(words: List<String>) = words.joinToString(",").ifEmpty { "-" }

    private fun start(vararg words: String) {
        workers.classLoaderIsolation { it.classpath.from(runtime) }.submit(AppSourceWork::class.java) {
            it.words.set(listOf(checkout.get().asFile.path, named(places.get()), named(without.get()), destination.get().asFile.path, reports.get().asFile.path) + words)
        }
    }
}

internal interface AppSourceWords : WorkParameters { val words: ListProperty<String> }

/** The planner is no part of this build, so it is reached by its name. */
internal abstract class AppSourceWork : WorkAction<AppSourceWords> {
    override fun execute() {
        val main = Class.forName("org.lumen.imageplan.appsource.AppSourcesKt").getMethod("main", Array<String>::class.java)
        try { main.invoke(null, parameters.words.get().toTypedArray()) } catch (wrong: InvocationTargetException) { throw wrong.targetException }
    }
}
