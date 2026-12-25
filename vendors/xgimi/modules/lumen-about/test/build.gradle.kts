// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-about host tests (docs/TESTING.md): ./gradlew :lumen-about:check
//   test    JUnit 5 + Truth (test/java): AboutTest, the XGIMI side of a projector and the way back to its stock, for every model from the
//           files of its stock (test/models), with the published catalog (test/live); CatalogHttpTest, the read of the catalog
import org.lumen.gradle.HostTestPlugin

plugins { id("lumen.host-test") }

val download = lumen.core("lumen-download")
lumen.classes("main", listOf(lumen.moduleDir, download, lumen.core("lumen-privacy")).map { it.resolve("src") },
    *listOf("XgimiFacts", "LightEngine", "DlpParts", "FirmwareParts", "OfficialFile", "RestoreCatalog", "AboutRow", "AboutRows", "RowText", "UsageHours",
        "Guide", "WayBack", "CatalogHttp").map { "org/lumen/about/$it.java" }.toTypedArray(), "org/lumen/privacy/LumenServers.java")
sourceSets.test { java.srcDir(download.resolve("test/support")) }

// org.json is a part of Android: the one of Android 14 as a plain jar
val androidAll = configurations.create("androidAll") {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies {
    add(androidAll.name, HostTestPlugin.coords(HostTestPlugin.catalog(project), "android-all-34"))
    implementation(files(androidAll))
}

tasks.test {
    lumen.fileProperty(this, "about.assets", lumen.moduleDir.resolve("assets/lumen_about"))
    lumen.fileProperty(this, "about.test", projectDir)
}
