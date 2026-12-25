// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-menu host tests on Gradle (docs/TESTING.md): ./gradlew :lumen-menu:check
//   test             JUnit 5 + Truth: the feature store, the picture mode now, what is copied between the inputs and what is not
//                    (InputCopy*Test), MenuRequestTest (the places other apps and the keys ask for), PowerPressTest and
//                    PowerCountdownTest (the remote's power key, the 15 seconds of Power off), GearHoldTest (its gear), OutputRowsTest (the sound output and
//                    format rows of every projector), ThreeDModeTest (what the vendor's answers about 3D are called), LensSpotTest (where the lens shift stands)
//                    FormerIdsTest: the menus of a user after a row in them got another id
//                    RowFormTest: how the row of a feature is made on a model and what it says of the values read
//                    SoundStateTest and RepaintGateTest: the Sound page, and a page that reads when it is drawn
//   robolectricTest  the real MenuController with its rows and popups over a device whose answers the test gives: late reads,
//                    refused writes, features the unit does not have, BACK and the page a request opens, the end of a menu; one
//                    value on its row, its tile and under a key of the remote (MenuRowsTest); the
//                    caller without a screen (MenuRemoteTest); ScreenReturnTest: BACK from another app's screen; PowerMenuTest: the
//                    power menu and the sleep timer's page with the keys of the remote
// The rules and the snapshots of every profile still run from test/run.sh and the folders beside it.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir, lumen.core("lumen-audio")).map { it.resolve("src") }, "org/lumen/menu/InputCopy.java", "org/lumen/menu/FeatureStore.java", "org/lumen/menu/PictureNow.java",
    "org/lumen/menu/MenuRequest.java", "org/lumen/menu/GearPress.java", "org/lumen/menu/PowerPress.java", "org/lumen/menu/PowerCountdown.java", "org/lumen/menu/PowerItem.java",
    "org/lumen/menu/sound/OutputRows.java", "org/lumen/menu/ThreeDMode.java", "org/lumen/menu/LensSpot.java",
    "org/lumen/menu/quick/QuickLayoutJson.java", "org/lumen/menu/quick/FullLayout.java", "org/lumen/menu/RowLook.java")

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/projector/panel/SoundState.java", "org/lumen/projector/panel/RepaintGate.java")

// the menu reaches into most of the shared modules, as in every projector app
val modules = lumen.gsi.resolve("apps/core").listFiles()!!.filter { it.resolve("module.conf").isFile }.sorted()
val app = lumen.gsi.resolve("apps/LumenProjector/core")
lumen.androidClasses(modules.map { it.resolve("src") }.filter { it.isDirectory } + app.resolve("src"), "org/lumen/projector/panel/MenuController.java",
    "org/lumen/projector/panel/AppStore.java", "org/lumen/projector/panel/KeyPlaces.java", "org/lumen/projector/panel/MenuRemote.java",
    "org/lumen/projector/panel/PowerMenu.java", "org/lumen/projector/panel/SleepTimerNotice.java")
lumen.resourceNames("org.lumen.projector", *(modules + app).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")

// LayerSetTest: no layer over a game stays above the black cover of the eye protection
lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/projector/ui/LayerSet.java")
