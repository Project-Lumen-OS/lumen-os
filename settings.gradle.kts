// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The build of Lumen OS. `./gradlew tasks --group lumen` shows its commands.
//
//   image-plan   packages, layers, bases and images: the registry of all models and every step from the sources to an image
//   build-logic  the plugins of this root build: the host tests of the modules, the script suites, the guards of the tree
//
// A module joins the host tests by having test/build.gradle.kts (apps/core/<module>/test, apps/<app>/test,
// vendors/<vendor>/modules/<module>/test, vendors/<vendor>/hal/<adapter>/test, vendors/<vendor>/apps/<app>/test). The project is named after the folder of the
// module (:lumen-signal), and its project folder is that test/ folder. Outputs go to build/gradle (or the folder of
// -Plumen.out), never into a source folder.
//
// Libraries come from Maven Central (androidx.test from the Maven repository of Google, one plugin from the plugin portal of
// Gradle), each file checked against gradle/verification-metadata.xml. -Plumen.maven=DIR (or LUMEN_MAVEN) names a directory
// with the same files for a computer without network, see tools/gradle/mirror.py.
pluginManagement {
    includeBuild("build-logic")
    val mirror = providers.gradleProperty("lumen.maven").orElse(providers.environmentVariable("LUMEN_MAVEN")).orNull?.let(::File)
    repositories {
        if (mirror != null) {
            maven {
                name = "lumenMirror"
                url = mirror.toURI()
                // the mirror holds exactly the files gradle/verification-metadata.xml lists: a library's .module
                // (Gradle metadata) is read straight, without the .pom that only points at it
                metadataSources { gradleMetadata(); mavenPom() }
            }
        }
        // Google's copy of Maven Central comes first: Maven Central refuses an address that asks for much (429), as those of
        // shared computers do. Every file is compared with gradle/verification-metadata.xml, wherever it comes from.
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "mavenCentralCopy" }
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    val mirror = providers.gradleProperty("lumen.maven").orElse(providers.environmentVariable("LUMEN_MAVEN")).orNull?.let(::File)
    repositories {
        if (mirror != null) {
            maven {
                name = "lumenMirror"
                url = mirror.toURI()
                metadataSources { gradleMetadata(); mavenPom() }
            }
        }
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "mavenCentralCopy" }
        mavenCentral()
        // Robolectric's androidx.test parts
        google { content { includeGroupByRegex("androidx\\..*|com\\.android\\..*|com\\.google\\.android\\..*") } }
    }
}

rootProject.name = "lumen-os"

require(JavaVersion.current() == JavaVersion.VERSION_21) { "Lumen OS is built with JDK 21, and Gradle runs on ${JavaVersion.current()}. Set JAVA_HOME to a JDK 21." }

// The images: registry, recipes, packages and every step from a base to a system image (image-plan/README.md). Its task
// types are compiled before the scripts that register them. The test of one module in a copy of the tree does without them: it
// names the program that reads the recipes of the apps, -Plumen.apps=CLASSPATH.
if (!providers.gradleProperty("lumen.apps").isPresent) {
    // Gradle empties the output folders of a build that it sees for the first time, also behind a link.
    require(!java.nio.file.Files.isSymbolicLink(file("image-plan").toPath())) { "image-plan is a link, and a build here would delete what the checkout behind it has built. Give -Plumen.apps, see tools/apps/app class-path." }
    includeBuild("image-plan/packaging-tasks")
    include(":image-plan")
}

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

// The Kotlin projects around the images: the command line kt, the reader of the models, the generators of committed files, the steps of a release, the program of the computer
// with the keys, and the harness for the tests of a shell program. The test of one module in a copy of the tree has none of them.
for ((name, folder) in listOf("kt" to "tools/kt", "models" to "tools/models", "generate" to "tools/generate", "release" to "release", "signer" to "tools/sign", "shell-testkit" to "tools/shell-testkit"))
    if (file("$folder/build.gradle.kts").isFile) {
        include(":$name")
        project(":$name").projectDir = file(folder)
    }

// The tests of the scripts that run on a projector lie beside them, and so do their projects: platform/image is :platform-image, vendors/xgimi/image :xgimi-image.
val images = (listOf("platform", "release/ota") + (moduleRoots + "vendors").flatMap { base -> file(base).listFiles()?.map { "$base/${it.name}" }?.sorted() ?: emptyList() })
    .associate { "${it.substringAfterLast('/')}-image" to "$it/image/test" }
for ((name, place) in images) if (file("$place/build.gradle.kts").isFile) {
    include(":$name")
    project(":$name").projectDir = file(place)
}

// the root project's own outputs (configuration cache and problem reports) next to the modules', not in build/
gradle.rootProject {
    val out = providers.gradleProperty("lumen.out").orNull
    layout.buildDirectory = if (out != null) File(out, "root") else rootDir.resolve("build/gradle/root")
}
