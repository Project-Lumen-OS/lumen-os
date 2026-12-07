// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.ApplicationPlugin
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

/**
 * lumen.kotlin-cli: the Kotlin command line of our own tools (tools/kt, docs/repo/KOTLIN.md), the home of the Python
 * tools phase 9 ports that shell scripts and CI call (build tooling becomes tasks of this plugin build instead).
 *  - Kotlin of the Gradle's embedded version (the compiler build-logic already uses), JVM 17 bytecode, warnings are
 *    errors; an application (`./gradlew :kt:installDist`, launcher tools/kt/kt);
 *  - JUnit 5 + Truth under src/test/kotlin, one `FAIL Class.method: message` line per failed test (as lumen.host-test),
 *    part of check and of the host-test lane (./gradlew hostTests);
 *  - outputs in build/gradle/<project> of the tree, or -Plumen.out=DIR, never in a source folder.
 */
class KotlinCliPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply("org.jetbrains.kotlin.jvm")
        p.pluginManager.apply(ApplicationPlugin::class.java)

        val out = p.providers.gradleProperty("lumen.out").orNull
        val base = if (out != null) File(out) else File(p.rootDir, "build/gradle")
        p.layout.buildDirectory.set(File(base, p.name))

        p.extensions.getByType(JavaPluginExtension::class.java).apply {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
        p.tasks.withType(KotlinCompile::class.java).configureEach {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
                allWarningsAsErrors.set(true)
            }
        }

        val libs = HostTestPlugin.catalog(p)
        val d = p.dependencies
        d.add("testImplementation", d.platform(HostTestPlugin.coords(libs, "junit-bom")))
        d.add("testImplementation", "org.junit.jupiter:junit-jupiter")
        d.add("testImplementation", HostTestPlugin.coords(libs, "truth"))
        d.add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
        p.tasks.withType(Test::class.java).configureEach { HostTestPlugin.junit(this) }
        // the host-test lane of the root build (./gradlew hostTests, PipelinePlugin)
        p.rootProject.tasks.matching { it.name == "hostTests" }.configureEach { dependsOn(p.tasks.named("check")) }
        HostTestPlugin.testInputs(p)
    }
}
