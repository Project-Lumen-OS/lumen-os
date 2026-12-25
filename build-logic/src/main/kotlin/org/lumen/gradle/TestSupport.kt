// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.io.Serializable
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.jar.JarOutputStream
import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.transform.InputArtifact
import org.gradle.api.artifacts.transform.TransformAction
import org.gradle.api.artifacts.transform.TransformOutputs
import org.gradle.api.artifacts.transform.TransformParameters
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult
import org.gradle.process.CommandLineArgumentProvider
import org.gradle.work.DisableCachingByDefault

/** `-Dkey=<absolute path>`: the file's content and relative path are the test's input, never its absolute path. */
abstract class FileArg : CommandLineArgumentProvider {
    @get:Input
    abstract val key: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val files: ConfigurableFileCollection

    override fun asArguments(): Iterable<String> = listOf("-D${key.get()}=${files.singleFile.absolutePath}")
}

/**
 * `-Dkey=<the gsi tree>` for a test that reads files of the tree (an old harness's args[0] = "$G"): the tree's path is
 * not an input (the result stays cacheable across checkouts), the files the module names are, by content.
 */
abstract class TreeArg : CommandLineArgumentProvider {
    @get:Input
    abstract val key: Property<String>

    @get:Internal
    abstract val tree: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val reads: ConfigurableFileCollection

    override fun asArguments(): Iterable<String> = listOf("-D${key.get()}=${tree.get()}")
}

/**
 * `-Djava.io.tmpdir=$TMPDIR` for a test JVM when TMPDIR is set (none when it is not). Java ignores TMPDIR, so without
 * it the temporary files of the tests (Files.createTempDirectory, File.createTempFile) go to the host's /tmp, which is
 * a small RAM disk on some hosts. The folder is never an input: the results stay up to date across folders.
 */
abstract class TmpDirArg : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> = tmpDirArgs()
}

/** The `-Djava.io.tmpdir` argument of TMPDIR, or nothing when TMPDIR is not set. */
fun tmpDirArgs(): List<String> = System.getenv("TMPDIR")?.takeIf { it.isNotEmpty() }
    ?.let { listOf("-Djava.io.tmpdir=$it") } ?: emptyList()

/**
 * testClasspath: the test runtime classpath of a module, one path per line (main and test classes compiled), for the
 * tools that run tests outside Gradle (tools/gradle/assert_parity.py --run).
 */
abstract class WriteClasspath : DefaultTask() {
    @get:Classpath
    abstract val classpath: ConfigurableFileCollection

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun write() {
        output.get().asFile.writeText(classpath.files.joinToString("") { it.absolutePath + "\n" })
    }
}

/**
 * The old harnesses' report lines for the kits that read them (the runner of the suites takes a suite's last line, the
 * mutators the FAIL lines): `FAIL Class.method: message` per failed test, then one line per test task,
 * `ok   :module:test 52 tests` or `FAIL :module:test 1 of 52 tests failed`.
 * A class that was started and ran no test at all is an error: JUnit calls it a good one, and nothing else would say it.
 */
class FailLines(private val task: String) : TestListener, Serializable {
    private val empty = mutableListOf<String>()

    override fun beforeSuite(suite: TestDescriptor) {}

    override fun afterSuite(suite: TestDescriptor, r: TestResult) {
        if (suite.parent != null) return
        if (empty.isNotEmpty()) throw GradleException("FAIL $task no test ran in ${empty.joinToString(", ")}")
        val n = r.testCount
        val bad = r.failedTestCount
        println(if (bad == 0L) "ok   $task $n tests" else "FAIL $task $bad of $n tests failed")
    }

    override fun beforeTest(test: TestDescriptor) {}

    override fun afterTest(test: TestDescriptor, r: TestResult) {
        // no test of a class: the class itself, as a leaf. A test with parameters stands under its class with a group between them.
        if (generateSequence(test.parent) { it.parent }.none { it.className != null }) empty += test.name
        if (r.resultType != TestResult.ResultType.FAILURE) return
        val e = r.exception
        val why = if (e == null) "" else e.message.toString().split("\n", limit = 2)[0]
        val cls = test.className?.replaceFirst(Regex("^.*\\."), "")?.plus(".") ?: ""
        println("FAIL $cls${test.name}: $why")
    }

    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * The classes.jar of an Android library (.aar) for a plain JVM classpath: Robolectric's androidx.test parts are
 * published as AARs, and without the Android Gradle Plugin nothing else unpacks them.
 */
@DisableCachingByDefault(because = "an unzip is cheaper than a cache lookup")
abstract class AarClasses : TransformAction<TransformParameters.None> {
    @get:InputArtifact
    abstract val inputArtifact: Provider<FileSystemLocation>

    override fun transform(outputs: TransformOutputs) {
        val aar: File = inputArtifact.get().asFile
        val jar = outputs.file(aar.name.removeSuffix(".aar") + ".jar")
        ZipFile(aar).use { z ->
            val e = z.getEntry("classes.jar")
            if (e == null) {
                JarOutputStream(Files.newOutputStream(jar.toPath())).close()
                return
            }
            z.getInputStream(e).use { Files.copy(it, jar.toPath(), StandardCopyOption.REPLACE_EXISTING) }
        }
    }
}
