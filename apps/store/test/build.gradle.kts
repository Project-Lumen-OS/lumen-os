// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen Store host tests (docs/TESTING.md): ./gradlew :apps:store:check is the app build; the host tests are the
// project of this folder: ./gradlew :store:test
//   test     JUnit 5 + Truth (test/java): Catalog (formats 1 to 4, strict), CatalogSig, Access (visibility, offers, the
//            APK check), Entitlement (format 4 access: the signed per-unit token, entitled entries hidden and not
//            installed without one, no kernel part in an entitled APK), CoreUpdate (Lumen Core through the Store: kind
//            core, Core first, permissions, the image table
//            against the tree's Core manifests, a run of the image's watchdog), the showcase (Shelf, ShelfFocus,
//            Steps, Actions: tabs, cards, the remote's arrows, install steps), the module's look (ArtRowsTest: a build's art
//            and rows, RowPreview: the row preview's control and pin places, ArtFit: how tall the art is drawn, the
//            tree's module art against the Store's check)
//   robolectricTest  EngineInstallTest (test/robolectric): an install from the signed catalog to Android's answer through
//            Engine, Installer and InstallReceiver, on Android 14 without a device
//   pitest   ./gradlew :store:pitest (mutation score of the plain classes)
// The screens (StoreActivity, the views) compile in the app build of every model (apps/store/app.layers).
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
val api = lumen.core("lumen-module-api").resolve("src")
val json = lumen.core("lumen-json").resolve("src")

sourceSets.main {
    java {
        srcDirs(src, api, json, lumen.core("lumen-core").resolve("src"))
        include("org/lumen/store/Catalog.java", "org/lumen/store/CatalogSig.java", "org/lumen/store/Access.java",
            "org/lumen/store/StoreView.java", "org/lumen/store/CoreUpdate.java", "org/lumen/store/Shelf.java",
            "org/lumen/store/ShelfFocus.java", "org/lumen/store/Steps.java", "org/lumen/store/Actions.java",
            "org/lumen/store/RowPreview.java", "org/lumen/store/ArtFit.java", "org/lumen/store/Entitlement.java")
        include("org/lumen/moduleapi/Signers.java", "org/lumen/moduleapi/ModuleRows.java", "org/lumen/moduleapi/CoreProtocol.java", "org/lumen/json/Json.java")
        // what Core and the watchdog of the image say to each other
        include("org/lumen/core/CoreHealth.java")
    }
}

lumen.androidClasses(listOf(src, api, json) + listOf("lumen-ui", "lumen-icons", "lumen-privacy", "lumen-download").map { lumen.core(it).resolve("src") },
    "org/lumen/store/Engine.java", "org/lumen/store/InstallReceiver.java", "org/lumen/store/Restart.java")
val res = (listOf("lumen-ui", "lumen-icons", "lumen-common-strings").map(lumen::core) + lumen.moduleDir).map { it.resolve("res") }.toTypedArray()
lumen.resourceNames("org.lumen.store", *res)
lumen.resourceNames("org.lumen.icons", *res)

val manifests = lumen.manifests()
tasks.test {
    lumen.fileProperty(this, "lumen.manifests", manifests)
    lumen.readsTree(this, "keys/public/lumen-module.x509.pem", "keys/public/FINGERPRINTS.txt",
        // CoreUpdateTest: the image Core table, the watchdog of the image and what Android asks of the image
        "apps/store/core_permissions.tsv", "apps/store/AndroidManifest.xml",
        "platform/image/lumen_core_watch.sh", "platform/image/lumen_core_watch.rc", "platform/image/etc/sysconfig-nogms.xml",
        // ArtRowsTest: the picture of the app of the Store that is in this tree, against the Store's own check
        "apps/airplay/store/art.png", "apps/airplay/store/art.svg")
}

pitest {
    targetClasses = setOf("org.lumen.store.*")
}
