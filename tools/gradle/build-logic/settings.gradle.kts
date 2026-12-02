// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Convention plugins of the host test build (docs/repo/TESTING.md): lumen.host-test, lumen.pitest, lumen.robolectric.
dependencyResolutionManagement {
    // as the root settings: the local Maven mirror first when the host has one (a cache), then the plugin portal
    // (gradle-pitest-plugin is only there) and Maven Central, every file checked by gradle/verification-metadata.xml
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
    versionCatalogs {
        create("libs") { from(files("../../../gradle/libs.versions.toml")) }
    }
}
rootProject.name = "build-logic"
