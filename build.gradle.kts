// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The root of the Gradle build (docs/repo/PIPELINE.md): the pipeline entry tasks of group lumen
// (./gradlew tasks --group lumen) and the tree guards that run with ./gradlew check.
plugins {
    id("lumen.pipeline")
}

// the folder project :apps holds no task of its own: its outputs (none) stay out of the source tree
project(":apps") {
    layout.buildDirectory = rootDir.resolve("build/gradle/apps-gradle/root")
}
// the same for the folder project of the developer apps (support/apps, settings.gradle.kts)
findProject(":support")?.let { it.layout.buildDirectory = rootDir.resolve("build/gradle/apps-gradle/support-root") }
// and of the Lumen Store modules (apps/modules)
findProject(":modules")?.let { it.layout.buildDirectory = rootDir.resolve("build/gradle/apps-gradle/modules-root") }
