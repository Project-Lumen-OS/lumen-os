// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import info.solidsoft.gradle.pitest.PitestPluginExtension
import info.solidsoft.gradle.pitest.PitestTask
import java.io.File
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.attributes.Attribute
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.gradle.process.CommandLineArgumentProvider

/**
 * lumen.host-test: one module's host tests (docs/TESTING.md).
 *  - the project folder is the module's test/ folder; JUnit 5 tests live in test/java (package folders), the classes
 *    under test are picked from the module's src/ (and the shared modules it compiles with) by the module's build
 *    script, the same files and classpath its old run.sh compiled;
 *  - JUnit 5 (Jupiter) + Truth, no other assertion library;
 *  - outputs in build/gradle/<module> of the tree, or -Plumen.out=DIR (a scratch tree's run.sh), never in a source
 *    folder: the release gates hash apps/ and must never see a Gradle file;
 *  - a failed test prints one `FAIL Class.method: message` line, as the old harnesses did.
 */
class HostTestPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply(JavaPlugin::class.java)
        p.extensions.create("lumen", LumenExtension::class.java, p)

        val out = p.providers.gradleProperty("lumen.out").orNull
        val base = if (out != null) File(out) else File(p.rootDir, "build/gradle")
        p.layout.buildDirectory.set(File(base, p.name))

        val ss = p.extensions.getByType(SourceSetContainer::class.java)
        val main = ss.getByName(SourceSet.MAIN_SOURCE_SET_NAME)
        main.java.setSrcDirs(emptyList<Any>())
        main.resources.setSrcDirs(emptyList<Any>())
        val test = ss.getByName(SourceSet.TEST_SOURCE_SET_NAME)
        test.java.setSrcDirs(listOf("java"))
        test.resources.setSrcDirs(emptyList<Any>())

        val libs = catalog(p)
        val d = p.dependencies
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
        // one of the two lanes of ./gradlew hostTests (PipelinePlugin)
        p.rootProject.tasks.matching { it.name == "moduleTests" }.configureEach { dependsOn(p.tasks.named("check")) }
        testInputs(p)
    }

    companion object {
        /**
         * ./gradlew -q testInputs: every input file and folder of the project's tasks that declare outputs (the test
         * and PIT tasks, a script check with an output folder), one line each (project folder, path). The build cache
         * and the up-to-date check serve such a task by these inputs only, so a process working in the project folder
         * (a test JVM, a script check) must open no other file of the tree: kt suite-cache trace-check --gradle holds
         * a trace of them against this list.
         */
        fun testInputs(p: Project) {
            p.tasks.register("testInputs") {
                group = "help"
                description = "prints the input files of the project's test and PIT tasks (kt suite-cache trace-check --gradle)"
                notCompatibleWithConfigurationCache("reads the inputs of the other tasks of the project")
                // PIT's inputs map the compiled classes: they exist only after the compile tasks
                dependsOn(p.tasks.matching { it.name == "classes" || it.name.endsWith("Classes") })
                doLast {
                    val seen = sortedSetOf<String>()
                    val tasks = p.tasks.toList().filter { it.name != "testInputs" && it.outputs.hasOutput }
                    for (t in tasks) t.inputs.files.files.forEach { seen.add(it.path) }
                    for (f in seen) println(p.projectDir.path + "\t" + f)
                }
            }
        }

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
 * The `lumen` block of a module's test/build.gradle.kts: where the module and the tree are, the file checks (python,
 * shell) that stay scripts, the files a test JVM reads.
 */
open class LumenExtension(private val project: Project) {
    /** The gsi tree (the root of the test build). */
    val gsi: File get() = project.rootDir

    /**
     * How many mutants the tests of this module may leave, for a module that has no proof of each (test/pit-equivalents.tsv).
     * It is what they leave today, so the number only goes down.
     */
    val mutantsLeft: Property<Int> = project.objects.property(Int::class.java)

    /** The module folder: the parent of the test/ project folder (apps/core/lumen-signal). */
    val moduleDir: File get() = project.projectDir.parentFile

    /**
     * Another module by name (lumen-ui), for the shared files a module's tests compile with: apps/core/NAME, else the
     * vendor layer's vendors/<vendor>/modules/NAME (the places where a recipe looks for a module).
     */
    fun core(name: String): File {
        val own = File(gsi, "apps/core/$name")
        if (own.isDirectory) return own
        return File(gsi, "vendors").listFiles()?.sortedBy { it.name }?.map { File(it, "modules/$name") }
            ?.firstOrNull { it.isDirectory } ?: own
    }

    /**
     * A check that stays a script (a python file check, a shell test): runs from the gsi tree with every line of its
     * output shown, part of `check`; red when it exits non-zero.
     */
    fun script(name: String, vararg commandLine: Any): TaskProvider<Exec> {
        val t = project.tasks.register(name, Exec::class.java) {
            group = "verification"
            description = "script check: " + commandLine.contentToString()
            workingDir = gsi
            commandLine(*commandLine)
            dependsOn(AppsProgram.tasks(project))
            environment(AppsProgram.VARIABLE, AppsProgram.classPath(project))
        }
        project.tasks.named("check").configure { dependsOn(t) }
        return t
    }

    /**
     * `-Dkey=<file>` for a test JVM, the file an input of the test task by its content and relative path (the test
     * result stays cacheable across checkouts and scratch trees).
     */
    fun fileProperty(test: Test, key: String, file: Any) {
        val arg = project.objects.newInstance(FileArg::class.java)
        arg.key.set(key)
        arg.files.from(file)
        test.jvmArgumentProviders.add(arg)
    }

    /** The same for several JVM keys at once. */
    fun fileProperties(test: Test, files: Map<String, Any>) = files.forEach { (k, f) -> fileProperty(test, k, f) }

    /** The folders of the projector app that belong to no maker: what every such app has, and each part of apps/LumenProjector/parts. */
    val projector: List<File> get() = File(gsi, "apps/LumenProjector").let { app -> listOf(app.resolve("core")) + app.resolve("parts").listFiles { file -> file.isDirectory }!!.sorted() }

    /**
     * `-Dlumen.gsi=<tree>` for tests that read files of the tree (where an old harness took "$G" as args[0]);
     * `reads`: the files and folders it reads, relative to the tree, so a change of them reruns the test and an
     * unchanged tree may come from the build cache. Name every path the test opens.
     */
    fun readsTree(test: Test, vararg reads: String) {
        val arg = project.objects.newInstance(TreeArg::class.java)
        arg.key.set("lumen.gsi")
        arg.tree.set(gsi.absolutePath)
        for (r in reads) arg.reads.from(File(gsi, r))
        test.jvmArgumentProviders.add(arg)
    }

    /**
     * What the packages of the models are made of, by the program that assembles them: MODEL/menu.json, the finished menu of each model, and
     * recipes.tsv, every recipe as it reads for each. A test gets the folder with [fileProperty].
     */
    fun models(): Provider<Directory> {
        val out = project.layout.buildDirectory.dir("models")
        val write = script("models", "sh", "-c",
            "rm -rf \"\$1\" && mkdir -p \"\$1\" && sh tools/apps/app menus \"\$1\" && sh tools/apps/app every-recipe > \"\$1/recipes.tsv\"",
            "models", out.get().asFile.path)
        write.configure {
            inputs.files(project.fileTree(gsi) { include("devices/**", "vendors/**/*.json", "vendors/**/*.toml", "vendors/**/*.tsv", "vendors/**/app/*", "apps/*/app.*") })
                .withPathSensitivity(PathSensitivity.RELATIVE)
            outputs.dir(out)
        }
        return write.map { out.get() }
    }

    /**
     * The finished manifests of the apps, by the program that assembles them: MODEL/APP.xml, and -/APP.xml of an app that is the same for all models. A test gets
     * the folder with [fileProperty].
     */
    fun manifests(): Provider<Directory> {
        val out = project.layout.buildDirectory.dir("manifests")
        val write = script("manifests", "sh", "-c", "rm -rf \"\$1\" && sh tools/apps/app manifests \"\$1\"", "manifests", out.get().asFile.path)
        write.configure {
            inputs.files(project.fileTree(gsi) {
                for (top in listOf("apps", "devices", "vendors")) include(listOf("AndroidManifest.xml", "manifest/*.xml", "*.manifest.xml", "*.manifest.diff", "module.conf", "*.features", "*.toml", "*menu.json", "app/*", "app.*").map { "$top/**/$it" })
                exclude("**/test/**", "**/build/**", "apps/sdk/**", "apps/third_party/**")
            }).withPathSensitivity(PathSensitivity.RELATIVE)
            outputs.dir(out)
        }
        return write.map { out.get() }
    }

    /**
     * The classes under test of source set [set] by their files, for a class that needs many others: javac takes those
     * out of the source folders [sources] by itself, the same files that the app is built from.
     */
    fun classes(set: String, sources: List<File>, vararg files: String) {
        val own = project.extensions.getByType(SourceSetContainer::class.java).getByName(set)
        own.java { srcDirs(sources); include(*files) }
        project.tasks.named(own.compileJavaTaskName, JavaCompile::class.java).configure {
            options.sourcepath = (options.sourcepath ?: project.files()).plus(project.files(sources))
            // When a source changes, Gradle deletes the classes that depend on it and has only the named ones compiled again. Those that javac
            // took by itself would be missing, also for everybody who gets this output from the build cache.
            options.isIncremental = false
        }
    }

    /**
     * Tests with stand-ins of their own for classes of Android, for a module that has other tests too: [folder]/stubs are the stand-ins, [folder]/java the
     * JUnit 5 tests. Source set [name] has the stand-ins and the classes under test out of [sources] by their [files], but for those that a stand-in
     * replaces. The task is [name]Test, a part of check.
     */
    fun stubs(name: String, folder: String, sources: List<File>, vararg files: String): TaskProvider<Test> {
        val sets = project.extensions.getByType(SourceSetContainer::class.java)
        val stubs = project.fileTree("$folder/stubs")
        val own = sets.create(name) {
            java.setSrcDirs(emptyList<Any>())
            resources.setSrcDirs(emptyList<Any>())
        }
        project.tasks.named(own.compileJavaTaskName, JavaCompile::class.java).configure {
            val replaced = stubs.files.map { it.relativeTo(stubs.dir).invariantSeparatorsPath }
            source(stubs)
            for (root in sources) source(project.fileTree(root) { include(*files); exclude(replaced) })
            options.sourcepath = project.files(stubs.dir, sources)
        }
        val tests = sets.create("${name}Test") {
            java.setSrcDirs(listOf("$folder/java"))
            resources.setSrcDirs(emptyList<Any>())
            compileClasspath = project.files(own.output, sets.getByName(SourceSet.TEST_SOURCE_SET_NAME).compileClasspath)
            runtimeClasspath = project.files(output, own.output, project.configurations.getByName("testRuntimeClasspath"))
        }
        val task = project.tasks.register("${name}Test", Test::class.java) {
            group = "verification"
            description = "the tests of $folder over their own stand-ins for Android"
            testClassesDirs = tests.output.classesDirs
            classpath = tests.runtimeClasspath
        }
        project.tasks.named("check").configure { dependsOn(task) }
        return task
    }

    /** The same for the classes that need Android (lumen.robolectric). */
    fun androidClasses(sources: List<File>, vararg files: String) = classes("android", sources, *files)

    /**
     * An R class of package [pkg] with the names of the [res] folders for [androidClasses]. NamedResources of lumen-testkit answers for its
     * ids in a Robolectric test.
     */
    fun resourceNames(pkg: String, vararg res: File) {
        val names = project.tasks.named("resourceNames", ResourceNames::class.java)
        names.configure { packages.add(pkg); folders.from(*res) }
        project.tasks.named("compileAndroidJava", JavaCompile::class.java).configure {
            source(project.files(names).asFileTree)       // also for a class that looks a text up by its name
            options.sourcepath = (options.sourcepath ?: project.files()).plus(project.files(names))
        }
    }
}

/**
 * lumen.pitest: mutation testing of a module's main classes by its JUnit 5 tests (PIT, docs/TESTING.md). The
 * module names its target classes (`pitest { targetClasses = setOf("org.lumen.signal.*") }`); everything else is the
 * same for every module: PIT's default mutators, XML + HTML reports in build/.../reports/pitest, line coverage, no
 * timestamped folders, and the test JVM's -D files (lumen.fileProperty, lumen.readsTree) given to PIT's test JVMs too.
 * Run: ./gradlew :<module>:pitest (not part of check: a mutation run takes minutes). `pitCheck` reads the report with
 * tools/gradle/pit_report.py: a survivor must be killed or proven equivalent in the module's test/pit-equivalents.tsv
 * (./gradlew mutants asks it of every module, -Pshard=1/2 of the first half of them, as the jobs of check.yml do).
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
        pit.threads.set(p.providers.gradleProperty("shard").map { p.gradle.startParameter.maxWorkerCount }.orElse(maxOf(1, p.gradle.startParameter.maxWorkerCount / 2)))
        val alone = HostRoom.forMutants(p)
        pit.verbose.set(false)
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
        // the survivors of the report: killed or proven equivalent (tools/gradle/pit_report.py --check)
        val report = p.layout.buildDirectory.file("reports/pitest/mutations.xml")
        val eq = File(p.projectDir, "pit-equivalents.tsv")
        p.tasks.register("pitCheck", LumenTask::class.java) {
            group = "verification"
            description = "every PIT survivor killed or proven equivalent (test/pit-equivalents.tsv), or no more of them than lumen.mutantsLeft"
            gsi.set(p.rootDir)
            dependsOn("pitest")
            val most = p.extensions.getByType(LumenExtension::class.java).mutantsLeft
            command.set(p.provider {
                val limit = if (eq.isFile) listOf("--equivalents", eq.path, "--check")
                    else listOf("--at-most", "${requireNotNull(most.orNull) { "${p.path} needs test/pit-equivalents.tsv or lumen.mutantsLeft" }}")
                listOf("python3", "-B", "tools/gradle/pit_report.py", report.get().asFile.path, "--survivors") + limit
            })
            output.set(p.layout.buildDirectory.file("reports/pit.txt").get().asFile)
        }
    }

    private fun test(p: Project): Test = p.tasks.named("test", Test::class.java).get()
}

/**
 * lumen.robolectric: Android classes of a module tested on the host, no device or emulator (docs/TESTING.md).
 *  - source set `android`: the module's classes that need the Android SDK, picked by the module's build script
 *    (`sourceSets.android { java { srcDir(...); include(...) } }`), compiled with the plain `main` classes against
 *    Robolectric's android-all jar of Android 14 (SDK 34, not instrumented): one Maven Central artifact checked by
 *    gradle/verification-metadata.xml stands for the SDK's android.jar, so no host needs an Android SDK or a header jar
 *    of a framework build (GitHub-hosted runners of the public repository included);
 *  - source set `robolectricTest` in test/robolectric: JUnit 4 tests run by Robolectric's runner on the JUnit Platform
 *    (vintage engine), Truth for the checks, Android 14 from the same android-all jar, which Robolectric takes from
 *    Gradle's cache (robolectric.offline: it never downloads by itself);
 *  - `lumen.androidClasses` and `lumen.resourceNames` for a class that needs many others or the app's resources;
 *  - task `robolectricTest`, part of check. PIT never runs these (PIT mutates the plain classes only).
 */
class RobolectricPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply(HostTestPlugin::class.java)
        val libs = HostTestPlugin.catalog(p)
        val ss = p.extensions.getByType(SourceSetContainer::class.java)
        val main = ss.getByName(SourceSet.MAIN_SOURCE_SET_NAME)

        val android = ss.create("android") {
            java.setSrcDirs(emptyList<Any>())
            resources.setSrcDirs(emptyList<Any>())
        }
        val rt = ss.create("robolectricTest") {
            val testkit = File(p.rootDir, "apps/core/lumen-testkit/robolectric")
            // without tests of its own a module must not have those classes alone: Gradle asks for a test in them
            java.setSrcDirs(if (p.file("robolectric").isDirectory) listOf(p.file("robolectric"), testkit) else emptyList<Any>())
            // for every test: its Android (Robolectric leaves out a class whose Android it does not have, and a class that names none asks for
            // the newest) and the threads of the app, which wait for the test; and the end of a test that hangs
            resources.setSrcDirs(listOf(testkit))
            resources.include("robolectric.properties", "META-INF/services/*")
        }
        p.tasks.register("resourceNames", ResourceNames::class.java) {
            description = "the R classes of the module's Android classes, names only (LumenExtension.resourceNames)"
            output.set(p.layout.buildDirectory.dir("generated/resourceNames"))
        }
        val d = p.dependencies
        val androidAll = p.configurations.create("robolectricAndroidAll") {
            isCanBeConsumed = false
            isTransitive = false
        }
        d.add(androidAll.name, HostTestPlugin.coords(libs, "robolectric-android-34"))
        // the classes compile against the plain android-all jar of the same Android build (the instrumented one
        // implements Robolectric's own interfaces in every class, so a subclass of a framework class would not compile)
        val androidCompile = p.configurations.create("androidAllCompile") {
            isCanBeConsumed = false
            isTransitive = false
        }
        d.add(androidCompile.name, HostTestPlugin.coords(libs, "android-all-34"))
        d.add(android.compileOnlyConfigurationName, p.files(androidCompile))
        d.add(android.implementationConfigurationName, main.output)
        // the classes and the android-all jar go straight onto the classpaths: the configurations below only take
        // jars (AARs unpacked), a folder dependency there would be dropped
        rt.compileClasspath = p.files(android.output, main.output, androidCompile, rt.compileClasspath)
        // JUnit's discovery loads the test classes outside Robolectric's sandbox: the plain jar at the end of the
        // classpath lets them load (the sandbox takes every android.* class from the instrumented jar)
        rt.runtimeClasspath = p.files(rt.output, android.output, main.output, rt.runtimeClasspath, androidCompile)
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
            systemProperty("robolectric.offline", "true")
            systemProperty("robolectric.enabledSdks", "34")
            val dir = p.objects.newInstance(AndroidAllDir::class.java)
            dir.jars.from(androidAll)
            jvmArgumentProviders.add(dir)
            shouldRunAfter(p.tasks.named("test"))
        }
        p.tasks.named("check").configure { dependsOn(task) }
    }

    /** robolectric.dependency.dir: the folder of the resolved android-all jar (input: the jar, by content). */
    abstract class AndroidAllDir : CommandLineArgumentProvider {
        @get:Classpath
        abstract val jars: ConfigurableFileCollection

        override fun asArguments(): Iterable<String> =
            listOf("-Drobolectric.dependency.dir=" + jars.singleFile.parentFile.absolutePath)
    }
}
