// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the MT9681 adapter on Gradle (docs/TESTING.md): ./gradlew :mt9681-aidl:check
// A test lies in the package of what it asks about.
//   test             JUnit 5 + Truth, plain classes against a vendor that loses or refuses calls:
//                    parts/zoom       Mt9681ZoomTest (the zoom screen), LensShiftTest (held arrows, counted steps, the ends), LensFollowTest (what the
//                                     picture of the lens shows), LensStepsTest and LensPulseTest (the network API)
//                    parts/pantilt    PanTiltMoveTest: the head
//                    parts/lensmemory LensMemoryTest: the stored positions of the lens; LensRestoreTest: the way back to one without the autofocus of the vendor
//                    parts/irislight  UnitLaserTablesTest: how far a unit may lower its light at f/5.5 and f/7, from its own laser tables (LaserTables);
//                                     LaserTableCopyTest: the step of the boot that copies them; IrisLightTest: which level goes out at each iris
//                    parts/uniformity, parts/darkscene, parts/serial   the two editors over the picture, the words of the serial port
//                    geometry         GeometryOwedTest: a page whose process died; GeometrySessionTest: what each page opens and closes; GeometrySequencesTest: the
//                                     resets, the placement, the level angles; MotorsTakenTest
//                    eye              EyeSequencesTest: the switch of the eye protection and its two copies
//                    model            ModelMenuTest: what a model takes from its tables; StockTablesTest: the tables of each model against its finished
//                                     menu; RealCinemaTest: the film mode in the feature file of a unit
//                    modules          RuntimeLightTest: the light that a module dims; ModuleFramesTest, ModuleDbleTest: the frames of the picture and the
//                                     dynamic black for the Store modules; VssBufferTest:
//                                     the buffer of the capture
//                    game             Mt9681GameStepsTest: the game mode as the stock player writes it
//                    picture          PictureHoldsTest: which settings of the picture are held for the user, and in which picture
//   robolectricTest  Mt9681Evening: the real menu of a model over a vendor that the test plays (hal/FakeVendor), down to the words of each call. On it,
//                    what the vendor gets for each row and in which order:
//                    picture          LightRowsTest (light level, Boost, iris, black), PictureModeTest, PictureSettingsTest, ColorPagesTest, DolbyAndImaxTest,
//                                     HeldPictureTest (what Lumen holds against the vendor's resets)
//                    display          Mt9681StereoTest, OptionsIn3dTest: 3D, and the options that hold only there
//                    source, cec      Mt9681HdmiRowsTest, Mt9681InputTest (the input on screen), Mt9681RelinkTest (lumen-hdmi/test/relink: every HDMI input
//                                     keeps the HDMI mode of its user), Mt9681CecTest
//                    audio            Mt9681SoundRowsTest (sound, high altitude), Mt9681PeqTest (when the curve of the equalizer goes out), Mt9681EarcTest
//                    panel            Mt9681ProjectionRowsTest (projection, keystone, angles), Mt9681MenuPagesTest, Mt9681GameMenuTest (its VRR rule), Mt9681SensorsTest
//                    parts            NarrowLightTest (the light at f/5.5 and f/7), DarkScenePageTest, SerialPageTest, SerialPortTest (what a command writes)
//                    game             Mt9681GameStyleTest: a style of the game menu and a reset in a game on every model; Mt9681ConsolesTest: an input marked as a console
//                    video            Mt9681FormatMarkTest: the cards of the video formats on the vendor's event, on every model
//                    power            Mt9681SleepPathTest, VendorSleepTest: how it sleeps; ScreenCallsTest (screen off, the cards of autofocus and auto keystone, the focus)
//                    eye              EyeCoverTest: what opens while the eye protection, the installer, another or an unknown app is in front; EyeCardTest: the
//                                     switch over the cover, and what it sends; EyeRowTest
//                    geometry         Mt9681CardsTest: the calls of the corners and the rotation, when a page may open, and how the lens stops; FocusPanelTest; FitGuideTest:
//                                     the hint window of the screen fit
//                    hal              VendorGuardTest: every call to the vendor (VendorDoors) with every number, on every model and firmware: what goes out and
//                                     what is refused before; VendorEventsTest: the callbacks of a vendor that starts, and of one that starts again
//                    modules          Mt9681ScreensaverTest: what the vendor gets for the light of a screensaver, when it is left alone, and what ends one;
//                                     DbleLevelTest: which level of the dynamic black a module of the Store hears
//                    sys              UiRateTest: the 120 Hz of Lumen Home on the images that have it
//                    Mt9681StartTest: what has to start before what; VendorRestartTest: the whole app over a vendor that starts again; Mt9681KeysTest,
//                    Mt9681VoiceTest: the keys; ForeignModelTest: a start on another model; Mt9681UpdateTest: what the app of an older image left
//                    Mt9681LiveMenusTest: the menu of every model of the family over the vendor, on each firmware: no row and no option is dead, and
//                    the picture mode has one name on the card, in its list and on its page
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

// the menu reaches into most of the shared modules, so the compiler takes what it needs of the whole app
val modules = listOf("apps/core", "vendors/xgimi/modules").flatMap { lumen.root.resolve(it).listFiles()!!.sorted() }
    .filter { it.resolve("module.conf").isFile }
val app = listOf(lumen.moduleDir) + lumen.projector + modules
val sources = app.map { it.resolve("src") }.filter { it.isDirectory }

lumen.classes("main", sources, "org/lumen/hal/GmpfModel.java", "org/lumen/menu/LensPulse.java", "org/lumen/menu/MenuProfile.java",
    *listOf("geometry/GeometryOwed", "geometry/GeometrySession", "geometry/ZoomSteps", "eye/EyeSequences", "game/GameWrites", "game/Mt9681GameSteps",
        "model/ModelRows", "model/RealCinema", "modules/DbleStrength", "modules/ModuleCaps", "modules/VssBuffer", "panel/Mt9681Rules", "picture/ColorSequences", "picture/ProPictureSequences",
        "parts/darkscene/SubtitleMask", "parts/irislight/IrisLight", "parts/lensmemory/LensRecall", "parts/pantilt/PanTiltShift",
        "parts/serial/SerialCommand", "parts/serial/SerialId", "parts/uniformity/ColorUniformityEditor", "parts/zoom/Mt9681Zoom")
        .map { "org/lumen/projector/$it.java" }.toTypedArray())

// the app from its process on. The optional parts are those of a test (parts/), which takes the ones of its model
lumen.androidClasses(sources + projectDir.resolve("parts"), "org/lumen/projector/App.java", "org/lumen/projector/BootReceiver.java",
    "org/lumen/projector/home/PanelRequestReceiver.java", "org/lumen/projector/power/OtaStateReceiver.java", "org/lumen/projector/setup/Mt9681SetupBridge.java",
    "org/lumen/projector/parts/*/*Part.java", "org/lumen/x50/projector/KeyReceiver.java", "org/lumen/x50/projector/SourceReceiver.java")

// the plain classes that move a motor, limit the light, guard the eyes or keep what the user has set. A setter with its check of the numbers is in VendorGuardTest
pitest {
    targetClasses = listOf("geometry.GeometryOwed", "geometry.GeometrySequences", "geometry.GeometrySession", "geometry.Keystone", "parts.lensmemory.", "parts.pantilt.", "parts.zoom.",
        "parts.irislight.", "eye.EyeSequences", "model.StockLight", "modules.DbleLease", "modules.DbleSwitch", "modules.RuntimeLight", "picture.PictureHolds", "game.Mt9681GameSteps")
        .map { "org.lumen.projector.$it*" }.toSet()
    targetTests = setOf("org.lumen.projector.*Test")
}

val res = app.map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray()
lumen.resourceNames("org.lumen.projector", *res)
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")

// the finished menu of every model, as the packages get it
val models = lumen.models()
val tables = lumen.root.resolve("apps/LumenProjector/test/java/org/lumen/projector/picture/ModelTables.java")
tasks.named<JavaCompile>("compileTestJava") { source(tables) }
tasks.named<Test>("test") {
    lumen.fileProperty(this, "projector.models", models)
    lumen.readsTree(this, "devices", "vendors/xgimi/lines", "vendors/xgimi/hal/mt9681-aidl/image")
}

// the tables of a made-up unit, the sound system of Android, the models with their menus in the window, and the vendor under them as a test plays it
tasks.named<JavaCompile>("compileRobolectricTestJava") {
    source(tables, "java/org/lumen/projector/parts/irislight/LaserTables.java",
        *listOf("gmpf/test/vendor/org/lumen/projector/LiveMenu.java", "gmpf/test/vendor/org/lumen/projector/Vendor.java", "aidl-gmpf/test/services/org/lumen/projector/FakeServices.java")
            .map { lumen.moduleDir.resolveSibling(it) }.toTypedArray())
}
sourceSets["robolectricTest"].java.srcDirs(listOf("support", "screen").map { lumen.core("lumen-menu").resolve("test/$it") } + lumen.core("lumen-hdmi").resolve("test/relink") + lumen.core("lumen-system").resolve("test/support"))
tasks.named<Test>("robolectricTest") {
    lumen.readsTree(this, "platform/image/lumen_legacy_names.tsv", "vendors/xgimi/platforms/mt9681/sensors.tsv", "vendors/xgimi/apps/eyeguard/AndroidManifest.xml", "devices", "vendors/xgimi/lines", "vendors/xgimi/hal-tables",
        "vendors/xgimi/hal/mt9681-aidl.features")
    lumen.fileProperties(this, mapOf("projector.models" to models, "lumen.models" to models))
}
