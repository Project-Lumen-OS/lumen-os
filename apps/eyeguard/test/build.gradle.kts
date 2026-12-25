// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of LumenEyeGuard as it is installed, both halves of it (docs/TESTING.md): ./gradlew :eyeguard:check
//   test             JUnit 5 + Truth (test/java), the rules without Android: DeviceTest (on which projector), HandshakeTest (what the vendor
//                    hears in a boot), DetectorTest, StockSwitchTest and ArmedTest (whether somebody looks for people), NuiStateTest (whether
//                    the mask can be drawn), GuardTest and EnforceTest (when the picture is covered and comes back, and what the user is told),
//                    LogPaceTest; ManifestTest: what Android is told of the app
//   robolectricTest  on Android 14 without a device (test/robolectric), the app below and Android's answers given by Stage:
//     CoverTest      the windows over the picture: which one is wanted, late starts, Home, what happens to the app below
//     X50WatchTest   the whole app on an X50 Ultra with a vendor service, a detector and the drawer of the mask, from the boot on
//     WatchTest      the same on an RS30: a person near the lens, a blank, the switch
//     NoticeTest     what the user is told, in every language, and the dialog when the cover fails
//   pitest           ./gradlew :eyeguard:pitCheck (the rules)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

val halves = listOf("apps/eyeguard/src", "vendors/xgimi/apps/eyeguard/src").map(lumen.gsi::resolve)
lumen.classes("main", halves + lumen.core("lumen-hal").resolve("src"),
    *listOf("Armed", "Detector", "Device", "Enforce", "Guard", "Handshake", "LogPace", "NuiState", "PersonCard", "StockSwitch").map { "org/lumen/x50/eyeguard/$it.java" }.toTypedArray())

val manifests = lumen.manifests()
tasks.test { lumen.fileProperty(this, "lumen.manifests", manifests) }

pitest {
    targetClasses = setOf("org.lumen.x50.eyeguard.*")
}

lumen.androidClasses(halves + listOf("lumen-ui", "lumen-eye", "lumen-hal").map { lumen.core(it).resolve("src") },
    "org/lumen/x50/eyeguard/App.java", "org/lumen/x50/eyeguard/BootReceiver.java")
lumen.resourceNames("org.lumen.x50.eyeguard", lumen.moduleDir.resolve("res"), lumen.core("lumen-eye").resolve("res"))

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "eyeguard.manifest", lumen.moduleDir.resolve("AndroidManifest.xml"))
    lumen.fileProperty(this, "eyeguard.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "eye.res", lumen.core("lumen-eye").resolve("res"))
}
