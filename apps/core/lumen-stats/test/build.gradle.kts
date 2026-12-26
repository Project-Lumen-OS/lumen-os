// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-stats host tests (docs/TESTING.md): ./gradlew :lumen-stats:check
//   test    JUnit 5 + Truth (test/java): PingTest (what a ping says, when it goes, its one sender), ConsentOrderTest (every order in which the
//           apps start with every old opt-out, and the real senders against a server that counts), ConsentRaceTest (the user chooses while
//           two apps finish), ConsentVisibilityTest (the apps of every model find each other by their manifests)
// test/stubs are the few classes of Android that hold what several apps share. The others are those of Android 14.
import org.lumen.gradle.HostTestPlugin

plugins { id("lumen.host-test") }

val privacy = lumen.core("lumen-privacy").resolve("src")
val report = lumen.core("lumen-report").resolve("src")
val system = lumen.core("lumen-system").resolve("src")
lumen.classes("main", listOf(file("stubs"), lumen.moduleDir.resolve("src"), privacy, report, system), "android/**",
    *listOf("Ping", "Post", "Models", "Release", "Device", "StatsClient", "StatsState").map { "org/lumen/stats/$it.java" }.toTypedArray(),
    *listOf("StatisticsConsent", "OlderImage", "UnitId", "Scrypt", "Choice", "LumenServers", "NoContact", "OneConnection").map { "org/lumen/privacy/$it.java" }.toTypedArray(),
    *listOf("ReportSender", "ReportPrefs", "ReportConfig", "ReportUploader", "PartUpload", "ReportQueue", "ReportKind", "ReportFailure", "ReportUrl", "CanceledException")
        .map { "org/lumen/report/$it.java" }.toTypedArray())

val androidAll = configurations.create("androidAll") {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies {
    add(androidAll.name, HostTestPlugin.coords(HostTestPlugin.catalog(project), "android-all-34"))
    implementation(files(androidAll))
}

val models = lumen.models()
val manifests = lumen.manifests()
tasks.test {
    // each class in a process of its own: an app reads its unit once, and RealSenders gives the senders another address
    setForkEvery(1)
    lumen.fileProperty(this, "version.codes", lumen.root.resolve("image-plan/contracts/version_codes.tsv"))
    lumen.fileProperty(this, "lumen.models", models)
    lumen.fileProperty(this, "lumen.manifests", manifests)
    lumen.readsTree(this, *fileTree(lumen.root) {
        include("apps/core/*/module.conf", "vendors/*/modules/*/module.conf")
        exclude("**/test/**", "**/build/**")
    }.map { it.relativeTo(lumen.root).path }.sorted().toTypedArray())
}
