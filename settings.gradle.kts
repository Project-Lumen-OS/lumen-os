// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The Gradle build of Lumen OS: the one entry point of the pipeline (docs/repo/PIPELINE.md). It runs the host tests
// (docs/repo/TESTING.md) and drives the APK, image, gate and release steps as tasks of group lumen
// (./gradlew tasks --group lumen) that call today's engines unchanged: apps/build_apk.sh and tools/devices/assemble_app.py
// for APKs, tools/build for images, tools/release for the gate and the release kit. Those engines are replaced one by
// one later (PIPELINE.md, migration order); the release gates (tools/release/gate.py with its pin check) never
// read anything Gradle writes. Build outputs go to build/gradle (or the folder given as -Plumen.out), never into a
// source folder.
//
// A module joins the host tests by having test/build.gradle.kts (apps/core/<m>/test, apps/<App>/test): the project is
// named after the module folder (:lumen-signal), its project folder is that test/ folder. Every app folder of apps/ is
// the project :apps:<Folder> (build-logic AppPlugin: ./gradlew :apps:LumenHome:assemble).
//
// Dependencies come from Maven Central (Google's Maven for androidx.test, the Gradle plugin portal for
// gradle-pitest-plugin), each file checked against gradle/verification-metadata.xml: a clean checkout builds on any host with JDK 17+ and network, a GitHub-hosted
// runner included, with no Android SDK and no file outside the repository. A host with the local Maven mirror
// (tools/gradle/mirror.py: ~/lumen-maven, or LUMEN_MAVEN, or -Plumen.maven=DIR) reads it first, so the build hosts
// run offline; the mirror is a cache of the same verified files, never a source of its own.
pluginManagement {
    includeBuild("build-logic")
    val mirror = File(providers.gradleProperty("lumen.maven").orElse(providers.environmentVariable("LUMEN_MAVEN"))
        .getOrElse(System.getProperty("user.home") + "/lumen-maven"))
    repositories {
        if (mirror.isDirectory) {
            maven {
                name = "lumenMirror"
                url = mirror.toURI()
                // the mirror holds exactly the files gradle/verification-metadata.xml lists: a library's .module
                // (Gradle metadata) is read straight, without the .pom that only points at it
                metadataSources { gradleMetadata(); mavenPom() }
            }
        }
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    val mirror = File(providers.gradleProperty("lumen.maven").orElse(providers.environmentVariable("LUMEN_MAVEN"))
        .getOrElse(System.getProperty("user.home") + "/lumen-maven"))
    repositories {
        if (mirror.isDirectory) {
            maven {
                name = "lumenMirror"
                url = mirror.toURI()
                metadataSources { gradleMetadata(); mavenPom() }
            }
        }
        mavenCentral()
        // Robolectric's androidx.test parts
        google { content { includeGroupByRegex("androidx\\..*|com\\.android\\..*|com\\.google\\.android\\..*") } }
    }
}

rootProject.name = "lumen-os"

// every module with a test/build.gradle.kts, in a stable order (the vendor layer's modules: vendors/<vendor>/modules,
// the module search path of tools/devices/assemble_app.py)
val moduleRoots = listOf("apps/core", "apps") +
    (file("vendors").listFiles()?.filter { File(it, "modules").isDirectory }?.sortedBy { it.name }
        ?.map { "vendors/${it.name}/modules" } ?: emptyList())
val found = sortedMapOf<String, File>()
for (base in moduleRoots) {
    val dir = file(base)
    dir.listFiles()?.filter { it.isDirectory }?.forEach { m ->
        val test = File(m, "test")
        if (File(test, "build.gradle.kts").isFile) {
            val other = found.put(m.name, test)
            require(other == null) { "two modules named ${m.name}: $other and $test" }
        }
    }
}
for ((name, test) in found) {
    include(":$name")
    project(":$name").projectDir = test
}

// the Kotlin command line of our own tools (tools/kt, docs/repo/KOTLIN.md): the project :kt, its folder tools/kt
if (file("tools/kt/build.gradle.kts").isFile) {
    include(":kt")
    project(":kt").projectDir = file("tools/kt")
}

// every app folder of apps/: its own manifest or BUILD_VERSION, a recipe of a model, or the source of an APK name in
// apps/app_dirs.tsv (the one projector app); the shared folders (common, core, i18n, sdk) are none of these
val appDirsTsv = file("apps/app_dirs.tsv")
val appDirTargets = if (appDirsTsv.isFile) appDirsTsv.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
    .mapNotNull { it.split("\t").getOrNull(1) }.filter { it.startsWith("apps/") }   // support/apps rows: below
    .map { it.removePrefix("apps/").substringBefore("/") }.toSet() else emptySet()
val recipeNames = (file("devices").listFiles() ?: emptyArray()).filter { it.isDirectory }
    .flatMap { d -> listOf(d) + (d.listFiles() ?: emptyArray()).filter { it.isDirectory } }
    .flatMap { (File(it, "app").listFiles() ?: emptyArray()).toList() }
    .filter { it.name.endsWith(".layers") }.map { it.name.removeSuffix(".layers") }.toSet()
file("apps").listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { a ->
    val isApp = File(a, "AndroidManifest.xml").isFile || File(a, "BUILD_VERSION").isFile ||
        File(a, "app.layers").isFile || a.name in appDirTargets || a.name in recipeNames
    if (isApp) {
        include(":apps:${a.name}")
        project(":apps:${a.name}").projectDir = a
    }
}
// the Lumen Store modules (apps/modules/<id>, docs/architecture/LUMEN_STORE.md): the project :modules:<id>, built like
// an app from its recipe, never in an image (signed with the Lumen module key on the Mac, published in the catalog)
file("apps/modules").listFiles()?.filter { File(it, "app.layers").isFile }?.sortedBy { it.name }?.forEach { a ->
    include(":modules:${a.name}")
    project(":modules").projectDir = a.parentFile
    project(":modules:${a.name}").projectDir = a
}
// the developer apps of support/apps (LumenInfo: test images only, never a release image): the project :support:<Folder>
file("support/apps").listFiles()?.filter { File(it, "AndroidManifest.xml").isFile || File(it, "app.layers").isFile }
    ?.sortedBy { it.name }?.forEach { a ->
        include(":support:${a.name}")
        project(":support:${a.name}").projectDir = a
    }

// the root project's own outputs (configuration cache and problem reports) next to the modules', not in build/
gradle.rootProject {
    val out = providers.gradleProperty("lumen.out").orNull
    layout.buildDirectory = if (out != null) File(out, "root") else rootDir.resolve("build/gradle/root")
}
