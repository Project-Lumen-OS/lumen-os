// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-hdmiports host tests (docs/TESTING.md): ./gradlew :lumen-hdmiports:check
//   test             JUnit 5 + Truth: GameDeviceTest, which HDMI-CEC device is a game console, and HdmiPortTest, the states
//                    of a port, their words and its name
//   robolectricTest  GameDevicesTest, the consoles in the framework's device list, and ShownPortsTest, which ports are on
//                    screen and how a change arrives: HdmiPorts over the real provider of the HDMI app (apps/tvinput
//                    HdmiStateProvider) and over the answers of older ones
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = listOf(lumen.moduleDir.resolve("src"))
val hdmiApp = lumen.root.resolve("apps/tvinput")
val modules = listOf("lumen-ui", "lumen-icons", "lumen-system").map(lumen::core)

lumen.classes("main", src, "org/lumen/hdmiports/GameDevice.java", "org/lumen/hdmiports/HdmiPort.java")
lumen.androidClasses(src + hdmiApp.resolve("src") + modules.map { it.resolve("src") }, "org/lumen/hdmiports/GameDevices.java",
    "org/lumen/hdmiports/HdmiPorts.java", "org/lumen/tvinput/HdmiStateProvider.java")
lumen.resourceNames("org.lumen.tvinput", *(modules + hdmiApp).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
