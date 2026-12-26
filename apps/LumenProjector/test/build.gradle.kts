// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the projector app on Gradle (docs/TESTING.md): ./gradlew :LumenProjector:check
//   test             JUnit 5 + Truth: geometry (parts geometry, corners, zoom): the rules of keystone, zoom and motors; CornerSessionTest: the four corners against
//                    a projector that refuses, loses or changes them; ZoomSessionTest, ZoomStepsTest: the same for the zoom, with and without
//                    its screen; AcceptedLineTest: the corners that a vendor took; ZoomDialTest, LensSpotTest: the numbers on the ring of
//                    the zoom, and where the picture stands; LevelAnglesTest: when the level angles are read
//                    StereoRunTest: 3D from the pick to the end of its video
//                    AkPatternSpecTest: the unit of the corners that the vendor reports for the auto keystone pattern; AkStepsTest, AkBoardsTest:
//                    its steps and its boards; AfAfterTest, AfTipsTest: what follows the autofocus, and the tip of a slow one
//                    AkRunTest: an auto keystone whose screen the user has hidden; EarcRulesTest: the output of an eARC soundbar; VideoFormatRulesTest: the tips and the logos of the video formats;
//                    StrPrepareTest: one deep sleep after the other
//                    LayerSetTest: which layers lie over the video while something covers it
//                    TileActionTest: when a request from outside is not run; ManifestTest: what each app declares for the menu and for
//                    older images
//                    PartsTest: the optional parts that the recipe of a family takes are the ones that its class Parts names
//                    game (parts game-mode, game-items): the rules of the game mode against vendors that record their calls; GameWritesTest: what each
//                    family is sent for a speed and for the items of the game menu, and that the light never waits for it;
//                    GameHoldTest: evenings with a console, a player, two inputs and a process that dies; GameHoldTimesTest: how long each of its waits
//                    is, and what a lost call leaves; GameSessionTest: when the
//                    game mode of each kind of projector starts and ends by itself; GameKeepTest: what it gets back after a start;
//                    GameStylesTest: the picture settings under a style of the game menu; PictureResetsTest: what a reset leaves behind, in a game
//                    and outside of one, on each family
//                    EyeRequestTest: what covers the picture for the eyes of somebody near the lens, and when it goes
//                    picture: the picture modes of every model against its finished menu; panel: the menu rules of the three
//                    gmpf families (HidlStock and AidlStock on GmpfRules, GmpfTables, Play6MenuGates); audio: the rules of the sound settings
//   pitest           the plain rules with mutants, each one that is left with its proof in pit-equivalents.tsv
//   robolectricTest  VideoCardsTest (test/robolectric): the cards of a video format start as they are drawn
//                    EyeKeysTest: the keys while the eye protection window is up; LevelLoanTest: the light level that a page of
//                    the Play 6 borrows
//                    GameMenuIoTest: the values of the game menu on their way to the vendor and back; StyleTableTest: the styles in a picture
//                    database like the vendor's
//                    PlacementRowsTest: the rows Projection and Rear projection against a gmpf vendor
//                    KeyOrderTest: which key does what on every projector, and what may stop it first; AppTest: the one process of every
//                    projector app, from its start to the display and the language
//                    ProjectorRemoteHostTest: what of the remote module may lie over the picture, and who hears of a remote
//                    ModuleMenuRowsTest: the rows of a Store module in a menu that is built again
//                    HudSwitchTest: the switch of the module Picture HUD, from its row to the line over the picture
//                    MotorThreadTest: the motor of a held key on a clock that the test moves: every way it stops, and when a lost stop is given up;
//                    OwedStoreTest: the closes owed to the vendor on disk, also those of an older version
//                    power/: the remote's power key, the power actions and the sleep timer over a projector that the test plays
//                    CornerPanelTest, RotatePanelTest, FocusCardTest, ZoomPanelTest: the keys of these cards on every projector
//                    ui/PagedPanelTest: a page that is drawn anew in the middle of its own change
//                    home/FailedStartTest: apps that crash before their first window
//                    AkPatternTest: which board the camera sees; CornerViewTest, ZoomStageTest, ShiftRangeViewTest: their pictures and words in every language
//                    dream/ScreensaverTest, ScreensaverRowsTest: a night with a screensaver on any projector and its rows; IdleTimeTest: the
//                    time until it after an update, and whose choice it was
//                    StatsJobTest: the statistics go once a day where the updater sends them too
//                    RecentsActivityTest: the long press of Home; HomeRowsTest: the home screen and the recent apps in the menu; CastOffTest:
//                    Google's Cast receiver
// What an adapter alone does has its tests beside the adapter (vendors/<maker>/hal/<interface>/test).
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

val modules = listOf("apps/core", "vendors/xgimi/modules").flatMap { lumen.root.resolve(it).listFiles()!!.sorted() }
    .filter { it.resolve("module.conf").isFile }
val plain = modules.map { it.resolve("src") }.filter { it.isDirectory }
val app = lumen.projector.map { it.resolve("src") }.filter { it.isDirectory }

lumen.classes("main", app + plain,
    *listOf("CornerSession", "GeometryLimit", "GeometryOwner", "HeldMotor", "LensSpot", "LevelAngles", "OwedCalls", "Placement", "Way", "ZoomScale", "ZoomSession", "ZoomSteps").map { "org/lumen/projector/geometry/$it.java" }.toTypedArray(),
    "org/lumen/projector/home/TileAction.java", "org/lumen/projector/panel/ZoomDial.java", "org/lumen/projector/ui/LayerSet.java", "org/lumen/projector/display/StereoRun.java", "org/lumen/xgimi/serial/SerialId.java",
    *listOf("AfAfter", "AfTips", "ak/AkBoards", "ak/AkPatternSpec", "ak/AkRun", "ak/AkSteps", "cec/EarcRules", "power/StrPrepare",
        "video/VideoFormatRules").map { "org/lumen/projector/$it.java" }.toTypedArray())

tasks.named<Test>("test") {
    lumen.readsTree(this,
        "apps/home/AndroidManifest.xml", "apps/tvinput/AndroidManifest.xml", "apps/store/AndroidManifest.xml", "apps/updater/AndroidManifest.xml",
        "devices/g0058/apps/updater/AndroidManifest.xml")
}

// the rules of the game mode, and how each family writes it
lumen.classes("main", app + listOf("gmpf", "gmpf-base", "mt9681-aidl").map { lumen.root.resolve("vendors/xgimi/hal/$it/src") } + plain,
    *listOf("GameState", "GameHold", "GameKeep", "GameSession", "GameTypeAuto", "GameSwitch", "Mt9681GameSteps", "PictureResets").map { "org/lumen/projector/game/$it.java" }.toTypedArray())

// when a sound setting is written again, and how often an absent audio policy is asked
lumen.classes("main", app + lumen.root.resolve("vendors/xgimi/hal/hidl-gmpf/src"),
    *listOf("AudioPortRules", "EqWrite", "WakeReapply").map { "org/lumen/projector/audio/$it.java" }.toTypedArray())

// what has to be over the picture for the eyes of somebody near the lens
lumen.classes("main", listOf(lumen.root.resolve("vendors/xgimi/hal/gmpf-base/src")), "org/lumen/projector/eye/EyeRequest.java")

// the picture modes and the menu rules of the gmpf families
lumen.classes("main", app + listOf("gmpf", "gmpf-base", "hidl-gmpf", "aidl-gmpf", "play6-hidl").map { lumen.root.resolve("vendors/xgimi/hal/$it/src") }, "org/lumen/projector/picture/PictureModes.java",
    "org/lumen/projector/ak/StockPattern.java", "org/lumen/projector/panel/HidlStock.java", "org/lumen/projector/panel/AidlStock.java", "org/lumen/projector/panel/Play6MenuGates.java",
    "org/lumen/menu/ElderColorRule.java", "org/lumen/aipq/DynamicBlack.java")

val manifests = lumen.manifests()

// the finished menu of every model and its recipe as it reads for it, as the packages get them
val ofModels = lumen.models()
tasks.named<Test>("test") {
    lumen.fileProperty(this, "projector.models", ofModels)
    lumen.fileProperty(this, "projector.manifests", manifests)
    lumen.readsTree(this, "devices", "vendors/xgimi/lines", "vendors/xgimi/hal/mt9681-aidl.features", "vendors/xgimi/hal/mt9681-aidl/src", "vendors/xgimi/hal/gmpf.features", "vendors/xgimi/hal/gmpf/src")
}

// the cards and the power key reach the menu, and the menu reaches into most of the shared modules. The adapter of the MT9681 stands behind Family here
val adapters = listOf("mt9681-aidl", "gmpf-base", "gmpf", "hidl", "hidl-gmpf", "play6-hidl").map { lumen.root.resolve("vendors/xgimi/hal/$it") }
lumen.androidClasses(plain + app + adapters.map { it.resolve("src") } + adapters[0].resolve("test/parts"),
    *listOf("App", "BootReceiver", "KeyReceiver", "dream/ClockDream", "eye/EyeKeys", "geometry/MotorThread", "geometry/OwedStore", "home/FailedStart", "home/HomeScreens", "home/PanelRequestReceiver", "panel/CornerPanel", "panel/GameMenuIo", "panel/PlacementRows",
        "panel/ZoomPanel", "power/LevelLoan", "power/OtaStateReceiver", "power/PowerKey", "power/SleepRule", "sys/AndroidBoot", "sys/CastOff", "video/VideoCards", "video/VideoFormat")
        .map { "org/lumen/projector/$it.java" }.toTypedArray(),
    "org/lumen/aipq/StyleTable.java", "org/lumen/core/android/ModuleMenu.java", "org/lumen/stats/StatsJob.java")
lumen.resourceNames("org.lumen.projector", *(modules + lumen.projector + adapters).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")

// the models with their finished menus, and the menu in its window
sourceSets["robolectricTest"].java.srcDirs(listOf("support", "screen").map { lumen.core("lumen-menu").resolve("test/$it") })

tasks.named<Test>("robolectricTest") {
    lumen.readsTree(this, "devices", "vendors/xgimi/lines")
    lumen.fileProperties(this, mapOf("projector.models" to ofModels, "lumen.models" to ofModels))
    lumen.fileProperty(this, "projector.parts", lumen.root.resolve("apps/LumenProjector/parts"))
    lumen.fileProperty(this, "projector.menu.texts", lumen.core("lumen-menu").resolve("res/values/lumen_strings_menu.xml"))
    lumen.fileProperty(this, "projector.font", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
}

// the plain rules whose fault would harm the motors, the sleep, the eyes or what the user has set, the sound after a wake too
pitest {
    targetClasses = setOf("org.lumen.projector.geometry.*", "org.lumen.projector.power.*", "org.lumen.projector.eye.*", "org.lumen.projector.picture.*", "org.lumen.projector.game.*",
        "org.lumen.projector.display.*", "org.lumen.projector.Af*", "org.lumen.projector.audio.*")
    // of the MT9681 adapter, here for the calls of its family in GameWritesTest: :mt9681-aidl:pitest asks them
    excludedClasses = setOf("org.lumen.projector.game.Mt9681GameSteps*", "org.lumen.projector.picture.PictureHolds*")
}
