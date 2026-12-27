rootProject.name = "packaging-tasks"

// The reader of the models needs a library. Where it comes from, and why from there first, is in settings.gradle.kts of the root.
dependencyResolutionManagement {
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2") { name = "mavenCentralCopy" }
        mavenCentral()
    }
    versionCatalogs { create("libs") { from(files("../../gradle/libs.versions.toml")) } }
}
