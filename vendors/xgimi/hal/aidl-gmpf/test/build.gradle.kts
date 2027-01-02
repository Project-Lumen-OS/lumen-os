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
//                    AidlLiveMenusTest (gmpf/test/robolectric LiveMenus): the menu of every model over the vendor: no row and no option is
//                    dead, and the picture mode has one name on the card, in its list and on its page. The marks of HDR10 and HLG too
//                    ConsoleRowsTest (there too): the rows of the consoles in the menu
//                    GamePrefsTest (there too): the settings for consoles as an older version left them
//                    AidlGameTest (gmpf/test/robolectric GameDoorsTrace): a speed of the game mode from the projector menu and the game menu
//                    AidlRelinkTest (gmpf/test/robolectric RelinkTrace, lumen-hdmi/test/relink): every HDMI input keeps the HDMI mode of its user
//                    AidlPictureTraceTest (gmpf/test/robolectric PictureTrace): the resets and the styles of the game picture on every model
//                    AidlPictureTest: the names and the values of the picture modes and colour temperatures
//                    AidlGuardTest (gmpf/test/vendor SetterGuard): what a setter sends for every number, and nothing for a feature that is off
//                    AidlHeatTest (gmpf/test/robolectric HeatSession, gmpf/test/vendor HeatQuestions): what the guard of the vendor over the heat says turns the projector off, and nothing else does, over the start of the app as the family has it
//                    AidlEyeTest (gmpf/test/robolectric EyeEvenings): somebody in front of the lens, with both kinds of detectors
//                    AidlEcoTest: power saving, which the two Z6X have, on the Z6X Pro Flagship
//                    AidlLightTest: who changes the level of the light beside the menu, and that nobody does where the stock has no such setting
//                    AidlSensorsTest: the sensors; AidlZoomTest, AidlRotationTest: the calls of the zoom and the rotation
//                    hal/AidlFeaturesTest: what each model of the line has
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

lumen.app("LumenProjector", "g0130")

// the vendor raises the light for 3D and leaves it there: this class gives the level of the user back
pitest { targetClasses = setOf("org.lumen.projector.display.RuntimeStereo*") }

sourceSets["robolectricTest"].java.srcDirs(listOf("gmpf/test/robolectric", "gmpf/test/vendor", "gmpf/test/eyes", "aidl-gmpf/test/services").map { lumen.moduleDir.resolveSibling(it) })

// the models with their finished menus, and the menu in its window
sourceSets["robolectricTest"].java.srcDirs(listOf("support", "screen").map { lumen.core("lumen-menu").resolve("test/$it") } + lumen.core("lumen-hdmi").resolve("test/relink") + lumen.core("lumen-system").resolve("test/support"))

val models = lumen.models()

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "lumen.models", models)
    lumen.readsTree(this, "platform/image/lumen_legacy_names.tsv", "vendors/xgimi/lines/hb/sensors.tsv", "devices/g0113", "devices/g0130/hal", "devices/g0147", "vendors/xgimi/hal/aidl-gmpf/test/menu", "vendors/xgimi/hal-tables/gmpf-aidl", "devices/g0130/image/hb_lumen_prop.txt", "vendors/xgimi/hal/aidl-gmpf/test/features", "vendors/xgimi/heat_events.tsv")
}
