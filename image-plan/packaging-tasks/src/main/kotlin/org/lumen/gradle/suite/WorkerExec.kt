// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.io.File
import javax.inject.Inject
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor

/**
 * JavaExec with its process in a worker. While the process runs Gradle has the lock of the project back, so tasks of one project
 * that do not need each other go at the same time, up to --max-workers. The next action of the task waits for the process.
 */
@DisableCachingByDefault(because = "Each registration says for itself what may be reused")
abstract class WorkerExec : JavaExec() {
    @get:Inject protected abstract val workers: WorkerExecutor

    @TaskAction
    override fun exec() {
        check(executable == null && argumentProviders.isEmpty()) { "BLOCKED: $path is given its program or arguments in a way that WorkerExec does not pass on" }
        val words = listOf(javaLauncher.get().executablePath.asFile.path) + allJvmArgs + listOf("-cp", classpath.asPath, mainClass.get()) + args.orEmpty()
        val variables = environment.mapValues { "${it.value}" }
        val place = workingDir
        workers.noIsolation().submit(WorkerProcess::class.java) {
            it.command.set(words)
            it.environment.set(variables)
            it.directory.set(place)
        }
    }
}

/** The same for one JVM of a task that has another type. */
fun WorkerExecutor.startJava(classpath: FileCollection, main: String, options: List<String>, arguments: List<Any>, place: File) =
    noIsolation().submit(WorkerProcess::class.java) {
        it.command.set(listOf("${System.getProperty("java.home")}/bin/java") + options + listOf("-cp", classpath.asPath, main) + arguments.map { word -> "$word" })
        it.environment.set(System.getenv())
        it.directory.set(place)
    }

internal interface WorkerCommand : WorkParameters {
    val command: ListProperty<String>
    val environment: MapProperty<String, String>
    val directory: DirectoryProperty
}

internal abstract class WorkerProcess @Inject constructor(private val processes: ExecOperations) : WorkAction<WorkerCommand> {
    override fun execute() {
        processes.exec {
            it.commandLine(parameters.command.get())
            it.environment = parameters.environment.get()
            it.workingDir = parameters.directory.get().asFile
        }.assertNormalExitValue()
    }
}
