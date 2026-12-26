// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap
import java.util.jar.JarFile
import org.gradle.api.Action
import org.gradle.api.Task
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.specs.Spec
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

/**
 * What was looked at in this build. A task out of the configuration cache cannot ask another task for its state, but both can ask here.
 * It ends with the build, so nothing of an earlier one is in it.
 */
abstract class BuildWitness : BuildService<BuildServiceParameters.None> {
    private val seen = ConcurrentHashMap.newKeySet<String>()
    private val sums = ConcurrentHashMap<File, String>()

    fun saw(task: String) {
        seen += task
    }

    fun has(task: String): Boolean = task in seen

    /** Only for files that are the same ones for all tasks: the distribution and the JDK. They are read once. */
    fun sha256Once(file: File): String = sums.computeIfAbsent(file) { sha256(it) }
}

/**
 * One JAR from Kotlin sources, by the compiler of the running distribution. It keeps no reference to the script or the project, so
 * whatever depends on it can use the configuration cache.
 */
@DisableCachingByDefault(because = "Decided for each build by the environment of the compiler")
abstract class KotlinJar : WorkerExec() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection

    /** What the sources are compiled against. */
    @get:Classpath abstract val libraries: ConfigurableFileCollection

    /** Those of [libraries] whose internal types the sources may use. Their names are a part of [getRawInputs]. */
    @get:Internal abstract val friends: ConfigurableFileCollection

    /** The name of the module in the JAR. Without one the compiler takes its own. */
    @get:Input @get:Optional abstract val moduleName: Property<String>

    /** Libraries by file name with the only digest that is accepted. */
    @get:Input abstract val pins: MapProperty<String, String>

    /** Classes without which the JAR is refused. */
    @get:Input abstract val required: ListProperty<String>

    /** Names of other tasks of this type. The JAR is always made again in a build that leaves one of them out with -x. */
    @get:Input abstract val producers: ListProperty<String>

    @get:Internal abstract val witness: Property<BuildWitness>

    @get:Internal abstract val root: DirectoryProperty
    @get:OutputFile abstract val jar: RegularFileProperty

    /** Restored together with the JAR. A JAR edited in place, even with its size and time kept, is not reused. */
    @get:OutputFile abstract val seal: RegularFileProperty

    private val distribution: File = requireNotNull(project.gradle.gradleHomeDir).resolve("lib")
    private var before: String? = null

    init {
        root.convention(project.layout.projectDirectory)
        seal.convention(project.layout.buildDirectory.file("tmp/$name/jar.sha256"))
        val registered = project.gradle.sharedServices.registerIfAbsent("buildWitness", BuildWitness::class.java)
        witness.set(registered)
        usesService(registered)
        classpath = project.files(COMPILER.map { distribution.resolve("$it.jar") })
        mainClass.set("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
        // The compiler stamps JAR entries in its own time zone, which is not part of the key.
        jvmArgs("-Duser.timezone=UTC")
        // The same bytes for a third of the processor time: these runs are over before the second compiler of the JVM pays off.
        // The code cache as large as usual: with one compiler the JVM takes 48 MB, and a large module fills them.
        jvmArgs("-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC", "-XX:ReservedCodeCacheSize=240m")
        maxHeapSize = "384m"
        outputs.upToDateWhen(Sound)
        // Options injected into the compiler process are not part of the key.
        outputs.cacheIf("compiler output depends only on rawInputs and this type", Plain)
        doLast(Seal())
    }

    /**
     * Raw bytes of everything the compiler reads, checked on every invocation and before any reuse. Gradle trusts size and time and
     * knows only the major Java version: too weak to share a JAR between checkouts. No absolute paths: the same inputs have the same key in any directory.
     */
    @Input
    fun getRawInputs(): String = bytes().also {
        before = it
        witness.get().saw(name)
    }

    private fun bytes(): String {
        val jdk = javaLauncher.get().metadata
        val own = sources.files.sortedBy { it.path }
        val modules = jdk.installationPath.file("lib/modules").asFile.canonicalFile
        val jars = classpath.files + libraries.files + modules
        // A source below a linked directory looks like a file of its own. The place of the distribution may be linked, its files may not.
        require(own.isNotEmpty() && own.all { it.canonicalFile == it } && (own + jars).all(::plain)) { "BLOCKED: missing or linked compiler input" }
        require(libraries.files.containsAll(friends.files)) { "BLOCKED: a friend that is no library" }
        for (out in listOf(jar, seal).map { it.get().asFile }) {
            // A dangling link has a canonical path of its own and "does not exist": look at the entry itself.
            require(out.canonicalFile == out && (Files.notExists(out.toPath(), NOFOLLOW_LINKS) || plain(out) && Files.getAttribute(out.toPath(), "unix:nlink") == 1)) {
                "BLOCKED: linked compiler output"
            }
        }
        val sums = jars.associateWith { if (it == modules || it.startsWith(distribution)) witness.get().sha256Once(it) else sha256(it) }
        for ((name, wanted) in pins.get()) {
            require(sums.filterKeys { it.name == name }.values.toSet() == setOf(wanted)) { "BLOCKED: library digest of $name" }
        }
        val rows = own.map { "${sha256(it)}  ${it.relativeTo(root.get().asFile).invariantSeparatorsPath}" } +
            sums.map { (file, sum) -> "$sum  ${file.name}" } + friends.files.map { "friend  ${it.name}" }
        return rows.joinToString("\n", "${jdk.javaRuntimeVersion}\n")
    }

    @TaskAction
    override fun exec() {
        check(args.isNullOrEmpty()) { "BLOCKED: $path has no other arguments than its properties" }
        // A failed or interrupted compilation leaves nothing that says what the JAR is.
        Files.deleteIfExists(seal.get().asFile.toPath())
        // A fresh JAR, not an overlay on potentially stale classes. The compiler replaces the whole file.
        setArgs(listOf("-no-stdlib", "-no-reflect", "-jvm-target", "21", "-Werror", "-classpath", libraries.asPath, "-d", jar.get().asFile.path) +
            (if (moduleName.isPresent) listOf("-module-name", moduleName.get()) else emptyList()) +
            (if (friends.isEmpty) emptyList() else listOf("-Xfriend-paths=${friends.joinToString(",")}")) + sources.files.sortedBy { it.path }.map { it.path })
        super.exec()
    }

    /** No producer was left out, and nobody gave the compiler options that no key knows. */
    private fun ordinary() = producers.get().all(witness.get()::has) && Plain.isSatisfiedBy(this)

    private object Sound : Spec<Task> {
        // A missing one is seen by Gradle itself, which may then take both from a build cache.
        override fun isSatisfiedBy(task: Task) = (task as KotlinJar).run {
            val (made, saved) = listOf(jar, seal).map { it.get().asFile }
            ordinary() && (listOf(made, saved).any { !plain(it) } || saved.readText() == sha256(made))
        }
    }

    private object Plain : Spec<Task> {
        override fun isSatisfiedBy(task: Task) = (task as KotlinJar).environment.keys.none {
            it in setOf("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS") || it.startsWith("LD_")
        }
    }

    private class Seal : Action<Task> {
        override fun execute(task: Task): Unit = (task as KotlinJar).run {
            val made = jar.get().asFile
            JarFile(made).use { all -> for (name in required.get()) require(all.getEntry("$name.class") != null) { "BLOCKED: $name absent" } }
            require(bytes() == before) { "BLOCKED: compiler input changed during compilation" }
            seal.get().asFile.writeText(if (ordinary()) sha256(made) else "not for another build\n")
        }
    }

    companion object {
        /** The files of the compiler in the distribution, without their ending. */
        val COMPILER = listOf("kotlin-compiler-embeddable-2.4.10", "kotlin-stdlib-2.4.10", "kotlin-reflect-2.4.10",
            "kotlin-script-runtime-2.4.10", "kotlinx-coroutines-core-jvm-1.10.2", "annotations-24.0.1")
    }
}

private fun plain(file: File) = Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)

internal fun sha256(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(input, digest).use { it.transferTo(OutputStream.nullOutputStream()) }
    return HexFormat.of().formatHex(digest.digest())
}

internal fun sha256(file: File): String = sha256(Files.newInputStream(file.toPath(), NOFOLLOW_LINKS))
