// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-signal host tests (docs/TESTING.md): ./gradlew :lumen-signal:check
//   test             JUnit 5 + Truth (test/java): SignalStateTest, the one state against a simulated projector (Sim),
//                    ReceiverReportTest, RateTest, ModelRowsTest (the rows of each model), the sheet, the cards' keys and
//                    the receiver's dumps
//   robolectricTest  PanelMotion, HomeScreen and PlaybackEvidence on Android 14 without a device (test/robolectric), the texts
//                    (SignalTextsTest), the card and the full panel in every language (SignalLanguagesTest), who gets the keys while
//                    a card is on screen (CardKeysTest)
//   pitest           ./gradlew :lumen-signal:pitest (mutation score of the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

// its cards are those of the projector app
lumen.app("LumenProjector", "g0082")

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "signal.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "shared.res", lumen.core("lumen-common-strings").resolve("res"))
    lumen.fileProperty(this, "inter", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
}

val fixtures = layout.projectDirectory.dir("fixtures")

tasks.test {
    lumen.fileProperty(this, "fixture", fixtures.file("z9x_hdmirx_ps5_4k60.txt"))
    lumen.fileProperty(this, "hb.fixture", fixtures.file("hb_hdmirx_yuv420_4k60.txt"))
    lumen.fileProperty(this, "x50.fixtures", fixtures)
    lumen.readsTree(this, "devices/g0058/signal.tsv", "devices/g0104/signal.model.tsv", "devices/g0171/signal.model.tsv",
        "vendors/xgimi/platforms/mt9681/signal.tsv", *listOf("z9x/signal.tsv", "hb/signal.tsv", "x50/signal.model.tsv", "rs30/signal.model.tsv",
            "mira/signal.model.tsv").map { "vendors/xgimi/lines/$it" }.toTypedArray())
}

pitest {
    targetClasses = setOf("org.lumen.signal.*")
}
