// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the projector app on Gradle (docs/TESTING.md): ./gradlew :LumenProjector:check
//   test             JUnit 5 + Truth: the moving parts of the MT9681 family against a vendor that loses or refuses calls:
//                    Mt9681ZoomTest (the zoom screen), LensShiftTest (held arrows, counted steps, the ends), LensFollowTest (what the picture
//                    of the lens shows), LensStepsTest, LensPulseTest (the network API), PanTiltMoveTest (the head), GeometryOwedTest (a page whose
//                    process died), GeometrySessionTest (what each page of the geometry opens and closes)
//                    LensMemoryTest: the stored positions of the lens; LensRestoreTest: the way back to one without the autofocus of the vendor
//                    ColorUniformityTest, SubtitleMaskTest: two editors over the picture; SerialCommandTest: the words of the serial port;
//                    RealCinemaTest: the film mode in the feature file of a unit
//                    UnitLaserTablesTest: how far a unit may lower its light at f/5.5 and f/7, from its own laser tables (LaserTables);
//                    LaserTableCopyTest: the step of the boot that copies them
//                    ModuleFramesTest, ModuleDbleTest: the frames of the picture and the dynamic black for the Store modules; VssBufferTest: the
//                    buffer of the capture
//                    geometry (parts geometry, corners, zoom): the rules of keystone, zoom and motors, all plain Java; CornerSessionTest: the four corners against
//                    a projector that refuses, loses or changes them; ZoomSessionTest, ZoomStepsTest: the same for the zoom, with and without
//                    its screen
//                    StereoRunTest: 3D from the pick to the end of its video
//                    AkPatternSpecTest: the unit of the corners that the vendor reports for the auto keystone pattern; AkStepsTest, AkBoardsTest:
//                    its steps and its boards; AfAfterTest, AfTipsTest: what follows the autofocus, and the tip of a slow one
//                    EarcRulesTest: the output of an eARC soundbar; VideoFormatRulesTest: the tips and the logos of the video formats;
//                    StrPrepareTest: one deep sleep after the other
//                    TileActionTest: when a tile of Lumen Home is not run; ManifestTest: what each app declares for the menu and for
//                    older images
//                    ModelMenuTest: what the MT9681 projectors take from the tables of their model; StockTablesTest: the tables of each
//                    of them against its finished menu; PartsTest: the optional parts that the recipe of a family takes are the
//                    ones that its class Parts names
//                    game (parts game-mode, game-items): the rules of the game mode against vendors that record their calls; GameWritesTest: what each
//                    family is sent for a speed and for the items of the game menu, and that the light never waits for it;
//                    GameHoldTest: evenings with a console, a player, two inputs and a process that dies; GameSessionTest: when the
//                    game mode of each kind of projector starts and ends by itself; GameKeepTest: what it gets back after a start;
//                    GameStylesTest: the picture settings under a style of the game menu; PictureResetsTest: what a reset leaves behind, in a game
//                    and outside of one, on each family
//                    picture: the picture modes of every model against its finished menu; panel: the menu rules of the three
//                    gmpf families (HidlStock and AidlStock on GmpfRules, GmpfTables, Play6MenuGates); audio: the rules of the sound settings
//   robolectricTest  VideoCardsTest (test/robolectric): the cards of a video format start as they are drawn; Mt9681FormatMarkTest: on the vendor's
//                    event, on every model of the MT9681 family
//                    EyeKeysTest: the keys while the eye protection window is up; LevelLoanTest: the light level that a page of
//                    the Play 6 borrows
//                    GameMenuIoTest: the values of the game menu on their way to the vendor and back; Mt9681GameMenuTest: its VRR rule
//                    Mt9681GameStyleTest: a style of the game menu and a reset in a game on every model of the MT9681 family;
//                    StyleTableTest: the styles in a picture database like the vendor's
//                    PlacementRowsTest: the rows Projection and Rear projection against a gmpf vendor
//                    KeyOrderTest: which key does what on every projector, and what may stop it first; AppTest: the one process of every
//                    projector app, from its start to the display and the language; InstallGuardTest: when the final install writes; dsuinstall/InstallWordTest: the word of
//                    the installer in the three apps
//                    EyeCoverTest, Mt9681KeysTest: what opens on the MT9681 family, and with which key, while the eye protection, the
//                    installer, another or an unknown app is in front; EyeCardTest: the switch over the cover, and what it sends
//                    Mt9681StartTest: what has to start before what on the MT9681 family; SerialPortTest: what a command of its
//                    serial port writes; Mt9681SleepPathTest: how it sleeps; Mt9681MenuPagesTest: its own page;
//                    ProjectorRemoteHostTest: what of the remote module may lie over the picture, and who hears of a remote
//                    VendorEventsTest: the callbacks of the vendor that starts, and of one that starts again
//                    VendorGuardTest: every call to the vendor of the MT9681 family (VendorDoors) with every number, on every model and firmware:
//                    what goes out and what is refused before; ForeignModelTest: a start on another model; Mt9681SensorsTest: its sensors
//                    ModuleMenuRowsTest: the rows of a Store module in a menu that is built again
//                    HudSwitchTest: the switch of the module Picture HUD, from its row to the line over the picture
//                    OwedStoreTest: the closes owed to the vendor on disk, also those of an older version
//                    power/: the remote's power key, the power actions and the sleep timer over a projector that the test plays
//                    Mt9681CardsTest: the calls of the corners and the rotation of the MT9681 family, when its pages may open, and how its lens
//                    stops; FocusPanelTest: its manual focus
//                    CornerPanelTest, RotatePanelTest, FocusCardTest, ZoomPanelTest: the keys of these cards on every projector
//                    CornerViewTest, ZoomStageTest: their pictures and words in every language
//                    Mt9681LiveMenusTest: the menu of every model of the family over the vendor, on each firmware: no row and no option is dead,
//                    and the picture mode has one name on the card, in its list and on its page
//                    Mt9681Evening: the real menu of a model over a vendor that the test plays (FakeVendor), down to the words of each call.
//                    On it, what the vendor gets for each row and in which order: LightRowsTest (light level, Boost, iris, black),
//                    NarrowLightTest (the light at f/5.5 and f/7), PictureModeTest, PictureSettingsTest, ColorPagesTest,
//                    DarkScenePageTest, DolbyAndImaxTest, HeldPictureTest and OptionsIn3dTest (what Lumen holds against the vendor's
//                    resets), Mt9681StereoTest, Mt9681HdmiRowsTest, Mt9681InputTest (the input on screen), Mt9681RelinkTest (lumen-hdmi/test/relink:
//                    every HDMI input keeps the HDMI mode of its user), Mt9681ProjectionRowsTest (projection, keystone,
//                    angles), EyeRowTest, Mt9681SoundRowsTest (sound, high altitude), Mt9681EarcTest, Mt9681CecTest, SerialPageTest,
//                    ScreenCallsTest (screen off, the cards of autofocus and auto keystone, the focus)
//                    UiRateTest: the 120 Hz of Lumen Home on the images that have it
//                    Mt9681VoiceTest: the mic key of the MT9681 family; RecentsActivityTest: the long press of Home; HomeRowsTest: the home
//                    screen and the recent apps in the menu; CastOffTest: Google's Cast receiver
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val modules = listOf("apps/core", "vendors/xgimi/modules").flatMap { lumen.gsi.resolve(it).listFiles()!!.sorted() }
    .filter { it.resolve("module.conf").isFile }
val plain = modules.map { it.resolve("src") }.filter { it.isDirectory }
val app = lumen.projector.map { it.resolve("src") }.filter { it.isDirectory }

// the sequences of the MT9681 family name its picture and HDMI tables, which are in the shared modules
lumen.classes("main", app + lumen.gsi.resolve("vendors/xgimi/hal/mt9681-aidl/src") + plain, "org/lumen/menu/LensPulse.java",
    *listOf("GeometryOwed", "LensFollow", "LensHold", "PanTiltMove", "Sequences", "PanTiltShift", "Mt9681Zoom")
        .map { "org/lumen/x50/projector/$it.java" }.toTypedArray(),
    *listOf("CornerSession", "GeometryOwner", "HeldMotor", "OwedCalls", "Placement", "Way", "ZoomScale", "ZoomSession", "ZoomSteps").map { "org/lumen/projector/geometry/$it.java" }.toTypedArray(),
    "org/lumen/projector/home/TileAction.java", "org/lumen/projector/display/StereoRun.java",
    *listOf("AfAfter", "AfTips", "ak/AkBoards", "ak/AkPatternSpec", "ak/AkSteps", "cec/EarcRules", "power/StrPrepare",
        "video/VideoFormatRules").map { "org/lumen/projector/$it.java" }.toTypedArray())

tasks.named<Test>("test") {
    lumen.readsTree(this,
        "apps/home/AndroidManifest.xml", "apps/tvinput/AndroidManifest.xml", "apps/store/AndroidManifest.xml", "apps/updater/AndroidManifest.xml",
        "devices/g0058/apps/updater/AndroidManifest.xml")
}

// the rules of the game mode
lumen.classes("main", app + listOf("vendors/xgimi/hal/gmpf/src", "vendors/xgimi/hal/gmpf-base/src", "apps/core/lumen-menu/src").map(lumen.gsi::resolve),
    *listOf("GameState", "GameHold", "GameKeep", "GameSession", "GameTypeAuto", "GameSwitch").map { "org/lumen/projector/game/$it.java" }.toTypedArray())

// when a sound setting is written again, and how often an absent audio policy is asked
lumen.classes("main", listOf("vendors/xgimi/hal/hidl-gmpf/src", "vendors/xgimi/hal/gmpf-base/src").map(lumen.gsi::resolve),
    *listOf("AudioPortRules", "EqWrite", "WakeReapply").map { "org/lumen/projector/audio/$it.java" }.toTypedArray())

// the picture modes and the menu rules of the gmpf families
lumen.classes("main", app + listOf("gmpf", "hidl-gmpf", "aidl-gmpf", "play6-hidl").map { lumen.gsi.resolve("vendors/xgimi/hal/$it/src") }, "org/lumen/projector/picture/PictureModes.java",
    "org/lumen/projector/panel/HidlStock.java", "org/lumen/projector/panel/AidlStock.java", "org/lumen/projector/panel/Play6MenuGates.java",
    "org/lumen/menu/ElderColorRule.java")

val manifests = lumen.manifests()

// the finished menu of every model and its recipe as it reads for it, as the packages get them
val ofModels = lumen.models()
tasks.named<Test>("test") {
    lumen.fileProperty(this, "projector.models", ofModels)
    lumen.fileProperty(this, "projector.manifests", manifests)
    lumen.readsTree(this, "devices", "vendors/xgimi/lines", "vendors/xgimi/hal/mt9681-aidl.features", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector", "vendors/xgimi/hal/mt9681-aidl/image")
}

// the tables of the MT9681 models
lumen.classes("main", app + listOf("apps/core/lumen-menu/src", "apps/core/lumen-light-rules/src",
    "apps/core/lumen-hdmi/src", "apps/core/lumen-audio/src", "apps/core/lumen-control/src", "apps/core/lumen-core/src", "vendors/xgimi/modules/lumen-aipq/src", "vendors/xgimi/modules/lumen-hal/src", "vendors/xgimi/hal/mt9681-aidl/src").map(lumen.gsi::resolve),
    "org/lumen/x50/projector/ModelMenu.java", "org/lumen/x50/projector/Mt9681Stereo.java", "org/lumen/x50/projector/Mt9681GameSteps.java", "org/lumen/x50/projector/IrisLight.java", "org/lumen/x50/projector/LensRecall.java",
    *listOf("ColorUniformityEditor", "GeometrySession", "RealCinema", "SerialCommand", "SerialId", "SubtitleMask", "VssBuffer", "ModuleCaps").map { "org/lumen/x50/projector/$it.java" }.toTypedArray(), "org/lumen/projector/dble/DbleStrength.java")

// the cards and the power key reach the menu, and the menu reaches into most of the shared modules
val adapters = listOf("mt9681-aidl", "gmpf-base", "gmpf", "hidl-gmpf", "play6-hidl").map { lumen.gsi.resolve("vendors/xgimi/hal/$it") }
lumen.androidClasses(plain + app
    + adapters.map { it.resolve("src") }
    + projectDir.resolve("parts"),
    "org/lumen/projector/video/VideoCards.java", "org/lumen/projector/video/VideoFormat.java",
    "org/lumen/projector/eye/EyeKeys.java", "org/lumen/projector/power/LevelLoan.java",
    "org/lumen/projector/panel/PlacementRows.java", "org/lumen/projector/geometry/OwedStore.java", "org/lumen/projector/App.java", "org/lumen/projector/BootReceiver.java", "org/lumen/projector/home/PanelRequestReceiver.java",
    "org/lumen/x50/projector/SourceReceiver.java", "org/lumen/x50/projector/SerialPort.java",
    "org/lumen/projector/power/PowerKey.java", "org/lumen/x50/projector/Mt9681SleepPath.java",
    "org/lumen/projector/panel/ZoomPanel.java", "org/lumen/x50/projector/Mt9681Card.java", "org/lumen/x50/projector/Mt9681Corners.java", "org/lumen/x50/projector/Mt9681RotateIo.java", "org/lumen/projector/panel/CornerPanel.java", "org/lumen/x50/projector/Gmpf.java", "org/lumen/x50/projector/KeyReceiver.java",
    "org/lumen/x50/projector/VendorEvents.java", "org/lumen/projector/power/OtaStateReceiver.java", "org/lumen/projector/home/HomeScreens.java", "org/lumen/projector/sys/AndroidBoot.java",
    "org/lumen/projector/panel/GameMenuIo.java", "org/lumen/x50/projector/Mt9681GameMenu.java", "org/lumen/aipq/StyleTable.java",
    *listOf("AltitudeGmpf", "BoostGmpf", "DarkSceneGmpf", "LensMemoryGmpf", "PanTiltGmpf", "RotationGmpf", "SerialGmpf", "UniformityGmpf", "ZoomGmpf").map { "org/lumen/x50/projector/$it.java" }.toTypedArray(),
    "org/lumen/x50/projector/*Part.java",
    "org/lumen/core/android/ModuleMenu.java")
// the sensors of the MT9681 family, and the stock's choice between a sleep and a power off
lumen.androidClasses(app + lumen.gsi.resolve("vendors/xgimi/hal/mt9681-aidl/src"), "org/lumen/x50/projector/Mt9681SensorReader.java",
    "org/lumen/projector/power/SleepRule.java")
// the word of the installer, as it stands in three apps
lumen.androidClasses(listOf("apps/live-installer/src", "apps/home/src").map(lumen.gsi::resolve), "org/lumen/dsuinstall/InstallLock.java", "org/lumen/home/InstallGuard.java")
val res = (modules + lumen.projector + adapters).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray()
lumen.resourceNames("org.lumen.projector", *res)
lumen.resourceNames("org.lumen.x50.projector", *res)
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")

// the tables of the models and of a made-up unit, which the tests of both kinds read, and the sound system of Android
tasks.named<JavaCompile>("compileRobolectricTestJava") { source("java/org/lumen/projector/picture/ModelTables.java", "java/org/lumen/x50/projector/LaserTables.java", lumen.core("lumen-audio").resolve("test/robolectric/org/lumen/audio/FakeAudio.java")) }

// the models with their finished menus, the menu in its window, and the vendor under it as a test plays it
sourceSets["robolectricTest"].java.srcDirs(listOf("support", "screen").map { lumen.core("lumen-menu").resolve("test/$it") } + lumen.core("lumen-hdmi").resolve("test/relink") +
    listOf("gmpf/test/vendor", "aidl-gmpf/test/services").map { lumen.gsi.resolve("vendors/xgimi/hal/$it") })

tasks.named<Test>("robolectricTest") {
    lumen.readsTree(this, "vendors/xgimi/platforms/mt9681/sensors.tsv", "apps/eyeguard/AndroidManifest.xml", "devices", "vendors/xgimi/lines", "vendors/xgimi/hal-tables",
        "vendors/xgimi/hal/mt9681-aidl.features")
    lumen.fileProperties(this, mapOf("projector.models" to ofModels, "lumen.models" to ofModels))
    lumen.fileProperty(this, "projector.parts", lumen.gsi.resolve("apps/LumenProjector/parts"))
    lumen.fileProperty(this, "projector.menu.texts", lumen.core("lumen-menu").resolve("res/values/lumen_strings_menu.xml"))
    lumen.fileProperty(this, "projector.font", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
}
