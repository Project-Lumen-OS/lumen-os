// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-menu host tests on Gradle (docs/TESTING.md): ./gradlew :lumen-menu:check
//   test             JUnit 5 + Truth: PictureNowTest (one vendor answer, one name of the picture mode), InputCopyKeyTest and
//                    InputCopyGamePictureTest (which picture modes are copied between the inputs, and that nothing is stored for a
//                    game picture that keeps no values), FeatureStoreTest, MenuRequestTest (the places other apps and the keys ask for),
//                    PowerPressTest and PowerCountdownTest (the remote's power key, the 15 seconds of Power off), OutputRowsTest (the
//                    sound output and format rows of every projector)
//   robolectricTest  MenuReadsTest (test/robolectric): the real MenuController with its rows and popups over a device
//                    whose answers the test gives: late reads, refused writes, features the unit does not have, what Core hears of;
//                    MenuBackTest, MenuPlacesTest: BACK, and the page a request opens; ScreenReturnTest: BACK from another app's screen;
//                    PowerMenuTest: the power menu and the sleep timer's page with the keys of the remote
// The rules, the snapshots of every profile and the wiring still run from test/run.sh and the folders beside it.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir, lumen.core("lumen-audio")).map { it.resolve("src") }, "org/lumen/menu/InputCopy.java", "org/lumen/menu/FeatureStore.java", "org/lumen/menu/PictureNow.java",
    "org/lumen/menu/MenuRequest.java", "org/lumen/menu/PowerPress.java", "org/lumen/menu/PowerCountdown.java", "org/lumen/menu/PowerItem.java",
    "org/lumen/menu/sound/OutputRows.java")

// the menu reaches into most of the shared modules, as in every projector app
val modules = lumen.gsi.resolve("apps/core").listFiles()!!.filter { it.resolve("module.conf").isFile }.sorted()
val app = lumen.gsi.resolve("apps/LumenProjector/core")
lumen.androidClasses(modules.map { it.resolve("src") }.filter { it.isDirectory } + app.resolve("src"), "org/lumen/projector/panel/MenuController.java",
    "org/lumen/projector/panel/PowerMenu.java", "org/lumen/projector/panel/SleepTimerNotice.java")
lumen.resourceNames("org.lumen.projector", *(modules + app).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
