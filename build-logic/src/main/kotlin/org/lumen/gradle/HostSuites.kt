// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor
import org.lumen.gradle.inputs.AndroidSdk
import org.lumen.gradle.inputs.HostProgram
import org.lumen.gradle.inputs.InputLock
import org.lumen.gradle.inputs.InputStore

/**
 * The host tests that are scripts (Python, shell and plain Java harnesses started by them). tools/suites.tsv has a row
 * for each of them and says what it needs, and each row is a task of its own:
 *
 *   ./gradlew suite-NAME        one suite
 *   ./gradlew hostSuites        every suite of the kind `test`
 *   ./gradlew mutantSuites      the suites of the kind `mutants`: they break the code on purpose and ask whether the tests see it
 *   ./gradlew simulations       the long ones: whole installations and updates on made-up partitions
 *
 * A suite runs from the root of the tree with a temporary folder and an empty home of its own, so it cannot lean on a file
 * that only one developer has. What it needs and this computer lacks makes it a named SKIP and never a silent one. With
 * -PsuitesComplete=true it is an error, so that a computer that has to run everything cannot lose a suite unseen.
 */
data class Suite(val name: String, val kind: String, val needs: List<String>, val command: List<String>) {
    companion object {
        const val TABLE = "tools/suites.tsv"
        val KINDS = listOf("test", "mutants", "simulation", "hand")

        fun read(root: File): List<Suite> {
            val rows = File(root, TABLE).readLines().withIndex().filter { (_, l) -> l.isNotBlank() && !l.startsWith("#") }.map { (i, l) ->
                val f = l.split("\t")
                if (f.size != 4 || f.any { it.isBlank() } || f[1] !in KINDS) throw GradleException("$TABLE:${i + 1}: want name, kind (${KINDS.joinToString()}), needs or -, command")
                val needs = if (f[2] == "-") emptyList() else f[2].split(",")
                needs.firstOrNull { it.substringBefore(":") !in Needs.KNOWN }?.let { throw GradleException("$TABLE:${i + 1}: unknown need $it") }
                Suite(f[0], f[1], needs, f[3].split(" "))
            }
            val twice = rows.groupBy { it.name }.filterValues { it.size > 1 }.keys
            if (twice.isNotEmpty()) throw GradleException("$TABLE: two rows for $twice")
            return rows
        }
    }
}

/** What a suite can need beyond Python, a shell and the JDK of the build, and how somebody gets it. */
object Needs {
    val KNOWN = mapOf(
        "headers" to "the framework header jar: ./gradlew fetchInputs -Pinputs=framework-headers, or -PlumenHeaders=FILE",
        "sdk" to "the Android SDK: ./gradlew sdk, or ANDROID_HOME",
        "kernel" to "the built modules of the kernel hub (lumen-port-* of inputs.lock) in kernel/lumen_port/prebuilt of the vendor",
        "program" to "a program of this computer",
        "python" to "a module of Python 3",
        "fonts" to "the libraries that draw text for Java: sudo apt install libfreetype6 libfontconfig1",
        "network" to "a file from the network, and this build is offline",
        "room" to "GB of free disk where TMPDIR is (/tmp without it)",
        "copy" to "a copy of the tree, because the suite writes into it",
        "file" to "a file that Git does not hold",
        "env" to "a variable with the place of files of a stock firmware, see the head of the test")

    /** What no computer gets out of the repository and its public inputs, so nobody can be asked for it. */
    private val PRIVATE = setOf("file", "env", "kernel")
    fun isPrivate(need: String) = need.substringBefore(":") in PRIVATE

    fun missing(need: String, root: File, env: Map<String, String>): String? {
        val what = need.substringAfter(":", "")
        val there = when (need.substringBefore(":")) {
            "headers" -> env["HEADERS_JAR"]?.let { File(it).isFile } == true
            "sdk" -> env["ANDROID_HOME"]?.let { File(it, "build-tools").isDirectory && File(it, "platforms").isDirectory } == true
            "kernel" -> File(root, "vendors").listFiles()?.any { v -> File(v, "kernel/lumen_port/prebuilt").listFiles()?.any { it.name.endsWith(".ko") } == true } == true
            "program" -> env.getValue("PATH").split(File.pathSeparator).any { File(it, what).canExecute() }
            "network" -> env[OFFLINE] == null
            "room" -> true   // SuiteRoom asks for it, because it depends on what runs beside the suite
            "copy" -> true   // RunSuite makes it
            "fonts" -> listOf("libfreetype.so.6", "libfontconfig.so.1").all { name -> LIBRARIES.any { File(it, name).isFile } }
            "python" -> ProcessBuilder("python3", "-c", "import $what").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0
            "env" -> !env[what].isNullOrBlank()
            else -> File(root, what).exists()
        }
        val get = HostProgram.read(File(root, HostProgram.FILE)).firstOrNull { it.path.endsWith("/$what") || it.path.endsWith("/$what/__init__.py") }
        return if (there) null else (if (what.isEmpty()) "" else "$what, ") + KNOWN.getValue(need.substringBefore(":")) +
            (if (what.isEmpty() || get == null) "" else ": sudo apt install ${get.pkg}")
    }

    /** Set for the suites of a build with --offline. */
    const val OFFLINE = "LUMEN_OFFLINE"
    private val LIBRARIES = listOf("/usr/lib/x86_64-linux-gnu", "/usr/lib/aarch64-linux-gnu", "/usr/lib64", "/usr/lib")
}

/**
 * The disk that the suites of a build share. A suite says with `room:<GB>` what it writes at most, one without it counts as [USUAL]. It starts when that much is free
 * beside what the running ones may still write, so many of them at once cannot fill the disk.
 */
internal class SuiteRoom(private val free: () -> Long) {
    private var taken = 0L

    /** Waits for running suites to end if need be. False if there is not enough room without any of them either. */
    fun take(gigabytes: Long): Boolean = synchronized(this) {
        while (free() - taken < gigabytes + KEPT) {
            if (taken == 0L) return false
            @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN") (this as Object).wait(2_000)
        }
        taken += gigabytes
        true
    }

    fun give(gigabytes: Long): Unit = synchronized(this) {
        taken -= gigabytes
        @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN") (this as Object).notifyAll()
    }

    companion object {
        const val USUAL = 1L
        /** This much stays free for everybody else. */
        const val KEPT = 2L
        private val places = java.util.concurrent.ConcurrentHashMap<String, SuiteRoom>()
        fun of(place: File): SuiteRoom = places.computeIfAbsent(place.path) { SuiteRoom { place.usableSpace shr 30 } }
        fun need(needs: List<String>): Long = needs.firstOrNull { it.startsWith("room:") }?.substringAfter(":")?.toLong() ?: USUAL
    }
}

/**
 * Deletes a work folder and nothing else. `File.deleteRecursively` of Kotlin goes through links to folders, and a test may have a link to a folder of the checkout
 * in its copy of the tree: it would delete the sources.
 */
internal fun File.erase() {
    if (!Files.exists(toPath(), LinkOption.NOFOLLOW_LINKS)) return
    Files.walkFileTree(toPath(), object : SimpleFileVisitor<Path>() {
        override fun visitFile(file: Path, attributes: BasicFileAttributes) = FileVisitResult.CONTINUE.also { Files.delete(file) }

        override fun postVisitDirectory(folder: Path, failure: IOException?) = FileVisitResult.CONTINUE.also { Files.delete(folder) }
    })
}

/**
 * The tree for a suite that writes into it. In the checkout, the suites beside it would read what this one breaks on purpose, and one that somebody stops would
 * leave it there. Without what Git and Gradle keep in a tree. The sources of others are links, because no test changes them.
 */
internal fun File.copyTree(to: File) {
    val from = toPath()
    Files.walkFileTree(from, object : SimpleFileVisitor<Path>() {
        private fun there(place: Path): Path = to.toPath().resolve(from.relativize(place).toString())

        override fun preVisitDirectory(folder: Path, attributes: BasicFileAttributes): FileVisitResult {
            val name = folder.fileName.toString()
            if (folder != from && name in LEFT) return FileVisitResult.SKIP_SUBTREE
            if (name == "third_party") return FileVisitResult.SKIP_SUBTREE.also { Files.createSymbolicLink(there(folder), folder) }
            return FileVisitResult.CONTINUE.also { Files.createDirectories(there(folder)) }
        }

        override fun visitFile(file: Path, attributes: BasicFileAttributes) = FileVisitResult.CONTINUE.also {
            Files.copy(file, there(file), StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS)
        }
    })
}

private val LEFT = setOf(".git", ".gradle", ".kotlin", "build", "__pycache__")

/** The same behind a program that was just stopped: a child of it can still write for a moment. */
internal fun File.eraseWritten() {
    repeat(20) {
        try { return erase() } catch (_: IOException) { Thread.sleep(250) }
    }
    erase()
}

interface SuiteParameters : WorkParameters {
    val name: Property<String>
    val root: Property<File>
    val command: ListProperty<String>
    val needs: ListProperty<String>
    val env: MapProperty<String, String>
    val work: Property<File>
    val log: Property<File>
    val answer: Property<File>
    val complete: Property<Boolean>
}

/** One row of the table. It may read any file of the tree, so no answer of it is kept. */
@UntrackedTask(because = "a script may read every file of the tree")
abstract class HostSuite : DefaultTask() {
    @get:Internal abstract val root: Property<File>
    @get:Internal abstract val command: ListProperty<String>
    @get:Internal abstract val needs: ListProperty<String>
    @get:Internal abstract val env: MapProperty<String, String>
    @get:Internal abstract val work: Property<File>
    @get:Internal abstract val log: Property<File>

    /** One line for the summary: `ok`, `SKIP` or `RED`, the seconds, and why. */
    @get:Internal abstract val answer: Property<File>

    /** Whether a suite that does not run is an error. */
    @get:Internal abstract val complete: Property<Boolean>

    @get:Inject abstract val workers: WorkerExecutor

    // A worker and not the task itself, because the tasks of one project run beside each other only while they wait for one.
    @TaskAction
    fun run() {
        val task = this
        workers.noIsolation().submit(RunSuite::class.java) {
            name.set(task.name.removePrefix("suite-"))
            root.set(task.root)
            command.set(task.command)
            needs.set(task.needs)
            env.set(task.env)
            work.set(task.work)
            log.set(task.log)
            answer.set(task.answer)
            complete.set(task.complete)
        }
    }
}

abstract class RunSuite : WorkAction<SuiteParameters> {
    override fun execute() {
        val p = parameters
        val dir = p.work.get()
        dir.erase()
        val tmp = File(dir, "tmp").apply { mkdirs() }
        val vars = p.env.get() + mapOf("TMPDIR" to tmp.path, "HOME" to File(dir, "home").apply { mkdirs() }.path)
        val lacks = p.needs.get().mapNotNull { need -> Needs.missing(need, p.root.get(), vars)?.let { need to it } }
        if (lacks.isNotEmpty()) return skip(0, "needs " + lacks.joinToString("; ") { it.second }, lacks.any { Needs.isPrivate(it.first) })
        // The store names a file by its SHA-256, and d8 takes a library only under a name that ends in .jar.
        val headers = File(vars.getValue("HEADERS_JAR"))
        val named = if (headers.name.endsWith(".jar") || !headers.isFile) headers
        else Files.createSymbolicLink(File(dir, "framework-headers.jar").toPath(), headers.toPath()).toFile()
        val out = p.log.get().apply { parentFile.mkdirs() }
        val room = SuiteRoom.of(dir.parentFile)
        val gigabytes = SuiteRoom.need(p.needs.get())
        if (!room.take(gigabytes)) {
            dir.erase()
            return skip(0, "needs $gigabytes ${Needs.KNOWN.getValue("room")} and ${SuiteRoom.KEPT} more for the rest of the computer")
        }
        var process: Process? = null
        // The folder goes in every case: green, red, a build that somebody stops, and a Gradle that ends in the middle.
        val clean = Thread {
            process?.run { (descendants().toList() + toHandle()).forEach { it.destroyForcibly() } }
            dir.eraseWritten()
        }
        Runtime.getRuntime().addShutdownHook(clean)
        var began = System.nanoTime()
        val rc = try {
            val tree = if ("copy" in p.needs.get()) File(dir, "tree").also { p.root.get().copyTree(it) } else p.root.get()
            began = System.nanoTime()
            val started = ProcessBuilder(words()).directory(tree).redirectErrorStream(true).redirectInput(File("/dev/null")).redirectOutput(out)
                .apply { environment().clear(); environment().putAll(vars + ("HEADERS_JAR" to named.path)) }.start()
            process = started
            started.waitFor()
        } finally {
            clean.run()
            runCatching { Runtime.getRuntime().removeShutdownHook(clean) }
            room.give(gigabytes)
        }
        val seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - began)
        val lines = out.readLines().filter { it.isNotBlank() }
        val last = lines.lastOrNull()?.take(160) ?: ""
        when (rc) {
            0 -> say("ok", seconds, last)
            77 -> skip(seconds, last)
            else -> {
                say("RED", seconds, "exit $rc, $last")
                val told = lines.filter { it.startsWith("FAIL") || "ERROR" in it || "rror:" in it }.take(20).ifEmpty { lines.takeLast(20) }
                throw GradleException("suite ${p.name.get()}: exit $rc, the whole answer is in $out\n" + told.joinToString("\n") { it.take(300) })
            }
        }
    }

    private fun words(): List<String> {
        val c = parameters.command.get()
        val file = File(parameters.root.get(), c[0])
        if (!file.isFile) throw GradleException("${Suite.TABLE}: ${parameters.name.get()} starts ${c[0]}, which is not in the tree")
        val by = when {
            file.name.endsWith(".py") -> listOf("python3", "-B")
            file.useLines { it.firstOrNull() }?.contains("bash") == true -> listOf("bash")
            else -> listOf("sh")
        }
        return by + c
    }

    private fun skip(seconds: Long, why: String, excused: Boolean = false) {
        say("SKIP", seconds, why)
        if (parameters.complete.get() && !excused) throw GradleException("suite ${parameters.name.get()} did not run: $why")
    }

    private fun say(word: String, seconds: Long, why: String) {
        parameters.answer.get().apply { parentFile.mkdirs() }.writeText("$word\t$seconds\t$why\n")
        if (word != "ok") println("$word ${parameters.name.get()}: $why")
    }
}

/** What a group of suites came to: how many are ok, and each one that did not run with its reason. */
@UntrackedTask(because = "prints the answers of the suites of this run")
abstract class SuiteSummary : DefaultTask() {
    @get:Internal abstract val answers: ListProperty<File>

    @TaskAction
    fun run() {
        val rows = answers.get().filter { it.isFile }.map { it.nameWithoutExtension to it.readText().trimEnd().split("\t", limit = 3) }
        val skipped = rows.filter { it.second[0] == "SKIP" }
        logger.lifecycle("$name: ${rows.count { it.second[0] == "ok" }} suites ok, ${skipped.size} not run here, ${rows.sumOf { it.second[1].toLong() }} s of work")
        skipped.groupBy({ it.second[2] }, { it.first }).forEach { (why, names) -> logger.lifecycle("  not run: ${names.joinToString(", ")}: $why") }
    }
}

/**
 * The test scripts that nothing starts: every script below a test folder, and every one whose name says that it is a test. One runs if it has a row, or if a build file of a module or
 * another script that runs names it.
 */
internal fun lostScripts(root: File, rows: List<Suite>): List<String> {
    val outside = setOf("build", ".gradle", ".git", "image-plan", "third_party", "node_modules")
    val files = root.walkTopDown().onEnter { it.name !in outside }.filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.toList()
    fun name(path: String) = path.substringAfterLast('/')
    fun folder(path: String) = path.substringBeforeLast('/', "")
    val scripts = files.filter { path -> name(path).substringAfterLast('.') in setOf("py", "sh", "ps1") &&
        (folder(path).split('/').any { it == "test" || it == "tests" } || name(path).substringBeforeLast('.').let { it.startsWith("test_") || it.endsWith("_test") }) }.groupBy(::name)
    val (word, module) = Regex("[\\w-]+(?:\\.[\\w-]+)*") to Regex("(?m)^\\s*(?:import|from)\\s+(\\w+)")
    fun named(by: String): List<String> {
        val text = File(root, by).readText()
        val words = word.findAll(text).map { it.value }.toSet()
        // Two scripts with one name are told apart by their folder.
        return (words + module.findAll(text).map { it.groupValues[1] + ".py" }).flatMap { said -> scripts[said].orEmpty().let { all -> if (all.size == 1) all else all.filter { folder(it) == folder(by) || name(folder(it)) in words } } }
    }
    val runs = HashSet<String>()
    val next = ArrayDeque(rows.map { it.command[0] } + files.filter { name(it) == "build.gradle.kts" })
    while (next.isNotEmpty()) next.removeFirst().let { if (runs.add(it)) next += named(it) }
    return (scripts.values.flatten() - runs).sorted()
}

/** Every row has its script, and no test script of the tree is left out without a word. */
@UntrackedTask(because = "looks at the names of the whole tree")
abstract class SuiteTableGuard : DefaultTask() {
    @get:Internal abstract val root: Property<File>

    @TaskAction
    fun run() {
        val top = root.get()
        val rows = Suite.read(top)
        val gone = rows.map { it.command[0] }.filter { !File(top, it).isFile }.map { "$it has a row and is not in the tree" }
        val problems = gone.ifEmpty { lostScripts(top, rows).map { "nothing starts $it: give it a row, or delete it" } }
        if (problems.isNotEmpty()) throw GradleException("${Suite.TABLE}: " + problems.joinToString("\n  ", "\n  "))
        logger.lifecycle("$name: ${rows.size} rows, and nobody has forgotten a test script")
    }
}

/** The program behind tools/apps/app, for every test that is a script. image-plan compiles it, unless `-Plumen.apps=CLASSPATH` names one that is there already. */
object AppsProgram {
    const val VARIABLE = "LUMEN_APPS"

    private fun given(p: Project): String? = p.providers.gradleProperty("lumen.apps").orNull

    /** What a test that needs the program waits for. */
    fun tasks(p: Project): List<String> = if (given(p) == null) listOf(":image-plan:scriptsProgram") else emptyList()

    fun classPath(p: Project): String {
        given(p)?.let { return it }
        val library = requireNotNull(p.gradle.gradleHomeDir).resolve("lib").listFiles().orEmpty().single { Regex("kotlin-stdlib-[0-9.]+\\.jar").matches(it.name) }
        return listOf(File(p.rootDir, "image-plan/build/classes/plan.jar"), library).joinToString(File.pathSeparator)
    }
}

/** The tasks of the table, for the root project. */
object HostSuites {
    fun register(p: Project, out: File) {
        val root = p.rootDir
        if (!File(root, Suite.TABLE).isFile) return
        val pr = p.providers
        val java = System.getProperty("java.home")
        // Where ./gradlew sdk and ./gradlew fetchInputs put them, unless somebody says another place.
        val kept = InputStore.cache(System.getenv("LUMEN_CACHE"), System.getProperty("user.home"))
        val sdk = AndroidSdk.place(pr.gradleProperty("androidSdk").orNull, System::getenv, kept).path
        val jar = pr.gradleProperty("lumenHeaders").orElse(pr.environmentVariable("HEADERS_JAR")).getOrElse(
            InputStore(File(kept, "inputs")).place(InputLock.read(File(root, InputLock.FILE)).select(listOf("framework-headers")).single()).path)
        val vars = mapOf(
            "PATH" to listOf("$java/bin", pr.environmentVariable("PATH").getOrElse("/usr/bin:/bin"), "/usr/sbin", "/sbin").joinToString(File.pathSeparator),
            "JAVA_HOME" to java, "GRADLE_USER_HOME" to p.gradle.gradleUserHomeDir.path, "LANG" to "C.UTF-8", "PYTHONDONTWRITEBYTECODE" to "1", "HEADERS_JAR" to jar, "ANDROID_HOME" to sdk, "ANDROID_SDK" to sdk,
            "LUMEN_KT_LIB" to File(out, "kt/install/kt/lib").path, AppsProgram.VARIABLE to AppsProgram.classPath(p)) + (if (p.gradle.startParameter.isOffline) mapOf(Needs.OFFLINE to "1") else emptyMap())
        val room = HostRoom.of(p)
        // Beside the tree and not below it: the key tools refuse a folder inside of the tree, and so should everything else.
        val scratch = File(pr.environmentVariable("TMPDIR").getOrElse("/tmp"), "lumen-suites-${Integer.toHexString(root.path.hashCode())}")
        val rows = Suite.read(root)
        for (s in rows) p.tasks.register("suite-${s.name}", HostSuite::class.java) {
            group = "suites"
            description = "${s.kind}: ${s.command.joinToString(" ")}"
            this.root.set(root)
            command.set(s.command)
            needs.set(s.needs)
            env.set(vars + s.needs.filter { it.startsWith("env:") }.map { it.removePrefix("env:") }.associateWith { pr.environmentVariable(it).getOrElse("") })
            work.set(File(scratch, s.name))
            log.set(File(out, "suites/log/${s.name}.log"))
            answer.set(File(out, "suites/answer/${s.name}.tsv"))
            complete.set(pr.gradleProperty("suitesComplete").map { it == "true" }.orElse(false))
            usesService(room)
            if (p.findProject(":kt") != null) dependsOn(":kt:installDist")
            dependsOn(AppsProgram.tasks(p))
            mustRunAfter(p.tasks.named { it in setOf("fetchInputs", "sdk") }) // the same build may only be bringing what a suite needs
        }
        fun all(task: String, kind: String, what: String) = p.tasks.register(task, SuiteSummary::class.java) {
            group = "verification"
            description = what
            val mine = rows.filter { it.kind == kind }
            dependsOn(mine.map { "suite-${it.name}" })
            answers.set(mine.map { File(out, "suites/answer/${it.name}.tsv") })
        }
        all("hostSuites", "test", "The host tests that are scripts (${Suite.TABLE}). What this computer lacks for one is named.")
        all("mutantSuites", "mutants", "Whether these tests see code that is broken on purpose. Takes long.")
        all("simulations", "simulation", "Whole installations and updates on made-up partitions. Takes long.")
        p.tasks.register("guardSuites", SuiteTableGuard::class.java) {
            group = "verification"
            description = "Every test script of the tree has its row in ${Suite.TABLE}, or one that has a row starts it."
            this.root.set(root)
        }
    }
}
