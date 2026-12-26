// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-signal host tests (docs/TESTING.md): ./gradlew :lumen-signal:check
//   test             JUnit 5 + Truth (test/java): SignalStateTest, the one state against a simulated projector (Sim),
//                    ReceiverReportTest, RateTest, ModelRowsTest (the rows of each model), the sheet, the cards' keys and
//                    the receiver's dumps
//   robolectricTest  PanelMotion, HomeScreen and PlaybackEvidence on Android 14 without a device (test/robolectric), the texts
//                    (SignalTextsTest), the card and the full panel in every language (SignalLanguagesTest), who gets the keys while
//                    a card is on screen (CardKeysTest)
//   script           the HDMI receiver bridge on a fake root
//   pitest           ./gradlew :lumen-signal:pitest (mutation score of the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
val ui = lumen.core("lumen-ui").resolve("src")

// the plain classes the tests run against: the same files the old run.sh compiled, no Android SDK
sourceSets.main {
    java {
        srcDirs(src, ui)
        include(listOf("SignalItem", "SignalValues", "SignalReader", "SignalBudget", "PanelMode", "PanelToggle", "Judder",
            "SignalFormat", "SignalText", "SignalSheet", "RowTone", "SignalItems", "SignalLook", "ReadSpeed", "SignalPlace",
            "HdmiRxInfo", "InfoFrames", "PacketLayout", "ReceiverReport", "SignalRefresh", "OkHold", "SteadyRate", "LocalVideo",
            "Rate", "Need", "Signal", "SignalState")
            .map { "org/lumen/signal/$it.java" })
        include("org/lumen/ui/Palette.java", "org/lumen/ui/Grid.java", "org/lumen/ui/theme/Theme*.java",
            "org/lumen/ui/theme/TextStyle.java")
    }
}

// the Android classes of the Robolectric tests, with what they need of the other modules
lumen.androidClasses(listOf(src, ui) + listOf("lumen-remote", "lumen-icons", "lumen-common-strings").map { lumen.core(it).resolve("src") }.filter { it.isDirectory },
    "org/lumen/signal/PanelMotion.java", "org/lumen/signal/HomeScreen.java", "org/lumen/signal/PlaybackEvidence.java", "org/lumen/signal/SignalWindow.java",
    "org/lumen/signal/SignalPanel.java", "org/lumen/signal/CardHold.java")
val res = listOf("lumen-signal", "lumen-common-strings", "lumen-remote", "lumen-icons", "lumen-ui").map { lumen.core(it).resolve("res") }
lumen.resourceNames("org.lumen.projector", *res.toTypedArray())
lumen.resourceNames("org.lumen.icons")

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "signal.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "shared.res", lumen.core("lumen-common-strings").resolve("res"))
    lumen.fileProperty(this, "inter", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
}

// the HDMI receiver bridge (image/lumen_hdmirx.sh) on a fake root with the real Z9X and HB captures; its output files
// are what HdmiRxTest decodes
val fixtures = layout.projectDirectory.dir("fixtures")
val bridgeOut = layout.buildDirectory.dir("hdmirx")
val bridge = tasks.register<Exec>("hdmirxBridge") {
    group = "verification"
    description = "test/hdmirx_bridge_test.sh: the bridge script on a fake root"
    inputs.files("hdmirx_bridge_test.sh", lumen.moduleDir.resolve("image/lumen_hdmirx.sh"), fixtures)
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("computer", rootProject.extra["computer"]).optional(true) // the shell and the programs that the script starts
    outputs.dir(bridgeOut)
    outputs.cacheIf("a function of the script, the fake root and the programs of this computer") { inputs.properties["computer"] != null }
    val dir = bridgeOut.get().asFile
    doFirst { dir.mkdirs() }
    commandLine("bash", file("hdmirx_bridge_test.sh"), File(dir, "bridge_info.txt"), File(dir, "bridge_info_hb.txt"))
}

tasks.test {
    lumen.fileProperty(this, "fixture", fixtures.file("z9x_hdmirx_ps5_4k60.txt"))
    lumen.fileProperty(this, "hb.fixture", fixtures.file("hb_hdmirx_yuv420_4k60.txt"))
    lumen.fileProperty(this, "bridge.out", bridge.map { bridgeOut.get().file("bridge_info.txt") })
    lumen.fileProperty(this, "hb.bridge.out", bridge.map { bridgeOut.get().file("bridge_info_hb.txt") })
    lumen.fileProperty(this, "x50.fixtures", fixtures)
    lumen.readsTree(this, "devices/g0058/signal.tsv", "devices/g0104/signal.model.tsv", "devices/g0171/signal.model.tsv",
        "vendors/xgimi/platforms/mt9681/signal.tsv", *listOf("z9x/signal.tsv", "hb/signal.tsv", "x50/signal.model.tsv", "rs30/signal.model.tsv",
            "mira/signal.model.tsv").map { "vendors/xgimi/lines/$it" }.toTypedArray())
}

pitest {
    targetClasses = setOf("org.lumen.signal.*")
}
