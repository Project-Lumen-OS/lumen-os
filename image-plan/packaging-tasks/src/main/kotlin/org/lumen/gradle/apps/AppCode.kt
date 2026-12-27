// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor

/** The classes of an app: `classes.dex` if it has Java sources, and `code.tsv`, these sources with their digests. The libraries that the sources name are in it as a whole: d8 takes no class away. A changed text or picture is none of them. */
@CacheableTask
abstract class AppCode : DefaultTask() {
    @get:Inject protected abstract val workers: WorkerExecutor

    /** Only for the messages. Which package gives the sources makes no difference. */
    @get:Internal abstract val key: Property<String>
    @get:Internal abstract val tree: DirectoryProperty

    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories
    val sources: Provider<FileTree> get() = tree.map { it.asFileTree.matching { files -> files.include(AppTree.codeFiles) } }

    /** The classes R of AppResources. */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val generated: DirectoryProperty

    /** The libraries of others that an app may name, each one file `<name>-<version>.jar`. */
    @get:Classpath abstract val libraries: ConfigurableFileCollection

    /** The output of AndroidPlatform, which has looked at the tools too. Their digests are in its key. */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val platform: DirectoryProperty
    @get:Internal abstract val sdk: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) val sdkFiles get() = sdk.map { SdkFiles(it.asFile).all.values }
    @get:Input val javaVersion = Runtime.version().toString()
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun compile() = workers.noIsolation().submit(AppCodeWork::class.java) {
        it.key.set(key)
        it.tree.set(tree)
        it.generated.set(generated)
        it.libraries.from(libraries)
        it.platform.set(platform)
        it.sdk.set(sdk)
        it.scratch.set(temporaryDir)
        it.destination.set(destination)
    }
}

internal interface AppCodeParameters : WorkParameters {
    val key: Property<String>
    val tree: DirectoryProperty
    val generated: DirectoryProperty
    val libraries: ConfigurableFileCollection
    val platform: DirectoryProperty
    val sdk: DirectoryProperty
    val scratch: DirectoryProperty
    val destination: DirectoryProperty
}

internal abstract class AppCodeWork : WorkAction<AppCodeParameters> {
    override fun execute() = parameters.run {
        val name = key.get()
        val sources = AppTree(name, tree.get().asFile)
        val android = SdkFiles(sdk.get().asFile)
        val work = scratch.get().asFile.fresh()
        val out = destination.get().asFile.fresh()
        val programs = Programs(work)
        try {
            out.resolve(LIST).writeText(sources.code().listed())
            // An overlay has only resources.
            if (sources.sources.isEmpty()) return@run
            // The order is a part of the program: javac numbers what it makes itself. So first the sources, then what is generated, each by its path.
            val java = sources.sources + generated.get().asFile.sorted().map { it.second }
            val taken = sources.libraries.map { library -> libraries.singleOrNull { it.name.matches(Regex("${Regex.escape(library)}-[0-9].*[.]jar")) } ?: throw GradleException("the bundle apps of gradle/libs.versions.toml has no library $library") }
            val classes = work.resolve("classes").fresh()
            val hidden = platform.get().asFile.resolve("hidden-api.jar")
            programs.java("javac", "-J-Xmx1g", "-J-XX:ActiveProcessorCount=2", "-J-XX:+UseSerialGC", "--system", platform.get().asFile.resolve("system"), "-XDstringConcat=inline", "-source", "17", "-target", "17",
                "-encoding", "UTF-8", "-proc:none", "-implicit:none", "-g", "-Xlint:-options", "-classpath", (listOf(hidden, android.android) + taken).joinToString(":"), "-sourcepath", work.resolve("empty").fresh(), "-d", classes, words(work, "sources", java) { "\"$it\"" })
            val dex = work.resolve("dex").fresh()
            programs.java("java", "-Xmx1500m", "-XX:ActiveProcessorCount=2", "-XX:+UseSerialGC", "-cp", android.d8, "com.android.tools.r8.D8", "--release", "--min-api", "34", "--lib", android.android, "--classpath", hidden,
                "--output", dex, words(work, "classes", classes.sorted().map { it.second } + taken))
            if (dex.list().orEmpty().toList() != listOf("classes.dex")) throw GradleException("d8 made ${dex.list().orEmpty().sorted().joinToString(", ")}, and a package has one classes.dex")
            dex.resolve("classes.dex").copyTo(out.resolve("classes.dex"))
        } catch (failure: GradleException) {
            throw GradleException("$name: ${failure.message}", failure)
        } finally {
            work.erase()
        }
        Unit
    }

    companion object { const val LIST = "code.tsv" }

    /** More files than a command line takes. d8 reads a line as it is, and javac needs quotes around one with a space. */
    private fun words(scratch: File, name: String, files: List<File>, line: (File) -> String = File::getPath) =
        "@" + scratch.resolve("$name.txt").apply { writeText(files.joinToString("") { line(it) + "\n" }) }
}

/** A list of files with their digests, as [AppTree.code] gives it, and the same out of its text. */
internal fun Map<String, String>.listed() = entries.joinToString("") { (file, sha) -> "$file\t$sha\n" }
internal fun File.listedFiles(): Map<String, String> = readLines().associate { line -> line.split('\t').let { it[0] to it[1] } }
