// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the AIDL gmpf adapter (Z9X HB) on Gradle (docs/TESTING.md): ./gradlew :aidl-gmpf:check
//   test             RuntimeStereoTest: 3D for Lumen Core, against a vendor that behaves as the live one
//                    ColorSpaceRuleTest: when the colour space can be changed
//   robolectricTest  AidlSessionTest: the HAL session of the app over made-up gmpf services, every call and its time
//                    TimerFadeTest (gmpf/test/robolectric): the last 20 seconds of the sleep timer
//                    GmpfStartTest (there too): what has to start before what; FormatMarkTest (there too): the marks of HDR10+ and of the
//                    Dolby sound; StrGateTest (there too): what keeps it out of the deep sleep, and StrNoticeTest: what the user hears of it
//                    AidlMenuTest: every row of the menu, recorded in menu/: what it shows, refuses, asks and sends
//                    DreamDefaultsOnceTest (gmpf/test/robolectric): the time until the screensaver, and the choice of the user
//                    AidlLiveMenusTest (gmpf/test/robolectric LiveMenus): the menu of both models over the vendor: no row and no option is
//                    dead, and the picture mode has one name on the card, in its list and on its page
//                    ConsoleRowsTest (there too): the rows of the consoles in the menu
//                    GamePrefsTest (there too): the settings for consoles as an older version left them
//                    AidlGameTest (gmpf/test/robolectric GameDoorsTrace): a speed of the game mode from the projector menu and the game menu
//                    AidlRelinkTest (gmpf/test/robolectric RelinkTrace, lumen-hdmi/test/relink): every HDMI input keeps the HDMI mode of its user
//                    AidlPictureTraceTest (gmpf/test/robolectric PictureTrace): the resets and the styles of the game picture on every model
//                    AidlPictureTest: the names and the values of the picture modes and colour temperatures
//                    AidlGuardTest (gmpf/test/vendor SetterGuard): what a setter sends for every number, and nothing for a feature that is off
//                    AidlEyeTest (gmpf/test/robolectric EyeEvenings): somebody in front of the lens, with both kinds of detectors
//                    AidlEcoTest: power saving on the Z6X Pro Flagship
//                    AidlSensorsTest: the sensors; AidlZoomTest, AidlRotationTest: the calls of the zoom and the rotation
//                    hal/AidlFeaturesTest: what each model of the line has
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

// the session reaches the focus card, the keystone screens and the menu, so the compiler takes what it needs of the whole app
val modules = listOf("apps/core", "vendors/xgimi/modules").flatMap { lumen.root.resolve(it).listFiles()!!.sorted() }
    .filter { it.resolve("module.conf").isFile }
val app = lumen.projector
val adapter = listOf("gmpf-base", "gmpf", "aidl-gmpf").map { lumen.moduleDir.resolveSibling(it) } + lumen.root.resolve("vendors/xgimi/lines/hb/app/parts")
lumen.androidClasses((adapter + app + modules).map { it.resolve("src") }.filter { it.isDirectory }, "org/lumen/projector/HalController.java", "org/lumen/projector/App.java",
    "org/lumen/projector/power/PowerPolicy.java",
    "org/lumen/projector/panel/GmpfSensorReader.java", "org/lumen/projector/power/StrNoticeRules.java",
    "org/lumen/projector/dream/Screensaver.java", "org/lumen/projector/game/ConsoleRows.java")
lumen.resourceNames("org.lumen.projector", *(modules + app + adapter).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")
lumen.classes("main", listOf("vendors/xgimi/hal/aidl-gmpf/src", "apps/LumenProjector/parts/quick-3d/src", "apps/core/lumen-core/src", "apps/core/lumen-menu/src",
    "apps/core/lumen-module-api/src", "apps/core/lumen-netapi/src").map(lumen.root::resolve), "org/lumen/projector/display/RuntimeStereo.java",
    "org/lumen/projector/panel/ColorSpaceRule.java")
// the vendor raises the light for 3D and leaves it there: this class gives the level of the user back
pitest { targetClasses = setOf("org.lumen.projector.display.RuntimeStereo*") }
sourceSets["robolectricTest"].java.srcDirs(listOf("gmpf/test/robolectric", "gmpf/test/vendor", "gmpf/test/eyes", "aidl-gmpf/test/services").map { lumen.moduleDir.resolveSibling(it) })
// the models with their finished menus, and the menu in its window
sourceSets["robolectricTest"].java.srcDirs(listOf("support", "screen").map { lumen.core("lumen-menu").resolve("test/$it") } + lumen.core("lumen-hdmi").resolve("test/relink") + lumen.core("lumen-system").resolve("test/support"))

val models = lumen.models()
tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "lumen.models", models)
    lumen.readsTree(this, "platform/image/lumen_legacy_names.tsv", "vendors/xgimi/lines/hb/sensors.tsv", "devices/g0130/hal", "devices/g0147/hal", "vendors/xgimi/hal/aidl-gmpf/test/menu", "devices/g0130/research/aidl_codes.tsv", "devices/g0130/image/hb_lumen_prop.txt", "vendors/xgimi/hal/aidl-gmpf/test/features")
}
