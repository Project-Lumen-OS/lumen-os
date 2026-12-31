// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-menu host tests on Gradle (docs/TESTING.md): ./gradlew :lumen-menu:check
//   test             JUnit 5 + Truth, plain Java:
//                    every model     MenuOfModelsTest and QuickMenuOfModelsTest (its finished menu against the text recorded in snapshots/, and the
//                                    rules that hold for each), StockPagesTest (its pages are those of its stock, stock/), FullPageTest
//                    the profile     MenuSpecTest (from a profile to a menu), FormerIdsTest, HeaderTest, OffersTest, BesideTest (the rows of modules)
//                    the values      FeatureStoreTest, FeatureStoreOrdersTest (every order in which answers can come), RowFormTest, SignalRuleTest, PictureSettingsRuleTest, IrisRuleTest and the other rules, one
//                                    class of the module each; InputCopy*Test: what is copied between the inputs
//                    the keys        KeyEntryTest, KeyToolsTest, GearHoldTest, GearPressTest, PowerPressTest, SliderOffTest, ProKeyRuleTest, BootKeysTest
//                    the card        MenuLayoutTest, QuickEditorTest, FullLayoutTest
//   robolectricTest  the real menu over a device whose answers the test gives:
//                    EveryMenuTest: the menu of every model built and opened; MenuLabelsTest: a text for each row and option of them
//                    MenuReadsTest, MenuRowsTest, MenuBackTest, MenuLifeTest, MenuPlacesTest, LightRowTest, MirroredMenuTest
//                    QuickEditModeTest, QuickEditKeysTest: the editor of the quick menu; QuickSourcesTest, InputTilesTest, AppTilesTest: where its tiles come from
//                    WindowHostsTest: which window has the keys, over windows of Android; MenuRemoteTest: the caller without a screen
//                    AddOnScreenTest: BACK from the screen of a Store module, to the page and row it was opened from
//                    PairingPageTest: headphones that ask to be paired while the menu is open
//                    HintPictureTest, AdjustStripTest, IconBoundsTest: what is drawn, in real pixels
//                    SourcePageTest: the HDMI ports in the input picker, on the page HDMI and on the tile
//                    OutputPagesTest: the page of the sound outputs while its scan is on its way; ModuleRowsTest: the settings that the app keeps itself
//                    ScreenReturnTest: BACK from another app's screen; PowerMenuTest: the power menu and the sleep timer
//                    BootMarkTest: the mark of Turn off screen and its disk
// A menu that is recorded and has changed: the new text lies in build/gradle/lumen-menu/recorded, see Recorded of lumen-testkit.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

// the menu reaches into most of the projector app, and one of its hosts is a part that this model does without
lumen.app("LumenProjector", "g0082")
lumen.with("apps/LumenProjector/parts/activity-host")

// Model and Strings, and Recorded and Orders of the testkit, for both kinds of tests
for (set in listOf("test", "robolectricTest")) sourceSets[set].java.srcDirs("support", lumen.core("lumen-testkit").resolve("src"))

// the menu in its window with a remote in front of it, also for the tests of the adapters under it
sourceSets["robolectricTest"].java.srcDir("screen")

val models = lumen.models()

val layers = fileTree(lumen.root) { include("vendors/**/*.menu.json", "vendors/**/res/xml/global_keys.xml") }.files.map { it.relativeTo(lumen.root).path }.sorted()

for (name in listOf("test", "robolectricTest")) tasks.named<Test>(name) {
    lumen.fileProperty(this, "lumen.models", models)
    lumen.readsTree(this, "devices", "vendors/xgimi/remotes/focus_guide.tsv", "vendors/xgimi/remotes/own_remotes.tsv", "apps/overlays/framework/res/xml/global_keys.xml", "apps/core/lumen-menu/res", "apps/core/lumen-common-strings/res", "apps/core/lumen-parental/res",
        *listOf("snapshots", "stock", "fixtures").map { "apps/core/lumen-menu/test/$it" }.toTypedArray(), *layers.toTypedArray())
    // where Recorded puts a text that has changed, from the root of the tree
    systemProperty("lumen.recorded", layout.buildDirectory.dir("recorded").get().asFile.relativeTo(rootDir).path)
}
