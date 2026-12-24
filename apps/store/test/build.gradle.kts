// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen Store host tests (docs/TESTING.md): ./gradlew :apps:store:check is the app build; the host tests are the
// project of this folder: ./gradlew :store:test
//   test     JUnit 5 + Truth (test/java): Catalog (formats 1 to 4, strict), CatalogSig, Access (visibility, offers, the
//            APK check), Entitlement (format 4 access: the signed per-unit token, entitled entries hidden and not
//            installed without one, no kernel part in an entitled APK), CoreUpdate (Lumen Core through the Store: kind
//            core, Core first, permissions, the image table
//            against the tree's Core manifests, the names the image's watchdog shares), the showcase (Shelf, ShelfFocus,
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
val control = lumen.core("lumen-control").resolve("src")

sourceSets.main {
    java {
        srcDirs(src, api, control)
        include("org/lumen/store/Catalog.java", "org/lumen/store/CatalogSig.java", "org/lumen/store/Access.java",
            "org/lumen/store/StoreView.java", "org/lumen/store/CoreUpdate.java", "org/lumen/store/Shelf.java",
            "org/lumen/store/ShelfFocus.java", "org/lumen/store/Steps.java", "org/lumen/store/Actions.java",
            "org/lumen/store/RowPreview.java", "org/lumen/store/ArtFit.java", "org/lumen/store/Entitlement.java")
        include("org/lumen/moduleapi/Signers.java", "org/lumen/moduleapi/ModuleRows.java", "org/lumen/control/vcontrol/Json.java")
    }
}

lumen.androidClasses(listOf(src, api, control) + listOf("lumen-ui", "lumen-icons", "lumen-privacy").map { lumen.core(it).resolve("src") },
    "org/lumen/store/Engine.java", "org/lumen/store/InstallReceiver.java")
val res = (listOf("lumen-ui", "lumen-icons", "lumen-common-strings").map(lumen::core) + lumen.moduleDir).map { it.resolve("res") }.toTypedArray()
lumen.resourceNames("org.lumen.store", *res)
lumen.resourceNames("org.lumen.icons", *res)

// the HB image's manifest patch: a data path of its model (devices/g0130) that the model's line holds (extends=)
val modelLine = Regex("(?m)^extends = '([^']+)'$").find(lumen.gsi.resolve("devices/g0130/model.toml").readText())!!.groupValues[1]

tasks.test {
    lumen.readsTree(this, "keys/public/lumen-module.x509.pem", "keys/public/FINGERPRINTS.txt",
        // CoreUpdateTest: the image Core table against the Core manifests it names, and what the watchdog shares
        "apps/store/core_permissions.tsv", "apps/LumenProjector/core/AndroidManifest.xml",
        "apps/LumenProjector/host/activity/AndroidManifest.xml", "devices/g0058/app/LumenProjector.manifest.xml",
        "devices/g0130/model.toml", "$modelLine/app/LumenProjector.manifest.diff", "devices/kd11cn/app/LumenProjector.manifest.diff",
        "platform/image/lumen_core_watch.sh", "platform/image/lumen_core_watch.rc",
        "apps/core/lumen-core/src/org/lumen/core/CoreHealth.java", "platform/image/etc/sysconfig-nogms.xml",
        "apps/store/AndroidManifest.xml", "apps/store/assets/lumen_store/catalog_url.txt",
        // ArtRowsTest: the art every Store module of the tree ships with, against the Store's own check
        *listOf("apps/airplay", "apps/modules/auto3d", "apps/modules/black-frame", "apps/modules/clipguard",
            "apps/modules/dynamic-light", "apps/modules/lumen-hdr", "apps/modules/mcpcm", "apps/modules/modes3d",
            "apps/modules/netapi", "apps/modules/soundinfo").flatMap { listOf("$it/store/art.png", "$it/store/art.svg") }.toTypedArray())
}

pitest {
    targetClasses = setOf("org.lumen.store.*")
}
