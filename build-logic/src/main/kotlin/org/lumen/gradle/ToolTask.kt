// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.util.function.BiFunction
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor

/**
 * A step that is a class of one of our Kotlin projects (`lumen.kotlin`). It runs inside the build, in a class loader of its own, so no process starts.
 * [step] names the class, a `BiFunction<File, List<String>, List<String>>`: it takes the checkout and the words of the step and answers what is wrong.
 */
@DisableCachingByDefault(because = "it takes less time than a look into the cache")
abstract class ToolTask : DefaultTask() {
    @get:Inject protected abstract val workers: WorkerExecutor

    /** The runtime classpath of the project. */
    @get:Classpath abstract val program: ConfigurableFileCollection
    @get:Input abstract val step: Property<String>
    @get:Input abstract val words: ListProperty<String>

    /** Every file of the tree that the step reads. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val reads: ConfigurableFileCollection
    @get:Internal abstract val root: Property<File>

    /** For a step that only asks: an empty file that says it has been green for these files. Without it the step always runs. */
    @get:OutputFile @get:Optional abstract val passed: RegularFileProperty

    // Without this Gradle takes the property for an output even if it has no value, and starts the same step only once.
    init { outputs.upToDateWhen { (it as ToolTask).passed.isPresent } }

    @TaskAction
    fun run() {
        workers.classLoaderIsolation { classpath.from(program) }.submit(ToolWork::class.java) {
            this.step.set(this@ToolTask.step)
            this.words.set(this@ToolTask.words)
            this.root.set(this@ToolTask.root)
        }
        workers.await()
        passed.orNull?.asFile?.writeText("")
    }
}

internal interface ToolWords : WorkParameters {
    val step: Property<String>
    val words: ListProperty<String>
    val root: Property<File>
}

internal abstract class ToolWork : WorkAction<ToolWords> {
    override fun execute() {
        @Suppress("UNCHECKED_CAST")
        val step = Class.forName(parameters.step.get()).getDeclaredConstructor().newInstance() as BiFunction<File, List<String>, List<String>>
        val wrong = step.apply(parameters.root.get(), parameters.words.get())
        if (wrong.isNotEmpty()) throw GradleException(wrong.joinToString("\n"))
    }
}
