// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-hdmiports host tests (docs/TESTING.md): ./gradlew :lumen-hdmiports:check
//   test             JUnit 5 + Truth: GameDeviceTest, which HDMI-CEC device is a game console
//   robolectricTest  GameDevicesTest, the consoles in the framework's device list (test/robolectric)
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = listOf(lumen.moduleDir.resolve("src"))
lumen.classes("main", src, "org/lumen/hdmiports/GameDevice.java")
lumen.androidClasses(src, "org/lumen/hdmiports/GameDevices.java")
