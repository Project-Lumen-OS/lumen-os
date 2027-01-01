// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the MT9681 adapter on Gradle (docs/TESTING.md): ./gradlew :mt9681-aidl:check
// A test lies in the package of what it asks about.
//   test             JUnit 5 + Truth, plain classes against a vendor that loses or refuses calls:
//                    parts/zoom       Mt9681ZoomTest (the zoom screen), LensShiftTest (held arrows, counted steps, the ends), LensFollowTest (what the
//                                     picture of the lens shows), LensStepsTest and LensPulseTest (the network API)
//                    parts/pantilt    PanTiltMoveTest: the head
//                    parts/lensmemory Mt9681LensTest: what the vendor gets when Lumen puts a stored position of the lens back
//                    parts/irislight  UnitLaserTablesTest: how far a unit may lower its light at f/5.5 and f/7, from its own laser tables (LaserTables);
//                                     LaserTableCopyTest: the step of the boot that copies them; IrisLightTest: which level goes out at each iris
//                    parts/uniformity, parts/darkscene   the two editors over the picture
//                    geometry         GeometryOwedTest: a page whose process died; GeometrySessionTest: what each page opens and closes; GeometrySequencesTest: the
//                                     resets, the placement, the level angles; MotorsTakenTest
//                    eye              EyeSequencesTest: the switch of the eye protection and its two copies
//                    model            ModelMenuTest: what a model takes from its tables; StockTablesTest: the tables of each model against its finished
//                                     menu; RealCinemaTest: the film mode in the feature file of a unit
//                    modules          RuntimeLightTest: the light that a module dims; ModuleFramesTest, ModuleDbleTest: the frames of the picture and the
//                                     dynamic black for the Store modules; StateLogTest: what the log says of both; VssBufferTest:
//                                     the buffer of the capture
//                    game             Mt9681GameStepsTest: the game mode as the stock player writes it
//                    picture          PictureHoldsTest: which settings of the picture are held for the user, and in which picture
//   robolectricTest  Mt9681Evening: the real menu of a model over a vendor that the test plays (hal/FakeVendor), down to the words of each call. On it,
//                    what the vendor gets for each row and in which order:
//                    picture          LightRowsTest (light level, Boost, iris, black), PictureModeTest, PictureSettingsTest, ColorPagesTest, DolbyAndImaxTest,
//                                     HeldPictureTest (what Lumen holds against the vendor's resets), IrisFormatTest (one iris for SDR and one for HDR)
//                    display          Mt9681StereoTest, OptionsIn3dTest: 3D, and the options that hold only there
//                    source, cec      Mt9681HdmiRowsTest, Mt9681InputTest (the input on screen), Mt9681RelinkTest (lumen-hdmi/test/relink: every HDMI input
//                                     keeps the HDMI mode of its user), Mt9681CecTest
//                    audio            Mt9681SoundRowsTest (sound, high altitude), Mt9681PeqTest (when the curve of the equalizer goes out), Mt9681EarcTest
//                    panel            Mt9681ProjectionRowsTest (projection, keystone, angles), Mt9681MenuPagesTest, Mt9681GameMenuTest (its VRR rule), Mt9681SensorsTest,
//                                     Mt9681SignalReaderTest (the film of an app in the signal panel)
//                    parts            NarrowLightTest (the light at f/5.5 and f/7), DarkScenePageTest, SerialPageTest, SerialConsoleTest (what a command writes)
//                    game             Mt9681GameStyleTest: a style of the game menu and a reset in a game on every model; Mt9681ConsolesTest: an input marked as a console
//                    video            Mt9681FormatMarkTest: the cards of the video formats on the vendor's event, on every model
//                    power            Mt9681SleepPathTest, VendorSleepTest: how it sleeps; ScreenCallsTest (screen off, the cards of autofocus and auto keystone, the focus)
//                    eye              EyeCoverTest: what opens while the eye protection, the installer, another or an unknown app is in front; EyeCardTest: the
//                                     switch over the cover, and what it sends; EyeRowTest
//                    geometry         Mt9681CardsTest: the calls of the corners and the rotation, when a page may open, and how the lens stops; FocusPanelTest; FitGuideTest:
//                                     the hint window of the screen fit
//                    hal              VendorGuardTest: every call to the vendor (VendorDoors) with every number, on every model and firmware: what goes out and
//                                     what is refused before; VendorEventsTest: the callbacks of a vendor that starts, and of one that starts again
//                    Mt9681HeatTest   what the guard of the vendor over the heat says turns the projector off, and nothing else does; HeatOnScreenTest: the same over the whole app
//                                     (WholeApp), with the warning and the word of the next start in the activity of the menu
//                    modules          Mt9681ScreensaverTest: what the vendor gets for the light of a screensaver, when it is left alone, and what ends one;
//                                     DimmedLightTest: the Boost and the iris in the middle of a dim of an add-on;
//                                     LentDbleTest: the dynamic black that an add-on holds off comes back in every picture, beside 3D and the held values;
//                                     DbleLevelTest: which level of the dynamic black a module of the Store hears; FanFamilyTest: the fans;
//                                     GlassesFamilyTest: what the engine of the Bluetooth 3D glasses hears, and that only a calibrated model has one
//                    sys              UiRateTest: the 120 Hz of Lumen Home on the images that have it
//                    Mt9681StartTest: what has to start before what; VendorRestartTest: the whole app over a vendor that starts again; Mt9681KeysTest,
//                    Mt9681VoiceTest: the keys; ForeignModelTest: a start on another model; Mt9681UpdateTest: what the app of an older image left
//                    RecentsActivityTest: the long press of Home; ProjectorRemoteHostTest: what of the remote module may lie over the picture, both under the cover for the eyes,
//                    which is an app of its own here
//                    Mt9681LiveMenusTest: the menu of every model of the family over the vendor, on each firmware: no row and no option is dead, and
//                    the picture mode has one name on the card, in its list and on its page
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

lumen.app("LumenProjector", "g0111")

// the plain classes that move a motor, limit the light, guard the eyes or keep what the user has set. A setter with its check of the numbers is in VendorGuardTest
pitest {
    targetClasses = listOf("geometry.GeometryOwed", "geometry.GeometrySequences", "geometry.GeometrySession", "geometry.Keystone", "parts.lensmemory.", "parts.pantilt.", "parts.zoom.",
        "parts.irislight.", "eye.EyeSequences", "model.StockLight", "modules.DbleLease", "modules.DbleSwitch", "modules.RuntimeLight", "picture.PictureHolds", "game.Mt9681GameSteps")
        .map { "org.lumen.projector.$it*" }.toSet()
    targetTests = setOf("org.lumen.projector.*Test")
}

// the tables of the models, as the tests of the projector app read them
for (set in listOf("test", "robolectricTest")) lumen.file("apps/LumenProjector/test/java/org/lumen/projector/picture/ModelTables.java", set = set)

// the finished menu of every model, as the packages get it
val models = lumen.models()
tasks.named<Test>("test") {
    lumen.fileProperty(this, "projector.models", models)
    lumen.readsTree(this, "devices", "vendors/xgimi/lines", "vendors/xgimi/hal/mt9681-aidl/image")
}

// the tables of a made-up unit, and the vendor under the menu as a test plays it
lumen.file("vendors/xgimi/hal/mt9681-aidl/test/java/org/lumen/projector/parts/irislight/LaserTables.java", "vendors/xgimi/hal/gmpf/test/vendor/org/lumen/projector/LiveMenu.java",
    "vendors/xgimi/hal/gmpf/test/vendor/org/lumen/projector/Vendor.java", "vendors/xgimi/hal/gmpf/test/vendor/org/lumen/projector/StockCalls.java", "vendors/xgimi/hal/gmpf/test/vendor/org/lumen/projector/HeatQuestions.java", "vendors/xgimi/hal/aidl-gmpf/test/services/org/lumen/projector/FakeServices.java", set = "robolectricTest")
// The optional parts are those of a test (parts/), which takes the ones of its model: they stand in front of those of the app.
sourceSets["robolectricTest"].java.srcDirs(listOf("parts") + listOf("support", "screen").map { lumen.core("lumen-menu").resolve("test/$it") } + lumen.core("lumen-hdmi").resolve("test/relink") + lumen.core("lumen-system").resolve("test/support"))
tasks.named<Test>("robolectricTest") {
    lumen.readsTree(this, "platform/image/lumen_legacy_names.tsv", "vendors/xgimi/platforms/mt9681/sensors.tsv", "vendors/xgimi/apps/eyeguard/AndroidManifest.xml", "devices", "vendors/xgimi/lines", "vendors/xgimi/hal-tables",
        "vendors/xgimi/hal/mt9681-aidl.features", "vendors/xgimi/heat_events.tsv")
    lumen.fileProperties(this, mapOf("projector.models" to models, "lumen.models" to models))
}
