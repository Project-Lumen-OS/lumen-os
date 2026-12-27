// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import info.solidsoft.gradle.pitest.PitestPluginExtension
import info.solidsoft.gradle.pitest.PitestTask
import java.io.File
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.testing.Test

/**
 * lumen.pitest: mutation testing of a module's main classes by its JUnit 5 tests (PIT, docs/TESTING.md). The
 * module names its target classes (`pitest { targetClasses = setOf("org.lumen.signal.*") }`); everything else is the
 * same for every module: no class that calls Android ([AndroidUsers]), PIT's default mutators, XML + HTML reports in build/.../reports/pitest, line coverage, no
 * timestamped folders, and the test JVM's -D files (lumen.fileProperty, lumen.readsTree) given to PIT's test JVMs too.
 * Run: ./gradlew :<module>:pitest (not part of check: a mutation run takes minutes). `pitCheck` reads the report
 * ([MutantReport]): a survivor must be killed or proven equivalent in the module's test/pit-equivalents.tsv
 * (./gradlew mutants asks it of every module, -Pshard=1/3 of a third of them, as the rows of thorough.yml do).
 */
class PitestPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply(HostTestPlugin::class.java)
        p.pluginManager.apply("info.solidsoft.pitest")
        val libs = HostTestPlugin.catalog(p)
        val pit = p.extensions.getByType(PitestPluginExtension::class.java)
        pit.pitestVersion.set(HostTestPlugin.version(libs, "pitest"))
        pit.junit5PluginVersion.set(HostTestPlugin.version(libs, "pitest-junit5"))
        pit.outputFormats.set(setOf("XML", "HTML"))
        pit.timestampedReports.set(false)
        pit.exportLineCoverage.set(true)
        // one module at a time, and it takes half of the workers of the build, or all of them where only mutants are asked
        val workers = p.gradle.startParameter.maxWorkerCount // read here: a provider that asks the project keeps it, and no configuration cache can write that down
        pit.threads.set(p.providers.gradleProperty("shard").map { workers }.orElse(maxOf(1, workers / 2)))
        val alone = HostRoom.forMutants(p)
        pit.verbose.set(false)
        // a set that nobody gave has no value, and what is added to it below would be lost with it
        pit.excludedClasses.convention(emptySet())
        // explicit heaps for PIT's own JVMs (without one a JVM takes a quarter of the memory it sees, 8 GiB under a
        // 32 GiB job cap): the test JVMs run the module's tests like the test task's 512 MB workers
        pit.mainProcessJvmArgs.add("-Xmx1g")
        pit.jvmArgs.add("-Xmx1g")
        // PIT's own JVMs keep their temporary files under TMPDIR too, like the test JVMs (TmpDirArg)
        pit.mainProcessJvmArgs.addAll(p.provider { tmpDirArgs() })
        // the -D files of the test task (lumen.fileProperty, lumen.readsTree) and its java.io.tmpdir (TmpDirArg) for
        // PIT's test JVMs too, through the extension (the plugin sets the task's own child JVM arguments from it), and
        // what makes them as inputs
        pit.jvmArgs.addAll(p.provider {
            test(p).jvmArgumentProviders.filter { it is FileArg || it is TreeArg || it is TmpDirArg }
                .flatMap { it.asArguments() }
        })
        p.tasks.withType(PitestTask::class.java).configureEach {
            usesService(alone)
            notCompatibleWithConfigurationCache("the plugin of PIT keeps the project in its task")
            for (c in test(p).jvmArgumentProviders) {
                when (c) {
                    is FileArg -> inputs.files(c.files).withPathSensitivity(PathSensitivity.RELATIVE)
                    is TreeArg -> inputs.files(c.reads).withPathSensitivity(PathSensitivity.RELATIVE)
                }
            }
        }
        val main = p.extensions.getByType(SourceSetContainer::class.java).getByName(SourceSet.MAIN_SOURCE_SET_NAME)
        val stubs = p.file("stubs")
        val users = main.output.classesDirs.elements.map { folders ->
            AndroidUsers.of(folders.map { it.asFile }, stubs.walkTopDown().filter { it.isFile }.map { it.relativeTo(stubs).invariantSeparatorsPath.removeSuffix(".java") }.toSet())
        }
        // Without a word of the module PIT asks every class of the targets whether it is a test, and one that calls Android cannot even be looked at.
        val tests = p.extensions.getByType(SourceSetContainer::class.java).getByName(SourceSet.TEST_SOURCE_SET_NAME).output.classesDirs.elements
        p.tasks.named("pitest", PitestTask::class.java).configure {
            excludedClasses.addAll(users)
            if (!pit.targetTests.isPresent) targetTests.set(tests.zip(pit.targetClasses) { folders, targets -> AndroidUsers.classes(folders.map { it.asFile }, targets) })
        }
        val eq = File(p.projectDir, "pit-equivalents.tsv")
        p.tasks.register("pitCheck", MutantCheck::class.java) {
            group = "verification"
            description = "every PIT survivor killed or proven equivalent (test/pit-equivalents.tsv; without that file none may be left)"
            dependsOn("pitest")
            mutations.set(p.layout.buildDirectory.file("reports/pitest/mutations.xml"))
            if (eq.isFile) equivalents.set(eq)
            report.set(p.layout.buildDirectory.file("reports/pit.txt"))
        }
    }

    private fun test(p: Project): Test = p.tasks.named("test", Test::class.java).get()
}

/** The classes that name Android in their code. PIT runs the plain tests, and those never come to such a class. One that calls only what the module has a stand-in for is asked as well. */
internal object AndroidUsers {
    private val name = Regex("android/\\w+(?:/\\w+)*")

    /** The classes below [folders] whose names fit one of [globs]. */
    fun classes(folders: List<File>, globs: Set<String>): Set<String> {
        val forms = globs.map { glob -> Regex(glob.split('*').joinToString(".*") { Regex.escape(it) }) }
        return folders.flatMap { folder -> folder.walkTopDown().filter { it.extension == "class" }.map { it.relativeTo(folder).invariantSeparatorsPath.removeSuffix(".class").replace('/', '.') } }
            .filter { name -> forms.any { it.matches(name) } }.toSet()
    }

    /** Of the compiled classes below [folders], as PIT takes them: each with those inside of it. */
    fun of(folders: List<File>, stubs: Set<String>): Set<String> = folders.flatMap { folder ->
        folder.walkTopDown().filter { it.extension == "class" }.filter { file -> name.findAll(file.readText(Charsets.ISO_8859_1)).any { it.value !in stubs } }
            .map { it.relativeTo(folder).invariantSeparatorsPath.removeSuffix(".class").substringBefore('$').replace('/', '.') }
    }.toSortedSet().flatMap { listOf(it, "$it$*") }.toSet()
}
