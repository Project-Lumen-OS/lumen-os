// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The one updater app with the facts of each of its targets (docs/TESTING.md): ./gradlew :updater:check
//   test        the neutral target: UpdaterTargetsTest, what only a model of that target has, and its recipes
//   testZ9x     UpdaterTargetsTest on the target of the Z9X
//   testPlay6   UpdaterTargetsTest on the target of the Play 6
// Each of them runs the classes of an updater as the image gets it: tools/apps/app puts its sources together and writes its
// Target.java out of the target.spec. The shared code has its own tests, apps/core/lumen-updater/test.
import org.lumen.gradle.AppsProgram
import org.lumen.gradle.HostTestPlugin

plugins {
    id("lumen.host-test")
}

// Android 14 as a plain jar. The classes compile against it, and org.json out of it runs. The properties have a stand-in.
val androidAll = configurations.create("androidAll") {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies { add(androidAll.name, HostTestPlugin.coords(HostTestPlugin.catalog(project), "android-all-34")) }
val properties = lumen.core("lumen-updater").resolve("test/stubs/android/os/SystemProperties.java")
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
        source(properties, tree.map { it.file("src/org/lumen/updater/Preflight.java") }, tree.map { it.file("src/org/lumen/updater/Channels.java") })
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
        lumen.readsTree(this, "image-plan/contracts/version_codes.tsv", "docs/install", "apps/updater/LumenUpdater.layers",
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
