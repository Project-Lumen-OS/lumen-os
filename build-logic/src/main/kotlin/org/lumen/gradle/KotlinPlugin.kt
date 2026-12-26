// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.ApplicationPlugin
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

/**
 * lumen.kotlin: a project in Kotlin of the root build, one for each purpose, such as tools/models.
 *  - Kotlin of the Gradle's embedded version (the compiler build-logic already uses), JVM 21 bytecode, warnings are errors;
 *  - JUnit 5 + Truth under src/test/kotlin, one `FAIL Class.method: message` line per failed test (as lumen.host-test),
 *    part of check and of the host-test lane (./gradlew hostTests);
 *  - outputs in the folder of the project below [outputs], never in a source folder.
 */
class KotlinPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply("org.jetbrains.kotlin.jvm")
        p.layout.buildDirectory.set(p.outputs().resolve(p.name))

        p.extensions.getByType(JavaPluginExtension::class.java).apply {
            sourceCompatibility = JavaVersion.VERSION_21
            targetCompatibility = JavaVersion.VERSION_21
        }
        p.tasks.withType(KotlinCompile::class.java).configureEach {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_21)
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
        // one of the two lanes of ./gradlew hostTests (PipelinePlugin)
        p.rootProject.tasks.matching { it.name == "moduleTests" }.configureEach { dependsOn(p.tasks.named("check")) }
    }
}

/** lumen.kotlin-cli: such a project that is a program too, for what shell scripts and CI call (`./gradlew :kt:installDist`, launcher tools/kt/kt). What only the build calls is a task. */
class KotlinCliPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply(KotlinPlugin::class.java)
        p.pluginManager.apply(ApplicationPlugin::class.java)
    }
}
