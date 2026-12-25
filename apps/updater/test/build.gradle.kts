// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The one updater app with the facts of each of its targets (docs/TESTING.md): ./gradlew :updater:check
//   test        the neutral target: UpdaterTargetsTest, what only a model of that target has, and its recipes
//   testZ9x     UpdaterTargetsTest on the target of the Z9X
//   testPlay6   UpdaterTargetsTest on the target of the Play 6
//   robolectricTest  the neutral target on Android 14 without a device: its service, its store, its screens and its downloads
//               on a projector that is made up around them (Projector, FakeGitHub)
// Each of them runs the classes of an updater as the image gets it: tools/apps/app puts its sources together and writes its
// Target.java out of the target.spec. The rules of the shared code that need neither have their tests beside them,
// apps/core/lumen-updater/test.
import org.lumen.gradle.AppsProgram
import org.lumen.gradle.HostTestPlugin

plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

// Android 14 as a plain jar. The classes compile against it, and org.json out of it runs. The properties have a stand-in.
val androidAll = configurations.create("androidAll") {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies { add(androidAll.name, HostTestPlugin.coords(HostTestPlugin.catalog(project), "android-all-34")) }
val properties = file("stand-in/android/os/SystemProperties.java")
val libraries = configurations.testRuntimeClasspath

/** The task that makes the classes of the updater of [model], and the test task [test] that runs on them as the target [name]. */
fun target(name: String, model: String, test: TaskProvider<Test>): TaskProvider<JavaCompile> {
    val tree = layout.buildDirectory.dir("tree/$name")
    val assemble = tasks.register<Exec>("${name}Tree") {
        description = "the sources of the updater of $model, with its Target.java"
        dependsOn(AppsProgram.tasks(project))
        environment(AppsProgram.VARIABLE, AppsProgram.classPath(project))
        workingDir = lumen.gsi
        commandLine("sh", "-c", "rm -rf \"\$1\" && exec sh tools/apps/app tree \"\$0\" LumenUpdater \"\$1\"", model, tree.get().asFile.path)
        outputs.dir(tree)
        outputs.upToDateWhen { false }
    }
    val classes = tasks.register<JavaCompile>("${name}Classes") {
        dependsOn(assemble)
        source(properties, *listOf("ApplyEnd", "AutoMode", "Channels", "LiveNext", "Preflight").map { c -> tree.map { it.file("src/org/lumen/updater/$c.java") } }.toTypedArray())
        classpath = files(androidAll)
        options.sourcepath = files(tree.map { it.dir("src") })
        destinationDirectory = layout.buildDirectory.dir("classes/$name")
    }
    test.configure {
        dependsOn(assemble)
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().output + files(classes) + files(libraries) + files(androidAll)
        systemProperty("lumen.target", name)
        lumen.fileProperty(this, "lumen.manifest", tree.map { it.file("AndroidManifest.xml") })
        lumen.readsTree(this, "image-plan/contracts/version_codes.tsv", "docs/install", "release/ota/image/lumen_ota.rc", "apps/updater/LumenUpdater.layers",
            *fileTree(lumen.gsi) { include("devices/*/app/LumenUpdater.layers", "devices/*/apps/updater/target.spec", "vendors/*/*/*/app/LumenUpdater.layers") }
                .map { it.relativeTo(lumen.gsi).path }.toTypedArray())
    }
    return classes
}

val neutral = target("neutral", "g0130", tasks.test)
sourceSets.test { compileClasspath = files(neutral) + compileClasspath + files(androidAll) }

for ((name, model) in mapOf("z9x" to "g0082", "play6" to "g0058")) {
    val test = tasks.register<Test>("test${name.replaceFirstChar(Char::uppercase)}") {
        group = "verification"
        description = "UpdaterTargetsTest on the updater of $model."
        filter { includeTestsMatching("org.lumen.updater.UpdaterTargetsTest") }
    }
    target(name, model, test)
    tasks.check { dependsOn(test) }
}

// the same sources on Android itself, with the one class of the projector app that holds the remote during the last copy
val sources = listOf(layout.buildDirectory.dir("tree/neutral/src").get().asFile, lumen.core("lumen-remote").resolve("src"))
lumen.androidClasses(sources, *listOf("BootReceiver", "CheckJob", "LumenApp", "StateProvider", "UpdateService", "UpdaterActivity")
    .map { "org/lumen/updater/$it.java" }.toTypedArray(), "org/lumen/remote/keys/UpdateHold.java")
tasks.named("compileAndroidJava") { dependsOn("neutralTree") }
val res = listOf("lumen-common-strings", "lumen-icons", "lumen-qr", "lumen-system", "lumen-ui", "lumen-updater").map { lumen.core(it).resolve("res") }
    .filter { it.isDirectory }.toTypedArray()
for (p in listOf("org.lumen.updater", "org.lumen.icons")) lumen.resourceNames(p, *res)
// Android closes the file that update_engine was given through a field of the JDK
tasks.named<Test>("robolectricTest") { jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED") }
