// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the installer of Lumen OS Live (docs/TESTING.md): ./gradlew :live-installer:check
//   test             JUnit 5 + Truth (test/java): the check, the dry run and the whole install on made-up projectors (Scenario), each write guard,
//                    the recorded sequences of a check, a dry run and an install (SequenceTest, test/recorded)
//                    and the readers of the formats of a stock system. It needs mke2fs. RealStockTest wants files of real projectors
//   robolectricTest  on Android 14 without a device (test/robolectric): its texts (InstallerTextsTest), its screens in every
//                    language (InstallerScreensTest), the keys and the lock of a running install (InstallKeysTest), what the server hears of
//                    one (InstallNewsTest), and the entry on the home screen (OfferReceiverTest)
//   pitCheck         whether the tests see a guard that is gone (pit-equivalents.tsv has the proofs of what no test can see)
// What the scripts of an image and erofs-utils say about what it writes is asked in :ota-image, which gets these classes as "written" (Written).
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

lumen.app("LumenDsuInstall", "g0111")

// the installer tells the server of the project that an installation begins and that it is done. A test is no installation: nothing gets out
tasks.withType<Test>().configureEach {
    systemProperty("https.proxyHost", "127.0.0.1")
    systemProperty("https.proxyPort", "1")
}

// the server that redirects, of the tests of lumen-download, and the made-up super and file systems of lumen-areas
sourceSets.test { java { srcDirs(listOf("lumen-download", "lumen-areas").map { lumen.core(it).resolve("test/support") })
    include("org/lumen/dsuinstall/**", "org/lumen/download/RedirectMock.java", "org/lumen/areas/Mkfs.java", "org/lumen/areas/SuperHead.java") } }

tasks.test {
    maxHeapSize = "1g"
    lumen.fileProperty(this, "installer.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "installer.recorded", lumen.moduleDir.resolve("test/recorded"))
    systemProperty("lumen.recorded", layout.buildDirectory.dir("recorded").get().asFile.path)
    lumen.readsTree(this, "release/ota/image/blobs_allow.txt", "release/ota/image/gapps_allow.txt",
        "release/ota/image/test/gapps_heads", "vendors/xgimi/lines/x50/image/x50_blobs_allow.txt", "vendors/xgimi/lines/hb/image/blobs_allow.txt", "release/ota/image/gapps_allow_arm32.txt",
        "release/ota/image/gapps_allow_arm32_lean.txt")
    for (stock in listOf("LF_SUPER_HEADS", "LF_SLOT_PARTS", "LF_KERNELS", "LF_STOCK_VNDK_APEX"))
        inputs.property(stock, providers.environmentVariable(stock).orElse(""))
}

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "installer.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "installer.manifest", lumen.moduleDir.resolve("AndroidManifest.xml"))
    lumen.fileProperty(this, "shared.res", lumen.core("lumen-common-strings").resolve("res"))
    lumen.fileProperty(this, "report.res", lumen.core("lumen-report").resolve("res"))
    lumen.fileProperty(this, "inter", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
}

// PIT watches what stands between a plan and a write: the guard and the writer, the boot record, the tables of super, the versions, the
// answer about the copy and the lock. Only the tests that ask them directly, for a whole install takes a second
pitest {
    val guards = listOf("WriteGuard", "Writer", "Misc*", "Lp*", "Revisions*", "FwConsent", "InstallLock*")
    val tests = listOf("WriteGuard", "Writer", "FirstStage", "Misc", "Lp", "Planner", "Retry", "Revisions", "Consent", "InstallLock", "Spare")
    targetClasses = guards.map { "org.lumen.dsuinstall.$it" }.toSet() + "org.lumen.areas.Lp*"
    targetTests = tests.map { "org.lumen.dsuinstall.${it}Test" }.toSet()
}

val written = tasks.register<Jar>("writtenJar") {
    archiveClassifier = "written"
    from(sourceSets.main.get().output, sourceSets.test.get().output)
}

configurations.create("written") {
    isCanBeResolved = false
    outgoing.artifact(written)
}
