// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import javax.inject.Inject
import org.gradle.api.Action
import org.gradle.api.Task
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.specs.Spec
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
 * A suite that is a function of its declared inputs. It does not get the module but a copy of the declared files of it. A file that
 * nobody has declared is not there, and the suite fails instead of leaving an answer that outlives a change of that file.
 *
 * A good end leaves [answer]. Gradle keeps it, or takes it from a build cache, while [words] and [held] stay the same. With [demanded]
 * nothing is kept: a gate runs in the build that asks for it. The same holds for a suite that [asksHost].
 */
@DisableCachingByDefault(because = "Decided for each build, see demanded")
abstract class SuiteRun : WorkerExec() {
    @get:Inject protected abstract val storage: FileSystemOperations

    @get:Internal abstract val module: DirectoryProperty

    /** Everything below it is made by a build. It is on the class path or in [products], or no input of a suite. */
    @get:Internal abstract val made: DirectoryProperty

    /** Emptied before the suite starts, and its java.io.tmpdir. */
    @get:Internal abstract val scratch: DirectoryProperty

    /** Emptied before the suite starts. Holds the copy of the declared files. */
    @get:Internal abstract val copy: DirectoryProperty

    /** Files outside of the module that the suite reads, such as the distribution that its nested builds run with. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) abstract val host: ConfigurableFileCollection

    /** Files that another task of this build makes and the suite reads, beside its class path. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) abstract val products: ConfigurableFileCollection

    /** The arguments, see [takes]. The places of this checkout are in them only by name. */
    @get:Input abstract val words: ListProperty<String>

    /** Which programs this computer has, for a suite that starts some of them, the property `computer` of the root project. Another version of any of them asks it again. */
    @get:Input @get:Optional abstract val computer: Property<String>

    /** Set where tasks are asked for as gates. */
    @get:Internal abstract val demanded: Property<Boolean>

    /** The suite asks the host itself, such as a program or a file system of it. Its answer is about that moment and is never kept. */
    @get:Internal abstract val asksHost: Property<Boolean>

    @get:OutputFile abstract val answer: RegularFileProperty

    private var before: String? = null

    init {
        // Looked up as late as possible: demandedGates of source-checks.gradle.kts grows while tasks are configured.
        val own = extensions.extraProperties
        demanded.convention(project.provider { own.has("demandedGates") && name in own["demandedGates"] as Set<*> })
        asksHost.convention(false)
        module.convention(project.layout.projectDirectory)
        made.convention(project.layout.buildDirectory)
        scratch.convention(made.dir("tmp/$name"))
        copy.convention(made.dir("suites/$name/module"))
        answer.convention(made.file("suites/$name/answer.txt"))
        outputs.upToDateWhen(Kept)
        outputs.cacheIf("a function of the declared bytes", Kept)
        doLast(Answered())
    }

    private object Kept : Spec<Task> {
        override fun isSatisfiedBy(task: Task) = (task as SuiteRun).run { !demanded.get() && !asksHost.get() }
    }

    /**
     * The arguments of the suite. A place is given as a file of Java or Gradle and never inside of a text. It is named by its place in the
     * module, in [scratch] or, if it is on the class path or in [products], in [made]. Any other one has to be in [host], see [requireKnownPlaces].
     */
    fun takes(arguments: Iterable<Any>) = words.set(arguments.map { word ->
        val plain = plainly(word)
        val file = plain as? File
        when {
            file == null -> "$plain".also { require(!it.startsWith("<")) { "BLOCKED: argument $it of $path" } }
            file.startsWith(scratch.get().asFile) -> place(SCRATCH, scratch, file)
            file.startsWith(made.get().asFile) -> place(MADE, made, file).also { require(file in classpath.files + products.files) { "BLOCKED: $path takes ${file.name}, which is not on its class path" } }
            file.startsWith(module.get().asFile) -> place(MODULE, module, file)
            else -> file.path
        }
    })

    private tailrec fun plainly(word: Any): Any = when (word) {
        is Provider<*> -> plainly(word.get())
        is FileSystemLocation -> word.asFile
        is Path -> word.toFile()
        is File, is CharSequence, is Number, is Boolean -> word
        else -> throw IllegalArgumentException("BLOCKED: $path cannot take a ${word.javaClass.simpleName}, whose text says nothing about it")
    }

    /**
     * Refuses every place that the key would not know, in the arguments, the options and the variables that the registration has set.
     * The module is reached through its copy only, whoever is asked. A place of the host is in [host], or [asksHost] says that nothing is kept.
     */
    private fun requireKnownPlaces() {
        val inside = Regex(Regex.escape(module.get().asFile.path) + "(?![A-Za-z0-9._+~-])")
        val given = variables().filterKeys { it !in PASSED }.map { (name, value) -> "$name=$value" }
        val reason = (words.get() + allJvmArgs + given).firstNotNullOfOrNull { word ->
            val named = listOf(MODULE, SCRATCH, MADE).any(word::startsWith) // by takes, which refuses a text that begins like this
            val places = if (word.startsWith("/")) listOf(word) else if (named) emptyList() else word.split(NO_PLACE).filter { it.startsWith("/") }
            when {
                inside.containsMatchIn(word) -> "a text with the place of the module, which is no declared file"
                word.split(NO_PLACE).any { ".." in it.split('/') } -> "a place by way of a parent directory"
                !asksHost.get() && !places.all { holds(File(it)) } -> "a place that is not in host"
                else -> null
            }?.let { "BLOCKED: $path is given $it: $word" }
        } ?: return
        // As after every other failure.
        storage.delete { it.delete(answer) }
        throw IllegalStateException(reason)
    }

    /** What the process of the suite gets: the names in [PASSED] and what the registration has set. The rest belongs to a terminal or to one run of a workflow. */
    private fun variables(): Map<String, Any> = environment.filter { (name, value) -> name in PASSED || System.getenv(name) != "$value" }

    /** One file of [host], or a directory with nothing but files of it. */
    private fun holds(place: File): Boolean {
        val known = host.files
        return place in known || known.any { it.startsWith(place) } && place.walkTopDown().filterNot(File::isDirectory).all { it in known }
    }

    private fun place(name: String, root: DirectoryProperty, file: File) = "$name/${file.relativeTo(root.get().asFile).invariantSeparatorsPath}"

    private fun declared(): List<File> {
        val (root, built) = listOf(module, made).map { it.get().asFile }
        return (inputs.files.files - classpath.files).filter { it.startsWith(root) && !it.startsWith(built) }.flatMap { it.walkTopDown().filter(File::isFile) }.distinct().sorted()
    }

    /** The names are those in the module, or those of the JARs in their order. The same files have the same key in any directory. */
    private fun bytes(): String {
        val root = module.get().asFile
        return (classpath.files.map { "class ${sha256(it)} ${it.name}" } + products.files.sorted().map { "product ${sha256(it)} ${it.name}" } + host.files.sorted().map { "host ${sha256(it)} ${it.name}" } +
            declared().map { "file ${sha256(it)} ${it.relativeTo(root).invariantSeparatorsPath}${if (it.canExecute()) " is a program" else ""}" }).joinToString("\n")
    }

    /**
     * The raw bytes of everything declared, and what else a JVM sees. Gradle trusts size and mtime of a file, leaves out much of a JAR
     * and knows nothing about the [variables] and the umask that a process inherits.
     */
    @Input
    fun getHeld(): String {
        requireKnownPlaces()
        val launcher = javaLauncher.get().metadata
        val process = File("/proc/self").toPath()
        val variables = variables().toSortedMap().map { "${it.key}=${it.value}" }.joinToString("\u0000")
        val now = bytes().also { before = it }
        return listOf(
            "jvm ${launcher.javaRuntimeVersion} ${sha256(launcher.installationPath.file("lib/modules").asFile.canonicalFile)}",
            "options $allJvmArgs",
            "process ${Files.readAllLines(process.resolve("status")).first { it.startsWith("Umask:") }.substringAfter(':').trim()} ${Files.getAttribute(process, "unix:uid")}",
            "environment ${sha256(variables.byteInputStream())}", now,
        ).joinToString("\n")
    }

    @TaskAction
    override fun exec() {
        check(args.isEmpty()) { "BLOCKED: arguments of $path are given with takes, as a part of its key" }
        val (root, stage, own) = listOf(module, copy, scratch).map { it.get().asFile }
        storage.delete { it.delete(answer, stage, own) }
        for (directory in listOf(stage, own)) Files.createDirectories(directory.toPath())
        for (file in declared()) {
            val target = stage.resolve(file.relativeTo(root)).toPath()
            Files.createDirectories(target.parent)
            Files.newInputStream(file.toPath(), NOFOLLOW_LINKS).use { Files.copy(it, target) }
            if (file.canExecute()) target.toFile().setExecutable(true)
        }
        setArgs(words.get().map {
            when {
                it.startsWith(MODULE) -> stage.resolve(it.removePrefix(MODULE).removePrefix("/")).path
                it.startsWith(SCRATCH) -> own.resolve(it.removePrefix(SCRATCH).removePrefix("/")).path
                it.startsWith(MADE) -> made.get().asFile.resolve(it.removePrefix(MADE).removePrefix("/")).path
                else -> it
            }
        })
        systemProperty("java.io.tmpdir", own)
        // The last two are for the builds that a suite starts. They follow from the task and from the JVM, which are in the key.
        environment = variables() + mapOf("TMPDIR" to own.path, "JAVA_HOME" to javaLauncher.get().metadata.installationPath.asFile.path)
        workingDir = stage
        super.exec()
    }

    /** Behind the end of the process, which has failed the task itself if it was no good one. */
    private class Answered : Action<Task> {
        override fun execute(task: Task): Unit = (task as SuiteRun).run {
            check(bytes() == before) { "BLOCKED: an input of $path was changed while it ran" }
            val file = answer.get().asFile.toPath()
            Files.createDirectories(file.parent)
            Files.writeString(file, "suite-answer-v1\nsuite $name\n${words.get().joinToString("") { "word $it\n" }}$before\n")
        }
    }

    private companion object {
        const val MODULE = "<module>"
        const val SCRATCH = "<scratch>"
        const val MADE = "<made>"

        /** What cannot be in a path of these projects. It parts the words of a text. */
        val NO_PLACE = Regex("[^A-Za-z0-9._/+~-]+")

        /** The variables that a suite takes over from whoever starts the build. Their values are a part of the key. */
        val PASSED = setOf("PATH", "HOME", "USER", "LOGNAME", "LANG", "LC_ALL", "LC_CTYPE", "TZ")
    }
}

internal fun sha256(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(input, digest).use { it.transferTo(OutputStream.nullOutputStream()) }
    return HexFormat.of().formatHex(digest.digest())
}

internal fun sha256(file: File): String = sha256(Files.newInputStream(file.toPath(), NOFOLLOW_LINKS))
