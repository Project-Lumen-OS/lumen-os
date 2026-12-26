// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-system host tests (docs/TESTING.md): ./gradlew :lumen-system:check
//   test             JUnit 5 + Truth (test/java): the ways to a settings screen, the rules of the hotspot, the choices of the screensaver, when the
//                    final install writes
//   robolectricTest  over the settings and the package manager of Android 14 (test/robolectric): the rows Start after and Show of the
//                    screensaver, Colour vision, Animation speed, the idle time, the names of the preferences of older images, and
//                    who gets a request to the projector app, which apps serve by a setting, when the first setup is over and who may say so
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = listOf(lumen.moduleDir.resolve("src"))
fun names(vararg classes: String) = classes.map { "org/lumen/system/$it.java" }.toTypedArray()

lumen.classes("main", src, *names("FinalInstall", "HotspotProblem", "HotspotRules", "ScreensaverShow", "SettingsPage", "SystemIntent"))
lumen.androidClasses(src, *names("AnimationSpeed", "ColourVision", "FirstSetup", "HomeApp", "LegacyPrefs", "ProjectorApp", "ScreensaverDelay", "ScreensaverDreams", "ServingApps", "SetupWizard", "SystemPages", "UnitModel"))

tasks.named<Test>("robolectricTest") { lumen.readsTree(this, "platform/image/lumen_legacy_names.tsv",
    *lumen.root.resolve("vendors").listFiles()!!.map { "vendors/${it.name}/vendor.conf" }.filter { lumen.root.resolve(it).isFile }.sorted().toTypedArray()) }
