// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-stats host tests (docs/TESTING.md): ./gradlew :lumen-stats:check
//   test    JUnit 5 + Truth (test/java): PingTest (what a ping says, when it goes, its one sender), ConsentOrderTest (every order in which the
//           apps start with every old opt-out, and the real senders against a server that counts), ConsentRaceTest (the user chooses while
//           two apps finish), ConsentVisibilityTest (the apps of every model find each other by their manifests)
// test/stubs are the few classes of Android that hold what several apps share. The others are those of Android 14.
plugins { id("lumen.host-test") }

lumen.with("lumen-report")
lumen.androidAtRuntime()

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
