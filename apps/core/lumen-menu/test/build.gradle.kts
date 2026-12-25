// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-menu host tests on Gradle (docs/TESTING.md): ./gradlew :lumen-menu:check
//   test             JUnit 5 + Truth, plain Java:
//                    every model     MenuOfModelsTest and QuickMenuOfModelsTest (its finished menu against the text recorded in snapshots/, and the
//                                    rules that hold for each), StockPagesTest (its pages are those of its stock, stock/), FullPageTest
//                    the profile     MenuSpecTest (from a profile to a menu), FormerIdsTest, HeaderTest, OffersTest, BesideTest (the rows of modules)
//                    the values      FeatureStoreTest, RowFormTest, SignalRuleTest, PictureSettingsRuleTest, IrisRuleTest and the other rules, one
//                                    class of the module each; InputCopy*Test: what is copied between the inputs
//                    the keys        KeyEntryTest, KeyToolsTest, GearHoldTest, GearPressTest, PowerPressTest, SliderOffTest, ProKeyRuleTest, BootKeysTest
//                    the card        MenuLayoutTest, QuickEditorTest, FullLayoutTest
//   robolectricTest  the real menu over a device whose answers the test gives:
//                    EveryMenuTest: the menu of every model built and opened; MenuLabelsTest: a text for each row and option of them
//                    MenuReadsTest, MenuRowsTest, MenuBackTest, MenuLifeTest, MenuPlacesTest, LightRowTest, MirroredMenuTest, QuickEditModeTest
//                    WindowHostsTest: which window has the keys, over windows of Android; MenuRemoteTest: the caller without a screen
//                    PairingPageTest: headphones that ask to be paired while the menu is open
//                    HintPictureTest, AdjustStripTest, ShiftRangeViewTest, IconBoundsTest: what is drawn, in real pixels
//                    SourcePageTest: the HDMI ports in the input picker, on the page HDMI and on the tile
//                    PageAccessTest: what the menu reads out of the rows of the projector app
//                    ScreenReturnTest: BACK from another app's screen; PowerMenuTest: the power menu and the sleep timer
// A menu that is recorded and has changed: the new text lies in build/gradle/lumen-menu/recorded, see support/org/lumen/menu/Recorded.java.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
val shared = listOf("lumen-audio", "lumen-ui").map { lumen.core(it).resolve("src") }
lumen.classes("main", listOf(src) + shared, "org/lumen/menu/**/*.java", "org/lumen/projector/panel/MenuLayout.java", "org/lumen/projector/panel/SoundState.java",
    "org/lumen/projector/panel/RepaintGate.java", "org/lumen/projector/ui/LayerSet.java", "org/lumen/ui/Palette.java",
    "org/lumen/ui/theme/Theme.java")

// the menu reaches into most of the shared modules, as in every projector app
val modules = lumen.gsi.resolve("apps/core").listFiles()!!.filter { it.resolve("module.conf").isFile }.sorted()
lumen.androidClasses((modules + lumen.projector).map { it.resolve("src") }.filter { it.isDirectory }, "org/lumen/projector/panel/MenuController.java",
    "org/lumen/projector/panel/AppStore.java", "org/lumen/projector/panel/KeyPlaces.java", "org/lumen/projector/panel/MenuRemote.java",
    "org/lumen/projector/panel/PowerMenu.java", "org/lumen/projector/panel/SleepTimerNotice.java", "org/lumen/projector/ui/ToolWindow.java",
    "org/lumen/projector/ui/ToolActivity.java", "org/lumen/projector/ui/PanelActivity.java", "org/lumen/projector/panel/ShiftRangeView.java")
lumen.resourceNames("org.lumen.projector", *(modules + lumen.projector).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")

// Model, Recorded and Strings, for both kinds of tests
for (set in listOf("test", "robolectricTest")) sourceSets[set].java.srcDir("support")
// the menu in its window with a remote in front of it, also for the tests of the adapters under it
sourceSets["robolectricTest"].java.srcDir("screen")

val models = lumen.models()
val layers = fileTree(lumen.gsi) { include("vendors/**/*.menu.json", "vendors/**/res/xml/global_keys.xml") }.files.map { it.relativeTo(lumen.gsi).path }.sorted()
for (name in listOf("test", "robolectricTest")) tasks.named<Test>(name) {
    lumen.fileProperty(this, "lumen.models", models)
    lumen.readsTree(this, "devices", "vendors/xgimi/remotes/focus_guide.tsv", "apps/overlays/framework/res/xml/global_keys.xml", "apps/core/lumen-menu/res", "apps/core/lumen-common-strings/res", "apps/core/lumen-parental/res",
        *listOf("snapshots", "stock", "fixtures").map { "apps/core/lumen-menu/test/$it" }.toTypedArray(), *layers.toTypedArray())
    // where Recorded puts a text that has changed, from the root of the tree
    systemProperty("lumen.recorded", layout.buildDirectory.dir("recorded").get().asFile.relativeTo(rootDir).path)
}
