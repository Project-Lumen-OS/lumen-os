// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.io.OutputStream
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction

/**
 * A step that runs one of the existing engines (a Python or shell script of the tree) unchanged, from the gsi tree, with every line of
 * its output shown: the Gradle task is the entry point, the script stays the implementation until a port pays off.
 * Never up to date: each run is the engine's own run (the engines keep their own caches).
 */
abstract class LumenTask : DefaultTask() {
    /** The gsi tree (the root project folder). */
    @get:Internal
    abstract val gsi: Property<File>

    @get:Input
    abstract val command: ListProperty<String>

    /** Variables beside those of the caller. */
    @get:Internal
    abstract val environment: MapProperty<String, String>

    /** Also write the command's output to this file (a report the next step or CI reads). */
    @get:Internal
    abstract val output: Property<File>

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun run() {
        val cmd = command.get()
        logger.lifecycle("> " + cmd.joinToString(" "))
        val rc = started(cmd, gsi.get(), output.orNull)
        if (rc != 0) throw GradleException("$name: ${cmd[minOf(2, cmd.size - 1)]} exited $rc")
    }

    /** Runs cmd in dir with the build's environment and the tool paths of [Host]; every line to stdout and, when given, to `copy`. */
    private fun started(cmd: List<String>, dir: File, copy: File?): Int {
        val pb = ProcessBuilder(cmd).directory(dir).redirectErrorStream(true)
        // the client's environment, as the Gradle daemon sees it
        pb.environment().clear()
        pb.environment().putAll(System.getenv())
        pb.environment().putAll(Host.toolEnv())
        pb.environment().putAll(environment.get())
        val p = pb.start()
        copy?.parentFile?.mkdirs()
        val sinks = listOfNotNull<OutputStream>(System.out, copy?.outputStream())
        p.inputStream.use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                for (s in sinks) s.write(buf, 0, n)
            }
        }
        System.out.flush()
        sinks.filter { it !== System.out }.forEach { it.close() }
        return p.waitFor()
    }
}
