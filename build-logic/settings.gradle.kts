// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The plugins of the root build, in Kotlin.
pluginManagement {
    // Without this block Gradle asks its plugin portal alone, which sends every request for Kotlin on to Maven Central (429, see the settings of the root).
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
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // as in the settings of the root: the plugin portal (gradle-pitest-plugin is only there) and Maven Central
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
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "mavenCentralCopy" }
        gradlePluginPortal()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}
rootProject.name = "build-logic"
