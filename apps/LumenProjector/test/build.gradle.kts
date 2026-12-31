// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the projector app on Gradle (docs/TESTING.md): ./gradlew :LumenProjector:check
//   test             JUnit 5 + Truth: geometry (parts geometry, corners, zoom): the rules of keystone, zoom and motors; CornerSessionTest: the four corners against
//                    a projector that refuses, loses or changes them; CornerStepsTest: one corner without its card, for the network API; NetworkStepsTest: its gate, and the eye protection in the middle of a move; ZoomSessionTest, ZoomStepsTest: the same for the zoom, with and without
//                    its screen; LensMemoryTest: the stored positions of the lens; LensRestoreTest: the way back to one without the autofocus of the
//                    vendor; AcceptedLineTest: the corners that a vendor took; ZoomDialTest, LensSpotTest: the numbers on the ring of
//                    the zoom, and where the picture stands; LevelAnglesTest: when the level angles are read
//                    StereoRunTest: 3D from the pick to the end of its video
//                    AkPatternSpecTest: the unit of the corners that the vendor reports for the auto keystone pattern; AkStepsTest, AkBoardsTest:
//                    its steps and its boards; AfAfterTest, AfTipsTest: what follows the autofocus, and the tip of a slow one
//                    AkRunTest: an auto keystone whose screen the user has hidden; EarcRulesTest: the output of an eARC soundbar; VideoFormatRulesTest: the tips and the logos of the video formats;
//                    StrPrepareTest: one deep sleep after the other
//                    LayerSetTest: which layers lie over the video while something covers it
//                    TileActionTest: when a request from outside is not run; ManifestTest: what each app declares for the menu, the first
//                    setup and older images
//                    PartsTest: the optional parts that the recipe of a family takes are the ones that its class Parts names
//                    game (parts game-mode, game-items): the rules of the game mode against vendors that record their calls; GameWritesTest: what each
//                    family is sent for a speed and for the items of the game menu, and that the light never waits for it;
//                    GameHoldTest: evenings with a console, a player, two inputs and a process that dies; GameHoldTimesTest: how long each of its waits
//                    is, and what a lost call leaves; GameSessionTest: when the
//                    game mode of each kind of projector starts and ends by itself; GameKeepTest: what it gets back after a start;
//                    GameStylesTest: the picture settings under a style of the game menu; PictureResetsTest: what a reset leaves behind, in a game
//                    and outside of one, on each family
//                    HeatWordsTest: which events of a vendor turn a projector off, and that no other one does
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
//                    ModuleMenuRowsTest: the rows of a Store module in a menu that is built again
//                    HudSwitchTest: the switch of the module Picture HUD, from its row to the line over the picture
//                    CardRoomTest: the largest card that Lumen Core takes from a module, on the screen
//                    MotorThreadTest: the motor of a held key on a clock that the test moves: every way it stops, and when a lost stop is given up;
//                    OwedStoreTest: the closes owed to the vendor on disk, also those of an older version
//                    MarksTest: the marks of what is owed on a disk that is full, late or loses its power
//                    power/: the remote's power key, the power actions and the sleep timer over a projector that the test plays;
//                    HeatEndTest: the end of a projector that is too hot, without a window, without a picture, with an Android that refuses, over a new start of the app
//                    CornerPanelTest, RotatePanelTest, FocusCardTest, ZoomPanelTest: the keys of these cards on every projector
//                    home/FailedStartTest: apps that crash before their first window
//                    cec/EarcLinkTest: the link of an eARC soundbar between its events and the reads
//                    AkPatternTest: which board the camera sees; CornerViewTest, ZoomStageTest, ShiftRangeViewTest: their pictures and words in every language
//                    dream/ScreensaverTest, ScreensaverRowsTest: a night with a screensaver on any projector and its rows; IdleTimeTest: the
//                    time until it after an update, and whose choice it was
//                    StatsJobTest: the statistics go once a day where the updater sends them too; setup/SetupBridgeTest: the question about
//                    them in the first setup, and its end
//                    HomeRowsTest: the home screen and the recent apps in the menu; CastOffTest:
//                    Google's Cast receiver
// What an adapter alone does has its tests beside the adapter (vendors/<maker>/hal/<interface>/test).
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

lumen.app("LumenProjector", "g0082")
// the rules of the other families, which are held to the same questions
lumen.file(*listOf("aidl-gmpf/src/org/lumen/projector/panel/AidlStock", "aidl-gmpf/src/org/lumen/projector/panel/ColorSpaceRule", "mt9681-aidl/src/org/lumen/projector/game/Mt9681GameSteps",
    "mt9681-aidl/src/org/lumen/projector/picture/PictureHal", "mt9681-aidl/src/org/lumen/projector/picture/PictureHolds", "play6-hidl/src/org/lumen/projector/panel/Play6MenuGates",
    "play6-hidl/src/org/lumen/projector/power/LampLevel", "play6-hidl/src/org/lumen/projector/power/LevelLoan").map { "vendors/xgimi/hal/$it.java" }.toTypedArray(),
    "apps/LumenProjector/parts/activity-host/src/org/lumen/projector/ui/LayerSet.java")
// the plain classes of a part that this model has not
lumen.file(*listOf("LensMemory", "LensMemoryHal", "LensRecall", "LensSnapshot", "ShareAxis").map { "apps/LumenProjector/parts/lens-memory/src/org/lumen/projector/geometry/$it.java" }.toTypedArray())

val manifests = lumen.manifests()

// the finished menu of every model and its recipe as it reads for it, as the packages get them
val ofModels = lumen.models()
tasks.named<Test>("test") {
    lumen.readsTree(this,
        "apps/home/AndroidManifest.xml", "apps/tvinput/AndroidManifest.xml", "apps/store/AndroidManifest.xml", "apps/updater/AndroidManifest.xml", "apps/setup/AndroidManifest.xml",
        "devices/g0058/apps/updater/AndroidManifest.xml", "devices", "vendors/xgimi/lines", "vendors/xgimi/hal/mt9681-aidl.features", "vendors/xgimi/hal/mt9681-aidl/src", "vendors/xgimi/hal/gmpf.features", "vendors/xgimi/hal/gmpf/src",
        "vendors/xgimi/heat_events.tsv")
    lumen.fileProperty(this, "projector.models", ofModels)
    lumen.fileProperty(this, "projector.manifests", manifests)
}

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
    // of the MT9681 adapter, here for the calls of its family in GameWritesTest, and of the gmpf adapters: their own projects ask them
    excludedClasses = listOf("game.Mt9681GameSteps", "picture.PictureHolds", "picture.Contrast", "audio.GmpfPeq", "audio.PeqProfile", "game.ConsoleRows", "game.GameThread", "game.GmpfPictureValues",
        "power.GmpfStrVendor", "power.LampRules", "power.RecentCount").map { "org.lumen.projector.$it*" }.toSet()
}
