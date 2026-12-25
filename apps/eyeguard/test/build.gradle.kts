// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of LumenEyeGuard as it is installed, both halves of it (docs/TESTING.md): ./gradlew :eyeguard:check
//   robolectricTest  on Android 14 without a device (test/robolectric), the app below and Android's answers given by Stage:
//     CoverTest      the windows over the picture: which one is wanted, late starts, Home, what happens to the app below
//     WatchTest      the whole app on an RS30 with a vendor service: a person near the lens, a blank, the switch
//     NoticeTest     what the user is told, in every language, and the dialog when the cover fails
// The rules alone (what is armed, when the picture is covered) are plain Java: vendors/xgimi/apps/eyeguard/test.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val halves = listOf("apps/eyeguard/src", "vendors/xgimi/apps/eyeguard/src").map(lumen.gsi::resolve)
lumen.androidClasses(halves + listOf("lumen-ui", "lumen-eye", "lumen-hal").map { lumen.core(it).resolve("src") },
    "org/lumen/x50/eyeguard/App.java", "org/lumen/x50/eyeguard/BootReceiver.java")
lumen.resourceNames("org.lumen.x50.eyeguard", lumen.moduleDir.resolve("res"), lumen.core("lumen-eye").resolve("res"))

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "eyeguard.manifest", lumen.moduleDir.resolve("AndroidManifest.xml"))
    lumen.fileProperty(this, "eyeguard.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "eye.res", lumen.core("lumen-eye").resolve("res"))
}
