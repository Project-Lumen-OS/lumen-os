// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-hdmiports host tests (docs/TESTING.md): ./gradlew :lumen-hdmiports:check
//   test             JUnit 5 + Truth: GameDeviceTest, which HDMI-CEC device is a game console, and HdmiPortTest, the states
//                    of a port, their words and its name
//   robolectricTest  GameDevicesTest, the consoles in the framework's device list, and ShownPortsTest, which ports are on
//                    screen and how a change arrives: HdmiPorts over the real provider of the HDMI app (apps/tvinput
//                    HdmiStateProvider) and over the answers of older ones; SignalTest, a source that sends nothing: from HdmiPorts
//                    through the provider to the session and what its viewer hears; InputLinkTest, an input that is opened before the TV
//                    provider of Android is there
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

// the consoles and ports over the real provider of the HDMI app
lumen.app("LumenTvInput")
lumen.with("lumen-hdmiports")
