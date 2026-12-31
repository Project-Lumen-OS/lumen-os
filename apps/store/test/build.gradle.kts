// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen Store host tests (docs/TESTING.md): ./gradlew :apps:store:check is the app build; the host tests are the
// project of this folder: ./gradlew :store:test
//   test     JUnit 5 + Truth (test/java): Catalog (strict), CatalogSig, Access (visibility, offers, the
//            APK check), Entitlement (the signed per-unit token, entitled entries hidden and not
//            installed without one, no kernel part in an entitled APK), CoreUpdate (Lumen Core through the Store: kind
//            core, Core first, permissions, the image table
//            against the tree's Core manifests, a run of the image's watchdog), the showcase (Shelf, ShelfFocus,
//            Steps, Actions: tabs, cards, the remote's arrows, install steps), the module's look (ArtRowsTest: a build's art
//            and rows, RowPreview: the row preview's control and pin places, ArtFit: how tall the art is drawn, the
//            tree's module art against the Store's check)
//   robolectricTest  EngineInstallTest (test/robolectric): an install from the signed catalog to Android's answer through
//            Engine, Installer and InstallReceiver, on Android 14 without a device; FailedPageTest: the page says what has stopped it, in every language;
//            FrontPageTest and ModulePageTest: what has the focus keeps it and its size, whatever the Engine tells of; VersionDayTest: the day of
//            the newest version is whole on the cards and the page, in every language
//   pitest   ./gradlew :store:pitest (mutation score of the plain classes)
// The screens (StoreActivity, the views) compile in the app build of every model (apps/store/app.layers).
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

// what Core and the watchdog of the image say to each other
lumen.file("apps/core/lumen-core/src/org/lumen/core/CoreHealth.java")

// CoreUpdateTest: which models have an image
dependencies { testImplementation(project(":models")) }

val manifests = lumen.manifests()

// FailedPageTest and VersionDayTest read what people read, the second in the letters of the Store
tasks.named<Test>("robolectricTest") { lumen.readsTree(this, "apps/store/res", "apps/core/lumen-common-strings/res", "apps/core/lumen-ui/assets/fonts/InterVariable.ttf") }

tasks.test {
    lumen.fileProperty(this, "lumen.manifests", manifests)
    lumen.readsTree(this, "keys/public/lumen-module.x509.pem", "keys/public/FINGERPRINTS.txt",
        // CoreUpdateTest: the image Core table, the watchdog of the image and what Android asks of the image
        "apps/store/core_permissions.tsv", "apps/store/AndroidManifest.xml",
        "platform/image/lumen_core_watch.sh", "platform/image/lumen_core_watch.rc", "platform/image/etc/sysconfig-nogms.xml",
        // ArtRowsTest: the picture of the app of the Store that is in this tree, against the Store's own check
        "apps/airplay/store/art.png", "apps/airplay/store/art.svg",
        *fileTree(lumen.root) { include("devices/ALIASES.tsv", "devices/*/*.toml", "vendors/*/*.toml", "vendors/*/*/*/*.toml") }.map { it.relativeTo(lumen.root).path }.sorted().toTypedArray())
}

pitest {
    targetClasses = setOf("org.lumen.store.*")
}
