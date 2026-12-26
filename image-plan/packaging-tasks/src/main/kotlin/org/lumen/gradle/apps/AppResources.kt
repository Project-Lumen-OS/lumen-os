// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor

/**
 * The resources of an app without its assets. [compiled] gets `res.zip`, as aapt2 compiles them, and `resources.tsv`, what they are made of with its digests. [generated] gets the
 * classes R and Manifest. They have the names and numbers of the resources, so a translation leaves them as they are, and AppCode has nothing to compile.
 */
@CacheableTask
abstract class AppResources : DefaultTask() {
    @get:Inject protected abstract val workers: WorkerExecutor

    /** Only for the messages. Which package gives the sources makes no difference. */
    @get:Internal abstract val key: Property<String>
    @get:Internal abstract val tree: DirectoryProperty

    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories
    val sources: Provider<FileTree> get() = tree.map { it.asFileTree.matching { files -> files.include(AppTree.resourceFiles) } }

    /** An overlay has no classes, and some of its resources refer to another app. So nobody links it for the classes R. */
    @get:Input val withClasses: Provider<Boolean> get() = tree.map { !it.asFileTree.matching { files -> files.include(AppTree.codeFiles) }.isEmpty }

    /** AndroidPlatform has compared it with its digests. */
    @get:Internal abstract val sdk: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) val sdkFiles get() = sdk.map { SdkFiles(it.asFile).all.values }
    @get:OutputDirectory abstract val compiled: DirectoryProperty
    @get:OutputDirectory abstract val generated: DirectoryProperty

    @TaskAction
    fun compile() = workers.noIsolation().submit(AppResourcesWork::class.java) {
        it.key.set(key)
        it.tree.set(tree)
        it.withClasses.set(withClasses)
        it.sdk.set(sdk)
        it.scratch.set(temporaryDir)
        it.compiled.set(compiled)
        it.generated.set(generated)
    }
}

internal interface AppResourcesParameters : WorkParameters {
    val key: Property<String>
    val tree: DirectoryProperty
    val withClasses: Property<Boolean>
    val sdk: DirectoryProperty
    val scratch: DirectoryProperty
    val compiled: DirectoryProperty
    val generated: DirectoryProperty
}

internal abstract class AppResourcesWork : WorkAction<AppResourcesParameters> {
    override fun execute() = parameters.run {
        val name = key.get()
        val sources = AppTree(name, tree.get().asFile)
        val work = scratch.get().asFile.fresh()
        val (out, classes) = listOf(compiled, generated).map { it.get().asFile.fresh() }
        try {
            val zip = out.resolve(ZIP)
            Resources(SdkFiles(sdk.get().asFile), Programs(work), sources).run {
                compile(zip)
                if (withClasses.get()) link(zip, work.resolve("linked.apk"), java = classes)
            }
            out.resolve(LIST).writeText(sources.resources().listed())
        } catch (failure: GradleException) {
            throw GradleException("$name: ${failure.message}", failure)
        } finally {
            work.erase()
        }
    }

    companion object {
        const val ZIP = "res.zip"
        const val LIST = "resources.tsv"
    }
}
