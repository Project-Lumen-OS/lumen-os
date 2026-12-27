// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.attributes.Attribute
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.gradle.process.CommandLineArgumentProvider

/**
 * lumen.host-test: one module's host tests (docs/TESTING.md).
 *  - the project folder is the module's test/ folder; JUnit 5 tests live in test/java (package folders);
 *  - `main` has the module with everything that its module.conf or its recipe names ([LumenExtension]), compiled as a whole against the classes of Android 14, so Gradle knows every class and compiles again only what
 *    a change touches. The tests in test/java run without Android: a rule that calls it is red there and belongs to test/robolectric. Stand-ins for a few classes of Android lie in test/stubs;
 *  - R, with the names of the resources and no resource behind them ([ResourceNames]);
 *  - JUnit 5 (Jupiter) + Truth, no other assertion library;
 *  - outputs in the folder of the module below [outputs], never in a source folder;
 *  - a failed test prints one `FAIL Class.method: message` line ([FailLines]).
 */
class HostTestPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply(JavaPlugin::class.java)
        p.layout.buildDirectory.set(p.outputs().resolve(p.name))
        val names = p.tasks.register(ResourceNames.TASK, ResourceNames::class.java) {
            description = "the R classes that the sources name, with every name of the res folders"
            sources.from(p.fileTree(p.projectDir) { include("**/*.java"); exclude("*/stubs/**") })
            output.set(p.layout.buildDirectory.dir("generated/resourceNames"))
        }

        val ss = p.extensions.getByType(SourceSetContainer::class.java)
        val main = ss.getByName(SourceSet.MAIN_SOURCE_SET_NAME)
        main.java.setSrcDirs(listOf(names.flatMap { it.output }))
        main.resources.setSrcDirs(emptyList<Any>())
        val test = ss.getByName(SourceSet.TEST_SOURCE_SET_NAME)
        test.java.setSrcDirs(listOf("java", "stubs"))
        test.resources.setSrcDirs(emptyList<Any>())

        val libs = catalog(p)
        val d = p.dependencies
        val android = p.configurations.create(ANDROID) {
            isCanBeConsumed = false
            isTransitive = false
        }
        d.add(ANDROID, coords(libs, "android-all-34"))
        main.compileClasspath += android
        test.compileClasspath += android
        d.add("testImplementation", d.platform(coords(libs, "junit-bom")))
        d.add("testImplementation", "org.junit.jupiter:junit-jupiter")
        d.add("testImplementation", coords(libs, "truth"))
        d.add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")

        p.tasks.withType(JavaCompile::class.java).configureEach {
            options.encoding = "UTF-8"
            options.isWarnings = false
            options.compilerArgs.addAll(listOf("-proc:none", "-nowarn"))
        }
        p.tasks.withType(Test::class.java).configureEach { junit(this) }
        val lumen = p.extensions.create("lumen", LumenExtension::class.java, p)
        p.afterEvaluate { lumen.own() }
    }

    companion object {
        /** The configuration with the classes of Android 14 that every module is compiled against: Robolectric's android-all, not instrumented. One file of Maven Central stands for the SDK. */
        const val ANDROID = "androidAll"

        /** JUnit Platform, one FAIL line per failed test, a summary line per test task. */
        fun junit(t: Test) {
            t.useJUnitPlatform()
            t.jvmArgumentProviders.add(t.project.objects.newInstance(TmpDirArg::class.java))
            // a test that hangs ends. The longest takes some seconds; Robolectric's have a limit of their own (Hangs in lumen-testkit)
            t.systemProperty("junit.jupiter.execution.timeout.default", "5 m")
            t.testLogging.setEvents(setOf(TestLogEvent.FAILED))
            t.testLogging.exceptionFormat = TestExceptionFormat.SHORT
            t.testLogging.showStackTraces = false
            t.addTestListener(FailLines(t.path))
        }

        fun catalog(p: Project): VersionCatalog = p.extensions.getByType(VersionCatalogsExtension::class.java).named("libs")

        /** group:name:version of a catalog library. */
        fun coords(libs: VersionCatalog, alias: String): String {
            val m = libs.findLibrary(alias)
                .orElseThrow { IllegalStateException("gradle/libs.versions.toml has no library $alias") }.get()
            val v = m.versionConstraint.requiredVersion
            return m.module.group + ":" + m.module.name + (if (v.isEmpty()) "" else ":$v")
        }

        /** The version of a catalog entry. */
        fun version(libs: VersionCatalog, alias: String): String = libs.findVersion(alias)
            .orElseThrow { IllegalStateException("gradle/libs.versions.toml has no version $alias") }.requiredVersion
    }
}

/**
 * lumen.robolectric: Android classes of a module tested on the host, no device or emulator (docs/TESTING.md).
 *  - source set `robolectricTest` in test/robolectric: JUnit 4 tests run by Robolectric's runner on the JUnit Platform
 *    (vintage engine), Truth for the checks, Android 14 from the same android-all jar, which Robolectric takes from
 *    Gradle's cache (robolectric.offline: it never downloads by itself);
 *  - task `robolectricTest`, part of check. PIT never runs these (PIT mutates the plain classes only).
 */
class RobolectricPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply(HostTestPlugin::class.java)
        val libs = HostTestPlugin.catalog(p)
        val ss = p.extensions.getByType(SourceSetContainer::class.java)
        val main = ss.getByName(SourceSet.MAIN_SOURCE_SET_NAME)

        val rt = ss.create("robolectricTest") {
            val testkit = File(p.rootDir, "apps/core/lumen-testkit/robolectric")
            // without tests of its own a module must not have those classes alone: Gradle asks for a test in them
            java.setSrcDirs(if (p.file("robolectric").isDirectory) listOf(p.file("robolectric"), testkit) else emptyList<Any>())
            // for every test: its Android (Robolectric leaves out a class whose Android it does not have, and a class that names none asks for
            // the newest) and the threads of the app, which wait for the test; and the end of a test that hangs
            resources.setSrcDirs(listOf(testkit))
            resources.include("robolectric.properties", "META-INF/services/*")
        }
        // the libraries that the module names
        p.configurations.named(rt.implementationConfigurationName).configure { extendsFrom(p.configurations.getByName(main.implementationConfigurationName)) }
        val d = p.dependencies
        val androidAll = p.configurations.create("robolectricAndroidAll") {
            isCanBeConsumed = false
            isTransitive = false
        }
        d.add(androidAll.name, HostTestPlugin.coords(libs, "robolectric-android-34"))
        // The classes and the android-all jar go straight onto the classpaths: the configurations below only take
        // jars (AARs unpacked), a folder dependency there would be dropped. The classes compile against the plain jar of the same Android (the
        // instrumented one implements Robolectric's own interfaces in every class, so a subclass of a framework class would not compile).
        val plain = p.configurations.getByName(HostTestPlugin.ANDROID)
        rt.compileClasspath = p.files(main.output, plain, rt.compileClasspath)
        // JUnit's discovery loads the test classes outside Robolectric's sandbox: the plain jar at the end of the
        // classpath lets them load (the sandbox takes every android.* class from the instrumented jar)
        rt.runtimeClasspath = p.files(rt.output, main.output, rt.runtimeClasspath, plain)
        d.add(rt.implementationConfigurationName, d.platform(HostTestPlugin.coords(libs, "junit-bom")))
        d.add(rt.implementationConfigurationName, HostTestPlugin.coords(libs, "junit4"))
        d.add(rt.implementationConfigurationName, HostTestPlugin.coords(libs, "robolectric"))
        d.add(rt.implementationConfigurationName, HostTestPlugin.coords(libs, "truth"))
        d.add(rt.implementationConfigurationName, "org.junit.platform:junit-platform-launcher")
        d.add(rt.runtimeOnlyConfigurationName, "org.junit.vintage:junit-vintage-engine")

        // androidx.test comes as .aar: its classes.jar on the classpaths
        val type = Attribute.of("artifactType", String::class.java)
        d.registerTransform(AarClasses::class.java) {
            from.attribute(type, "aar")
            to.attribute(type, "jar")
        }
        for (c in listOf(rt.compileClasspathConfigurationName, rt.runtimeClasspathConfigurationName)) {
            p.configurations.named(c).configure { attributes.attribute(type, "jar") }
        }

        val task = p.tasks.register("robolectricTest", Test::class.java) {
            group = "verification"
            description = "Robolectric tests of the module's Android classes (test/robolectric)"
            testClassesDirs = rt.output.classesDirs
            classpath = rt.runtimeClasspath
            // One process goes through its classes one after the other. A module with many of them would keep everybody waiting, and the start of a process costs as much as some classes.
            maxParallelForks = (p.fileTree("robolectric") { include("**/*Test.java") }.count() / CLASSES).coerceIn(1, maxOf(1, p.gradle.startParameter.maxWorkerCount / 2))
            systemProperty("robolectric.offline", "true")
            systemProperty("robolectric.enabledSdks", "34")
            val dir = p.objects.newInstance(AndroidAllDir::class.java)
            dir.jars.from(androidAll)
            jvmArgumentProviders.add(dir)
            shouldRunAfter(p.tasks.named("test"))
        }
        p.tasks.named("check").configure { dependsOn(task) }
    }

    private companion object {
        /** For so many test classes a module gets one more process. */
        const val CLASSES = 10
    }

    /** robolectric.dependency.dir: the folder of the resolved android-all jar (input: the jar, by content). */
    abstract class AndroidAllDir : CommandLineArgumentProvider {
        @get:Classpath
        abstract val jars: ConfigurableFileCollection

        override fun asArguments(): Iterable<String> =
            listOf("-Drobolectric.dependency.dir=" + jars.singleFile.parentFile.absolutePath)
    }
}
