// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.lumen.gradle.inputs.InputStore

/** What the build of a base takes from the computer and not from its recipe. None of it changes the base. */
class BaseHost(val sources: String, val out: String, val image: String, val script: String, val jobs: String? = null, val memory: String? = null,
    val nice: String? = null, val ccache: String? = null, val ccacheProgram: String? = null, val ccacheSize: String = "50G")

/** The orders for docker, as lists of words. */
object BaseContainer {
    fun name(recipe: BaseRecipe) = "lumen-base-${recipe.name}-${recipe.part.name.lowercase()}"

    /** The build of [recipe] with the [mounts] of [PatchedSources]. */
    fun build(recipe: BaseRecipe, host: BaseHost, mounts: List<String>): List<String> = buildList {
        addAll(listOf("run", "--name", name(recipe)))
        host.memory?.let { addAll(listOf("--memory=$it", "--memory-swap=$it")) }
        addAll(listOf("-e", "JOBS=${host.jobs ?: recipe.jobs}"))
        host.ccache?.let {
            val program = host.ccacheProgram ?: throw GradleException("baseCcache needs baseCcacheProgram, the path of a static ccache, because the container has none")
            addAll(listOf("-v", "$it:/ccache", "-v", "$program:/usr/local/bin/ccache:ro", "-e", "USE_CCACHE=1", "-e", "CCACHE_EXEC=/usr/local/bin/ccache",
                "-e", "CCACHE_DIR=/ccache", "-e", "CCACHE_MAXSIZE=${host.ccacheSize}"))
        }
        if (recipe.out == "separate") {
            addAll(listOf("-v", "${host.sources}:/src:ro", "-v", "${host.out}:/out", "-v", "${host.out}/repo_TRACE_FILE:/src/.repo/TRACE_FILE"))
            for (path in mounts) addAll(listOf("-v", "${host.out}/overrides/$path:/src/$path:ro"))
        } else addAll(listOf("-v", "${host.sources}:/src"))
        addAll(listOf("-v", "${host.script}:/container.sh:ro", host.image))
        host.nice?.let { addAll(listOf("nice", "-n", it)) }
        addAll(listOf("bash", "/container.sh", "build", recipe.product, recipe.out, recipe.dexpreopt, recipe.uffdGc, recipe.attempts) + recipe.targets)
    }

    /** What a build of [recipe] would do, for a person and for a comparison. It needs neither the sources nor docker. */
    fun plan(recipe: BaseRecipe, host: BaseHost): String = buildString {
        val files = recipe.patches.flatMap { (_, file) -> SourcePatch.parse(file.readBytes()).files.map { it.path } }.toSortedSet()
        appendLine("base ${recipe.name} ${recipe.part.name.lowercase()}")
        appendLine("product ${recipe.product}")
        appendLine("env ${(recipe.early + recipe.late).entries.joinToString(" ") { "${it.key}=${it.value}" }}")
        appendLine("make m -j${host.jobs ?: recipe.jobs} ${recipe.targets.joinToString(" ")}")
        appendLine("attempts ${recipe.attempts}")
        for ((name, _) in recipe.patches) appendLine("patch $name")
        for (file in files) appendLine("file $file")
        appendLine("docker ${build(recipe, host, files.toList()).joinToString(" ")}")
    }
}

/** The properties that all tasks for a base share. */
@UntrackedTask(because = "the sources, the container and the build of a base lie outside of the repository")
abstract class BaseTask : DefaultTask() {
    @get:Internal
    abstract val root: Property<File>

    /** -Pbase. */
    @get:Input
    @get:Optional
    abstract val base: Property<String>

    /** -PbasePart=lib, single modules instead of the system image. */
    @get:Input
    abstract val part: Property<String>

    /** -PbaseTargets, modules to build instead of what the recipe names. They are no system image, so this goes with the part lib. */
    @get:Input
    @get:Optional
    abstract val targets: Property<String>

    /** -PbaseRecipe=next, with the patches of lineage/bases/next.toml. */
    @get:Input
    abstract val recipe: Property<String>

    /** -PbaseSources, the synced sources. */
    @get:Internal
    abstract val sources: Property<File>

    /** -PbaseOut, by default a directory for each base in the cache. */
    @get:Internal
    abstract val out: Property<File>

    @get:Internal
    abstract val cache: Property<File>

    @get:Internal
    abstract val jobs: Property<String>

    @get:Internal
    abstract val memory: Property<String>

    @get:Internal
    abstract val nice: Property<String>

    @get:Internal
    abstract val ccache: Property<String>

    @get:Internal
    abstract val ccacheProgram: Property<String>

    /** -PbaseFloorMb. The container is stopped if the computer has less free memory, 0 is never. */
    @get:Internal
    abstract val floorMb: Property<Long>

    protected fun loaded(): BaseRecipe {
        val name = base.orNull ?: throw GradleException("which base? Give -Pbase=${RecordedBase.read(File(root.get(), BaseRecipe.RECORDED)).joinToString("|") { it.name }}")
        val which = if (targets.isPresent) BasePart.LIB else BasePart.entries.firstOrNull { it.name.lowercase() == part.get() } ?: throw GradleException("basePart is system or lib")
        if (recipe.get() !in setOf("recorded", "next")) throw GradleException("baseRecipe is recorded or next")
        return BaseRecipe.load(root.get(), name, which, recipe.get() == "next", targets.orNull)
    }

    protected fun place(recipe: BaseRecipe): File = out.orNull ?: File(cache.get(), "base/${recipe.name}-${recipe.part.name.lowercase()}")

    protected fun host(recipe: BaseRecipe) = BaseHost(sources.get().path, place(recipe).path, containerImage(recipe.container), File(root.get(), "lineage/container.sh").path,
        jobs.orNull, memory.orNull, nice.orNull, ccache.orNull, ccacheProgram.orNull)

    /** The container for the Android build is named after its definition, so another definition never takes the old container. */
    protected fun containerImage(definition: String) = "lumen-android-build:${InputStore.sha256(File(root.get(), definition)).take(12)}"

    protected fun syncedSources(): File = sources.get().also {
        if (!File(it, "build/envsetup.sh").isFile) throw GradleException("$it has no Android sources. ./gradlew baseSources gets them, or name another directory with -PbaseSources")
    }

    protected fun ensureContainer(definition: String) {
        val image = containerImage(definition)
        if (docker(listOf("image", "inspect", image), quiet = true) == 0) return
        logger.lifecycle("building the container $image from $definition")
        val code = docker(listOf("build", "-t", image, "-f", File(root.get(), definition).path, temporaryDir.path))
        if (code != 0) throw GradleException("docker build ended with $code")
    }

    /** Runs the container [name] and stops it before the memory of the computer runs out. */
    protected fun contained(name: String, words: List<String>) {
        docker(listOf("rm", "-f", name), quiet = true)
        val guard = thread(isDaemon = true) {
            try {
                while (floorMb.get() > 0) {
                    Thread.sleep(TimeUnit.SECONDS.toMillis(5))
                    val free = freeMb() ?: return@thread
                    if (free < floorMb.get()) {
                        logger.error("$name is stopped: the computer has $free MB of free memory, baseFloorMb is ${floorMb.get()}")
                        docker(listOf("stop", name), quiet = true)
                        return@thread
                    }
                }
            } catch (_: InterruptedException) { // the container has ended
            }
        }
        try {
            val code = docker(words)
            if (code != 0) throw GradleException("the container $name ended with $code")
        } finally {
            guard.interrupt()
            docker(listOf("rm", "-f", name), quiet = true)
        }
    }

    protected fun docker(words: List<String>, quiet: Boolean = false): Int {
        val builder = ProcessBuilder(listOf("docker") + words).redirectErrorStream(true)
        if (quiet) builder.redirectOutput(ProcessBuilder.Redirect.DISCARD)
        val process = try {
            builder.start()
        } catch (e: java.io.IOException) {
            throw GradleException("the program docker is needed for a base (${e.message})")
        }
        process.outputStream.close()
        if (!quiet) process.inputStream.bufferedReader().forEachLine { logger.lifecycle(it) }
        return process.waitFor()
    }

    private fun freeMb(): Long? {
        val facts = File("/proc/meminfo").takeIf { it.isFile }?.readLines() ?: return null
        return listOf("MemAvailable:", "SwapFree:").sumOf { key -> facts.firstOrNull { it.startsWith(key) }?.split(Regex("\\s+"))?.get(1)?.toLong() ?: 0 } / 1024
    }
}

/** `basePlan`. */
abstract class BasePlanTask : BaseTask() {
    @TaskAction
    fun show() = loaded().let { logger.quiet(BaseContainer.plan(it, host(it)) + "key ${InputStore.sha256(it.sources())}") }
}

/** `baseSources`. */
abstract class BaseSourcesTask : BaseTask() {
    @TaskAction
    fun sync() {
        ensureContainer(CONTAINER)
        val manifest = File(temporaryDir, "manifest.xml").apply { writeText(SourceManifest.pinned(root.get())) }
        val tree = sources.get().apply { mkdirs() }
        contained("lumen-base-sources", buildList {
            addAll(listOf("run", "--name", "lumen-base-sources"))
            memory.orNull?.let { add("--memory=$it") }
            addAll(listOf("-v", "$tree:/src", "-v", "$manifest:/manifest.xml:ro", "-v", "${File(root.get(), "lineage/container.sh")}:/container.sh:ro",
                containerImage(CONTAINER), "bash", "/container.sh", "sources"))
        })
        logger.lifecycle("The Android sources of ${BaseRecipe.MANIFEST} are in $tree")
    }

    private companion object {
        /** Which container gets the sources does not change them, so it is the one without a loose end. */
        const val CONTAINER = "lineage/Dockerfile.next"
    }
}

/** `basePatches`: only the copies with the patches, to see whether they belong to the sources. */
abstract class BasePatchesTask : BaseTask() {
    @TaskAction
    fun patch() {
        val recipe = loaded()
        val out = place(recipe).apply { mkdirs() }
        PatchedSources(sources.get(), out).make(recipe.patches)
        logger.lifecycle("${recipe.patches.size} patches apply exactly, the changed files are in ${File(out, "overrides")}")
    }
}

/** `buildBase`. */
abstract class BuildBaseTask : BaseTask() {
    @TaskAction
    fun build() {
        val recipe = loaded()
        syncedSources()
        val text = recipe.sources() // what the build is made of, before it starts
        val out = place(recipe).apply { mkdirs() }
        for (old in listOf("BASE_INFO.txt", SOURCES)) File(out, old).delete()
        val mounts = if (recipe.out == "separate") PatchedSources(sources.get(), out).make(recipe.patches) else emptyList()
        File(out, "repo_TRACE_FILE").writeText("") // the build writes to this file of the sources, which are only read
        ensureContainer(recipe.container)
        contained(BaseContainer.name(recipe), BaseContainer.build(recipe, host(recipe), mounts))
        if (recipe.part != BasePart.SYSTEM) return logger.lifecycle("The modules are in $out/target/product")
        val made = if (recipe.out == "separate") out else File(sources.get(), "out")
        val image = File(made, "target/product").listFiles().orEmpty().map { File(it, "system.img") }.singleOrNull { it.isFile }
            ?: throw GradleException("the build has not left one system.img below $made/target/product")
        File(out, SOURCES).writeText(text)
        File(out, "BASE_INFO.txt").writeText("${InputStore.sha256(image)}  system.img\nsource ${recipe.table} ${InputStore.sha256(text)}\n")
        logger.lifecycle("$image\n" + File(out, "BASE_INFO.txt").readText() + "docs/BASE.md says how an image is built on it.")
    }

    private companion object {
        /** The text of the source key, beside BASE_INFO.txt. */
        const val SOURCES = "base-sources.txt"
    }
}
