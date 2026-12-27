// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The build of Lumen OS. `./gradlew tasks --group lumen` shows its commands.
//
//   image-plan   packages, layers, bases and images: the registry of all models and every step from the sources to an image
//   build-logic  the plugins of this root build: the host tests of the modules, the guards of the tree
//
// A module joins the host tests by having test/build.gradle.kts (apps/core/<module>/test, apps/<app>/test,
// vendors/<vendor>/modules/<module>/test, vendors/<vendor>/hal/<adapter>/test, vendors/<vendor>/apps/<app>/test). The project is named after the folder of the
// module (:lumen-signal), and its project folder is that test/ folder. Outputs go to build/gradle (or the folder of
// -Plumen.out), never into a source folder.
//
// Libraries come from Maven Central (androidx.test from the Maven repository of Google, one plugin from the plugin portal of
// Gradle), each file checked against gradle/verification-metadata.xml. docs/ENVIRONMENT.md has the way for a computer without network.
//
// Each group of libraries has one home, and nobody else is asked for it. Maven Central refuses an address that asks for much (429), as those of shared computers do, also when it is asked for
// a file that it never had, and one such answer ends the build. Its own libraries come from Google's copy of it, and from itself only where the copy has none. gradle.properties says how
// often a repository that is busy is asked again. build-logic/settings.gradle.kts has the same places for the plugins.
pluginManagement {
    includeBuild("build-logic")
    repositories {
        exclusiveContent {
            forRepository { gradlePluginPortal() }
            filter {
                includeGroupAndSubgroups("org.gradle")
                includeGroup("info.solidsoft.gradle.pitest")
            }
        }
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "mavenCentralCopy" }
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        // Robolectric's androidx.test parts
        exclusiveContent {
            forRepository { google() }
            filter { includeGroupByRegex("androidx\\..*|com\\.android\\..*|com\\.google\\.android\\..*") }
        }
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "mavenCentralCopy" }
        mavenCentral()
    }
}

rootProject.name = "lumen-os"

require(JavaVersion.current() == JavaVersion.VERSION_21) { "Lumen OS is built with JDK 21, and Gradle runs on ${JavaVersion.current()}. gradle/gradle-daemon-jvm.properties says which one it takes." }

// The images: registry, recipes, packages and every step from a base to a system image (image-plan/README.md). Its task
// types are compiled before the scripts that register them. Gradle empties the output folders of a build that it sees for the
// first time, also behind a link.
require(!java.nio.file.Files.isSymbolicLink(file("image-plan").toPath())) { "image-plan is a link, and a build here would delete what the checkout behind it has built." }
includeBuild("image-plan/packaging-tasks")
include(":image-plan")

// every module with a test/build.gradle.kts, in a stable order (the vendor layer's modules: vendors/<vendor>/modules,
// the places where a recipe looks for a module; its HAL adapters: vendors/<vendor>/hal; its apps: vendors/<vendor>/apps)
val moduleRoots = listOf("apps/core", "apps") + listOf("modules", "hal", "apps").flatMap { kind ->
    file("vendors").listFiles()?.filter { File(it, kind).isDirectory }?.sortedBy { it.name }
        ?.map { "vendors/${it.name}/$kind" } ?: emptyList()
}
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

// The Kotlin projects around the images: the command line kt, the reader of the models, the tests of image-plan, the generators of committed files, the steps of a release, the program of the computer
// with the keys, and the harness for the tests of a shell program.
for ((name, folder) in listOf("kt" to "tools/kt", "models" to "tools/models", "image-plan-test" to "image-plan/test", "generate" to "tools/generate", "release" to "release", "signer" to "tools/sign", "shell-testkit" to "tools/shell-testkit")) {
    include(":$name")
    project(":$name").projectDir = file(folder)
}

// The tests of the scripts that run on a projector, and of our C programs, lie beside them, and so do their projects: platform/image is :platform-image, vendors/xgimi/image
// :xgimi-image.
val images = (listOf("platform", "release/ota") + (moduleRoots + "vendors").flatMap { base -> file(base).listFiles()?.map { "$base/${it.name}" }?.sorted() ?: emptyList() })
    .associate { "${it.substringAfterLast('/')}-image" to "$it/image/test" }
val programs = mapOf("lumen-port" to "platform/kernel/lumen_port/test", "xgimi-lumen-port" to "vendors/xgimi/kernel/lumen_port/test", "gmsprops" to "lineage/gmsprops/test")
for ((name, place) in images + programs) if (file("$place/build.gradle.kts").isFile) {
    include(":$name")
    project(":$name").projectDir = file(place)
}

// the root project's own outputs (configuration cache and problem reports) next to the modules', not in build/
gradle.rootProject {
    val out = providers.gradleProperty("lumen.out").orNull
    layout.buildDirectory = if (out != null) File(out, "root") else rootDir.resolve("build/gradle/root")
}
