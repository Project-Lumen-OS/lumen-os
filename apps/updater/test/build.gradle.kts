// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The one updater app with the facts of each of its targets (docs/TESTING.md): ./gradlew :updater:check
//   test        the neutral target: UpdaterTargetsTest, and what only a model of that target has
//   testZ9x     UpdaterTargetsTest on the target of the Z9X
//   testPlay6   UpdaterTargetsTest on the target of the Play 6
//   robolectricTest  the neutral target on Android 14 without a device: its service, its store, its screens and its downloads
//               on a projector that is made up around them (Projector, FakeGitHub)
// Each of them runs the classes of an updater as the image gets it: the program that assembles the apps puts its sources together
// and writes its Target.java out of the target.spec. The rules of the shared code that need neither have their tests beside them,
// apps/core/lumen-updater/test.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.app("LumenUpdater", "g0130")
lumen.androidAtRuntime()

/** What a test asks about the target [name], whose updater is in [tree]. */
fun Test.asks(name: String, tree: Provider<Directory>) {
    systemProperty("lumen.target", name)
    lumen.fileProperty(this, "lumen.manifest", tree.map { it.file("AndroidManifest.xml") })
    lumen.readsTree(this, "image-plan/contracts/version_codes.tsv", "docs/install", "release/ota/image/lumen_ota.rc", "release/ota/image/lumen_areas.rc")
}
val neutral = lumen.assembled("LumenUpdater", "g0130")
tasks.test { asks("neutral", neutral) }

for ((name, model) in mapOf("z9x" to "g0082", "play6" to "g0058")) {
    val tree = lumen.assembled("LumenUpdater", model)
    val classes = tasks.register<JavaCompile>("${name}Classes") {
        source(tree.map { it.dir("src") }, tasks.named("resourceNames"))
        classpath = sourceSets.main.get().compileClasspath
        destinationDirectory = layout.buildDirectory.dir("classes/$name")
    }
    val test = tasks.register<Test>("test${name.replaceFirstChar(Char::uppercase)}") {
        group = "verification"
        description = "UpdaterTargetsTest on the updater of $model."
        filter { includeTestsMatching("org.lumen.updater.UpdaterTargetsTest") }
        testClassesDirs = sourceSets.test.get().output.classesDirs
        // the classes of this target in front of those of the neutral one
        classpath = sourceSets.test.get().output + files(classes) + sourceSets.test.get().runtimeClasspath
        asks(name, tree)
    }
    tasks.check { dependsOn(test) }
}

// the one class of the projector app that holds the remote during the last copy
lumen.file("apps/core/lumen-remote/src/org/lumen/remote/keys/UpdateHold.java")
// Android closes the file that update_engine was given through a field of the JDK
tasks.named<Test>("robolectricTest") { jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED") }
