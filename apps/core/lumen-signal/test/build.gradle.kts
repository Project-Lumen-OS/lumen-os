// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-signal host tests (docs/repo/TESTING.md): ./gradlew :lumen-signal:check  (test/run.sh calls the same)
//   test             JUnit 5 + Truth: SignalTest, AppsCardTest, LocalVideoTest, OkHoldTest, HdmiRxTest (test/java)
//   robolectricTest  PanelMotion, HomeScreen and PlaybackEvidence on Android 14 without a device (test/robolectric)
//   scripts          check_signal.py, check_hdmirx.py, the HDMI receiver bridge on a fake root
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
            "HdmiRxInfo", "InfoFrames", "PacketLayout", "FormatWatch", "SignalRefresh", "OkHold", "SteadyRate", "LocalVideo")
            .map { "org/lumen/signal/$it.java" })
        include("org/lumen/ui/Palette.java", "org/lumen/ui/Grid.java", "org/lumen/ui/theme/Theme*.java",
            "org/lumen/ui/theme/TextStyle.java")
    }
}

// the Android classes of the Robolectric pilot (android.jar + framework headers, as the Android compiles of run.sh)
sourceSets.named("android") {
    java {
        srcDirs(src, ui)
        include("org/lumen/signal/PanelMotion.java", "org/lumen/signal/HomeScreen.java", "org/lumen/signal/PlaybackEvidence.java",
            "org/lumen/ui/theme/Curves.java")
    }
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
    outputs.dir(bridgeOut)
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
}

// the checks that read files, not classes: texts, per-model data, recipes, readers without banned calls
lumen.script("checkSignal", "python3", "-B", file("check_signal.py"))
lumen.script("checkHdmirx", "python3", "-B", file("check_hdmirx.py"))

pitest {
    targetClasses = setOf("org.lumen.signal.*")
}
