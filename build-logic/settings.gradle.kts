// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The plugins of the root build, in Kotlin.
// Where the libraries of a build of its own come from, as in the settings of the root, which has the reason: what only the plugin portal of Gradle has comes from there and nothing else does. It would send
// every request for Kotlin on to Maven Central.
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { gradlePluginPortal() }
            filter { includeGroupAndSubgroups("org.gradle") }
        }
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "mavenCentralCopy" }
        mavenCentral()
    }
}

dependencyResolutionManagement {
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
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}
rootProject.name = "build-logic"
