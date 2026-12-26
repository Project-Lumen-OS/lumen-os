// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

/**
 * lumen.shell-test: the tests of the scripts that run on a projector and of our C programs (docs/TESTING.md). The project folder is the folder `test` beside
 * them, the tests are JUnit 5 in Kotlin in its folder `kotlin`, over :shell-testkit. The build script names what they open:
 *
 *     plugins { id("lumen.shell-test") }
 *     scripts.reads("platform/image", "devices/_image")
 */
class ShellTestPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply(KotlinPlugin::class.java)
        val sets = p.extensions.getByType(SourceSetContainer::class.java)
        sets.getByName(SourceSet.MAIN_SOURCE_SET_NAME).java.setSrcDirs(emptyList<Any>())
        sets.getByName(SourceSet.TEST_SOURCE_SET_NAME).java.setSrcDirs(listOf("kotlin"))
        p.dependencies.add("testImplementation", p.dependencies.project(mapOf("path" to ":shell-testkit")))
        val tree = p.objects.newInstance(TreeArg::class.java)
        tree.key.set("lumen.tree")
        tree.tree.set(p.rootDir.path)
        p.extensions.create("scripts", Scripts::class.java, p.rootDir, tree)
        // for the planted faults of :shell-testkit, which runs the tests of all these projects
        p.configurations.create("shellTests") {
            isCanBeResolved = false
            extendsFrom(p.configurations.getByName("testImplementation"), p.configurations.getByName("testRuntimeOnly"))
            outgoing.artifact(p.tasks.named("compileTestKotlin", KotlinCompile::class.java).flatMap { it.destinationDirectory })
        }
        val workers = p.gradle.startParameter.maxWorkerCount
        val room = HostRoom.of(p)
        val shell = Computer.program("mksh")?.path
        p.tasks.withType(Test::class.java).configureEach {
            jvmArgumentProviders.add(tree)
            // The tests wait for the programs that they start, so some of them run beside each other.
            systemProperty("junit.jupiter.execution.parallel.enabled", "true")
            systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
            systemProperty("junit.jupiter.execution.parallel.config.strategy", "fixed")
            jvmArgumentProviders.add { listOf("-Djunit.jupiter.execution.parallel.config.fixed.parallelism=${(workers / 2).coerceIn(1, 8)}") }
            // the shell, awk, sed and the compiler of this computer have their part in the answer
            inputs.property("shell", shell).optional(true)
            doFirst { println("the scripts run with ${shell ?: "sh, because this computer has no mksh, the shell of Android"}") }
            @Suppress("UNCHECKED_CAST") inputs.property("computer", p.rootProject.extensions.extraProperties["computer"] as Provider<String>).optional(true)
            systemProperty("lumen.complete", p.providers.gradleProperty("testsComplete").getOrElse("false"))
            environment("LANG", "C.UTF-8")
            usesService(room)
        }
    }
}

/** The `scripts` block of [ShellTestPlugin]. */
abstract class Scripts @javax.inject.Inject constructor(private val root: File, private val tree: TreeArg) {
    /** The same by their names, see [Affected]. */
    internal val named = sortedSetOf<String>()

    /** The files and folders of the tree that the tests open. A test that opens another one fails. */
    fun reads(vararg places: String) {
        named += places
        tree.reads.from(places.map(root::resolve))
    }
}
