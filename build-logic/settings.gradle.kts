// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The plugins of the root build, in Kotlin.
pluginManagement {
    // Without this block Gradle asks its plugin portal alone, which sends every request for Kotlin on to Maven Central (429, see the settings of the root).
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "mavenCentralCopy" }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // as in the settings of the root: the plugin portal (gradle-pitest-plugin is only there) and Maven Central
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "mavenCentralCopy" }
        gradlePluginPortal()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}
rootProject.name = "build-logic"
