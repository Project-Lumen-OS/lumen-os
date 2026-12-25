// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.lang.reflect.InvocationTargetException
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor

/**
 * The rules of the package apprules of the planner: the keys of the remote, what a manifest declares, and above all which calls an app may send to the vendor interface of a
 * projector. No package is made of sources that break one. With [packages] the last question is asked about finished packages.
 */
@CacheableTask
abstract class AppRules : DefaultTask() {
    @get:Inject protected abstract val workers: WorkerExecutor

    /** The planner and what it runs with. */
    @get:Classpath abstract val runtime: ConfigurableFileCollection

    /** The output of assembleApps. */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val sources: DirectoryProperty

    /** The tables of the models and of the vendor interfaces, by their places in the checkout. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val tables: ConfigurableFileCollection
    @get:Internal abstract val checkout: DirectoryProperty

    /** The packages that are asked. Without any all that are assembled. */
    @get:Input abstract val keys: ListProperty<String>

    /** If there are any, only those of [keys] that the images of these models have. The others are not made then. */
    @get:Input abstract val models: SetProperty<String>
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val packages: ConfigurableFileCollection
    @get:Internal abstract val packageDirectory: DirectoryProperty

    /** Its program dexdump reads the classes. */
    @get:Internal abstract val sdk: DirectoryProperty
    @get:OutputFile abstract val answer: RegularFileProperty

    @TaskAction
    fun ask() {
        val own = if (models.get().isEmpty()) keys.get() else packagesOf(sources.get().file("reports/packages.tsv").asFile.readText(), models.get()).intersect(keys.get().toSet()).sorted()
        val places = listOf(checkout, sources).map { it.get().asFile.path } + own.joinToString(",").ifEmpty { "-" } + answer.get().asFile.path
        val classes = if (packages.isEmpty) emptyList() else listOf(packageDirectory.get().asFile, sdk.get().file("build-tools/36.0.0/dexdump").asFile).map { it.path }
        workers.classLoaderIsolation { it.classpath.from(runtime) }.submit(AppRulesWork::class.java) { it.words.set(places + classes) }
    }
}

internal interface AppRulesWords : WorkParameters { val words: ListProperty<String> }

/** The planner is no part of this build, so it is reached by its name. */
internal abstract class AppRulesWork : WorkAction<AppRulesWords> {
    override fun execute() {
        val main = Class.forName("org.lumen.imageplan.apprules.AppRulesKt").getMethod("main", Array<String>::class.java)
        try { main.invoke(null, parameters.words.get().toTypedArray()) } catch (wrong: InvocationTargetException) { throw wrong.targetException }
    }
}
