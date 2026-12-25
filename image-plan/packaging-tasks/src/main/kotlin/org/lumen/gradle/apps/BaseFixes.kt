// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/**
 * The classes of three packages of the base with the fixes of `tools/base_patch`, which holds what it reads and what comes out to the SHA-256 of its `patches.tsv`. The same packages and tools
 * give the same bytes on every computer. No key is needed: the package that the layer makes with them is unsigned. Nothing is left if one of them is another one.
 */
@CacheableTask
abstract class BaseFixes : DefaultTask() {
    @get:Inject protected abstract val processes: ExecOperations

    /** The packages as the base has them, by their paths in it. */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val packages: DirectoryProperty

    /** The program, its tables and the sources of the fixes. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val programs: ConfigurableFileCollection
    @get:Internal abstract val program: RegularFileProperty

    /** What the fixes are compiled against. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val headers: RegularFileProperty

    /** The two libraries that put classes into a package. The program asks for them by these names and compares each with its `tools.tsv`. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) abstract val libraries: ConfigurableFileCollection
    @get:Internal abstract val names: MapProperty<String, String>
    @get:Internal abstract val sdk: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val lock: RegularFileProperty
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun build() {
        val out = destination.get().asFile.fresh()
        SdkFiles(sdk.get().asFile).require(lock.get().asFile)
        // The store of the inputs has a file under its SHA-256. The program finds the libraries under these names and fetches nothing, and d8 takes only what is called a jar.
        val store = temporaryDir.resolve("tools").fresh()
        val jars = names.get().mapValues { File(it.value) } + ("framework-headers.jar" to headers.get().asFile)
        for ((name, file) in jars) Files.createSymbolicLink(store.resolve(name).toPath(), file.toPath())
        val scratch = temporaryDir.resolve("scratch").fresh()
        val said = ByteArrayOutputStream()
        val ended = processes.exec {
            it.commandLine("python3", "-B", program.get().asFile, "files", packages.get().asFile, out)
            it.environment(mapOf("JAVA_HOME" to System.getProperty("java.home"), "BUILD_TOOLS" to "${sdk.get().asFile.resolve("build-tools/36.0.0")}", "HEADERS_JAR" to "${store.resolve("framework-headers.jar")}",
                "BASE_PATCH_CACHE" to "$store", "TMPDIR" to "$scratch"))
            it.standardOutput = said
            it.errorOutput = said
            it.isIgnoreExitValue = true
        }
        val text = said.toString(Charsets.UTF_8).trim()
        store.erase()
        scratch.erase()
        if (ended.exitValue != 0) {
            out.erase()
            throw GradleException("The packages of the base cannot be repaired:\n$text")
        }
        logger.info(text)
        for ((name, file) in out.sorted()) logger.lifecycle("BASE FIXES ${sha256(file)} $name")
    }
}
