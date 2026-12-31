// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the HIDL gmpf adapter (Z9X, RS 20 line) on Gradle (docs/TESTING.md): ./gradlew :hidl-gmpf:check
//   test             PanelRulesTest: what the stock refuses
//                    StockLibraryTest: which library of the vendor lets a call go out
//                    BoostRulesTest, LampRulesTest, DreamDefaultsTest and RecentCountTest (gmpf/test/java): the Boost of the user and of a picture
//                    mode; which light level is Lumen's own; which screensaver an update replaces; how often something happened lately
//   robolectricTest  HidlSessionTest: the HAL session of the app over a made-up IGmpf, every call and its time
//                    TimerFadeTest (gmpf/test/robolectric): the last 20 seconds of the sleep timer
//                    ConsoleRowsTest (there too): the rows of the consoles in the menu
//                    GamePrefsTest (there too): the settings for consoles as an older version left them
//                    GmpfStartTest (there too): what has to start before what; FormatMarkTest: the marks of HDR10+ and of the Dolby sound
//                    StandbyTraceTest: the standby, every call to the light and to Android with its time;
//                    StrGateTest (gmpf/test/robolectric): what keeps a projector out of the deep sleep
//                    StandbyStateTest: what others hear of it; BootDarkTest: which boot is powered off again
//                    DreamDefaultsOnceTest (gmpf/test/robolectric): the time until the screensaver, and the choice of the user
//                    HidlMenuTest: every row of the menu, recorded in menu/: what it shows, refuses, asks and sends
//                    HidlLiveMenusTest (gmpf/test/robolectric LiveMenus): the menu of every model of the family over the vendor: no row and no
//                    option is dead, and the picture mode has one name on the card, in its list and on its page. The marks of HDR10 and HLG too
//                    HidlGameTest (gmpf/test/robolectric GameDoorsTrace): a speed of the game mode from the projector menu and the game menu
//                    HidlRelinkTest (gmpf/test/robolectric RelinkTrace, lumen-hdmi/test/relink): every HDMI input keeps the HDMI mode of its user
//                    HidlPictureTraceTest (gmpf/test/robolectric PictureTrace): the resets and the styles of the game picture on every model
//                    HidlPictureTest: the names and the values of the picture modes and colour temperatures
//                    HidlStereoTest: the stock's 3D over the same IGmpf
//                    MotorControllerTest: the focus motor, also as the Play 6 drives it
//                    HidlEqualizerTest, audio/PeqProfileTest, panel/PeqPageTest: the equalizer: its writes, its curves, its page
//                    HidlGuardTest (gmpf/test/vendor SetterGuard): what a setter sends for every number
//                    GmpfFeatureListTest (gmpf/test/robolectric): whether the light of a model has a step for the Boost, and whether its stock asks before the ceiling
//                    LentLightTest: the light that Lumen lowers for a screensaver and before the end of the sleep timer, and gives back
//                    HidlHeatTest (gmpf/test/robolectric HeatSession, gmpf/test/vendor HeatQuestions): what the guard of the vendor over the heat says turns the projector off, and nothing else does, over the start of the app as the family has it
//                    HidlEyeTest (gmpf/test/robolectric EyeEvenings): somebody in front of the lens, with both kinds of detectors
//                    HidlAnglesTest: the level angles and the keystone that waits for them, the fans for thin air
//                    HidlLensMemoryTest: the stored positions of the lens of the T10, and what waits while it goes to one
//                    HidlSensorsTest: the sensors; HidlCornersTest, HidlZoomTest, HidlRotationTest: the calls of the four corners, the zoom and the rotation
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

lumen.app("LumenProjector", "g0082")
// the part that the T10 alone has, beside those of the Z9X
lumen.with("apps/LumenProjector/parts/lens-memory", "vendors/xgimi/hal/gmpf-parts/lens-memory")

sourceSets["test"].java.srcDir(lumen.moduleDir.resolveSibling("gmpf/test/java"))

// the plain rules of what the stock refuses to the light, of the level of the user, and of the screensaver that the user chose
pitest {
    targetClasses = listOf("dream.DreamDefaults", "panel.BoostRules", "panel.PanelRules", "power.LampRules").map { "org.lumen.projector.$it*" }.toSet()
    targetTests = setOf("org.lumen.projector.*Test")
}

sourceSets["robolectricTest"].java.srcDirs(listOf("gmpf/test/robolectric", "gmpf/test/vendor", "gmpf/test/eyes", "hidl/test/robolectric").map { lumen.moduleDir.resolveSibling(it) })

// the models with their finished menus, and the menu in its window
sourceSets["robolectricTest"].java.srcDirs(listOf("support", "screen").map { lumen.core("lumen-menu").resolve("test/$it") } + lumen.core("lumen-hdmi").resolve("test/relink") + lumen.core("lumen-system").resolve("test/support"))

val models = lumen.models()

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "lumen.models", models)
    lumen.readsTree(this, "platform/image/lumen_legacy_names.tsv", "vendors/xgimi/lines/z9x/sensors.tsv", "devices/g0082/hal", "devices/g0092/hal", "devices/g0070/hal", "vendors/xgimi/lines/rs20/hal", "vendors/xgimi/hal/hidl-gmpf/test/menu", "vendors/xgimi/hal-tables/gmpf-hidl", "devices/g0130/image/hb_lumen_prop.txt", "vendors/xgimi/heat_events.tsv")
}
