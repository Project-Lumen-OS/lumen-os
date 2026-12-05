// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.TreeMap
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction

/**
 * A pipeline step that runs one of the existing engines (a Python or shell script of the tree) unchanged, from the gsi
 * tree, with every line of its output shown: the Gradle task is the entry point, the script stays the implementation
 * until a port pays off (docs/repo/PIPELINE.md). In the command, `{model}` becomes the registry folder of `-Pmodel=`
 * (ModelRegistry) and `{code}` the model code as given; a step that names either refuses to run without -Pmodel.
 * Never up to date: each run is the engine's own run (the engines keep their own caches).
 */
abstract class LumenTask : DefaultTask() {
    /** The gsi tree (the root project folder). */
    @get:Internal
    abstract val gsi: Property<File>

    /** The command, `{model}` / `{code}` placeholders allowed. */
    @get:Input
    abstract val command: ListProperty<String>

    /** Extra environment of the command. */
    @get:Input
    abstract val environment: MapProperty<String, String>

    /** -Pmodel= as given (a model code, a registry folder or an old name). */
    @get:Input
    @get:Optional
    abstract val model: Property<String>

    /** A sentence printed before the run (what is about to happen, where). */
    @get:Input
    @get:Optional
    abstract val banner: Property<String>

    /** Also write the command's output to this file (a report the next step or CI reads). */
    @get:Internal
    abstract val output: Property<File>

    init {
        outputs.upToDateWhen { false }
        environment.convention(emptyMap())
    }

    @TaskAction
    fun run() {
        val tree = gsi.get()
        val code = model.getOrElse("")
        var folder: String? = null
        val cmd = command.get().map { a ->
            if (a.contains("{model}") || a.contains("{code}")) {
                if (folder == null) folder = ModelRegistry(tree).folder(code)
                a.replace("{model}", folder!!).replace("{code}", code.lowercase(Locale.ROOT))
            } else a
        }
        if (banner.isPresent) logger.lifecycle(banner.get())
        logger.lifecycle("> " + cmd.joinToString(" "))
        val rc = Proc.run(cmd, tree, environment.get(), output.orNull)
        if (rc != 0) throw GradleException("$name: ${cmd[minOf(2, cmd.size - 1)]} exited $rc")
    }
}

/** Child processes of the pipeline tasks: from a folder, with extra environment, output shown and/or kept. */
object Proc {
    /** Runs cmd in dir; every line to stdout and, when given, to `copy`. Returns the exit code. */
    fun run(cmd: List<String>, dir: File, env: Map<String, String> = emptyMap(), copy: File? = null): Int {
        val pb = ProcessBuilder(cmd).directory(dir).redirectErrorStream(true)
        env(pb, env)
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

    /** Runs cmd in dir with its output (stdout + stderr) into `log` only. Returns the exit code. */
    fun toFile(cmd: List<String>, dir: File, env: Map<String, String>, log: File, append: Boolean = true): Int {
        log.parentFile?.mkdirs()
        val pb = ProcessBuilder(cmd).directory(dir).redirectErrorStream(true)
            .redirectOutput(if (append) ProcessBuilder.Redirect.appendTo(log) else ProcessBuilder.Redirect.to(log))
        env(pb, env)
        return pb.start().waitFor()
    }

    /** The stdout of cmd (stderr shown), or null when it exits non-zero. */
    fun out(cmd: List<String>, dir: File, env: Map<String, String> = emptyMap()): String? {
        val pb = ProcessBuilder(cmd).directory(dir).redirectError(ProcessBuilder.Redirect.INHERIT)
        env(pb, env)
        val p = pb.start()
        val text = p.inputStream.bufferedReader().readText()
        return if (p.waitFor() == 0) text else null
    }

    /** The build's environment (the client's, as the Gradle daemon sees it), the tool paths of Host, then `extra`. */
    private fun env(pb: ProcessBuilder, extra: Map<String, String>) {
        pb.environment().clear()
        pb.environment().putAll(System.getenv())
        pb.environment().putAll(Host.toolEnv())
        pb.environment().putAll(extra)
    }
}

/**
 * The descriptors of the registry (devices/<code>/device.conf, build.conf, ota.conf ...) through
 * tools/devices/layered.py, the one reader: a descriptor's file, else its table in the folder's TOML file
 * (devices/<code>/model.toml, vendors/<v>/<axis>/<family>/<family>.toml).
 */
object Descriptor {
    /** The own key=value text of a descriptor, null when the folder has none. */
    fun text(gsi: File, conf: File): String? {
        val p = ProcessBuilder(listOf("python3", "-B", File(gsi, "tools/devices/layered.py").path, "--text", conf.path))
            .directory(gsi).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val text = p.inputStream.bufferedReader().readText()
        return if (p.waitFor() == 0) text else null
    }

    /** The descriptor exists (its file or its table). */
    fun exists(gsi: File, conf: File): Boolean =
        ProcessBuilder(listOf("python3", "-B", File(gsi, "tools/devices/layered.py").path, "--exists", conf.path))
            .directory(gsi).redirectError(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0
}

/**
 * The model registry as the pipeline tasks read it: `-Pmodel=` takes a model code (g0082, G0130) and resolves to the
 * registry folder under devices/ that serves it (devices/README.md). A folder's own name works too, and so does an old
 * name listed in devices/ALIASES.tsv (old name, model code). Every other fact of a model stays with the scripts that
 * already read the registry (tools/devices/devices.py, build.py, model.py).
 */
class ModelRegistry(gsi: File) {
    private val folderOf = TreeMap<String, String>()

    init {
        val devices = File(gsi, "devices")
        for (d in devices.listFiles(File::isDirectory) ?: emptyArray()) {
            val conf = if (d.name.startsWith("_")) null else Descriptor.text(gsi, File(d, "device.conf"))
            if (conf == null) continue
            folderOf[d.name.lowercase(Locale.ROOT)] = d.name
            for (code in value(conf, "models").split(Regex("\\s+"))) {
                if (code.isNotEmpty()) folderOf.putIfAbsent(code.lowercase(Locale.ROOT), d.name)
            }
        }
        val aliases = File(devices, "ALIASES.tsv")
        if (aliases.isFile) {
            for (line in aliases.readLines()) {
                val f = line.split("\t")
                if (line.startsWith("#") || f.size < 2) continue
                val target = folderOf[f[1].trim().lowercase(Locale.ROOT)]
                if (target != null) folderOf.putIfAbsent(f[0].trim().lowercase(Locale.ROOT), target)
            }
        }
    }

    /** The registry folder of `model` (a model code, a folder name or an alias); a clear error otherwise. */
    fun folder(model: String?): String {
        if (model.isNullOrEmpty()) throw GradleException("this task needs -Pmodel=<model code> (./gradlew models lists them)")
        return folderOf[model.trim().lowercase(Locale.ROOT)]
            ?: throw GradleException("unknown model '$model' (./gradlew models lists them)")
    }

    companion object {
        /** One key of a device.conf's text (the last line that sets it), "" when it has none. */
        fun value(conf: String, key: String): String {
            var v = ""
            for (line in conf.lines()) if (line.startsWith("$key=")) v = line.substring(key.length + 1).trim()
            return v
        }
    }
}
