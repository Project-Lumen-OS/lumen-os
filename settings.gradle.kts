// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The host test build of Lumen OS (docs/repo/TESTING.md). Gradle compiles and runs TESTS only: every APK and image
// is still built by apps/build_apk.sh and tools/build, and the release gates (tools/release/gate.py,
// tools/play6/z9x_gate.sh) never read anything Gradle writes. Build outputs go to build/gradle/<module> (or the
// folder given as -Plumen.out), never into a source folder.
//
// A module joins by having test/build.gradle.kts (apps/core/<m>/test, apps/<App>/test): the project is named after
// the module folder (:lumen-signal), its project folder is that test/ folder.
//
// Dependencies come from Maven Central (Google's Maven for androidx.test, the Gradle plugin portal for
// gradle-pitest-plugin), each file checked against gradle/verification-metadata.xml: a clean checkout builds on any host with JDK 17+ and network, a GitHub-hosted
// runner included, with no Android SDK and no file outside the repository. A host with the local Maven mirror
// (tools/gradle/mirror.py: ~/lumen-maven, or LUMEN_MAVEN, or -Plumen.maven=DIR) reads it first, so the build hosts
// run offline; the mirror is a cache of the same verified files, never a source of its own.
pluginManagement {
    includeBuild("tools/gradle/build-logic")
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

rootProject.name = "lumen-tests"

// every module with a test/build.gradle.kts, in a stable order
val moduleRoots = listOf("apps/core", "apps")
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

// the root project's own outputs (configuration cache and problem reports) next to the modules', not in build/
gradle.rootProject {
    val out = providers.gradleProperty("lumen.out").orNull
    layout.buildDirectory = if (out != null) File(out, "root") else rootDir.resolve("build/gradle/root")
}
