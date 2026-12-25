// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the screen mirroring receiver (docs/TESTING.md): ./gradlew :miracast:check
//   test             the core in plain Java (test/java): RTSP framing, WFD parameters and formats, the session, RTP reorder, MPEG-TS,
//                    audio payloads, the media pipeline, a whole run against a scripted sender over localhost sockets (CoreTest),
//                    the sequences of real senders (SenderTest), the diagnostics (DiagTest), the state of the link and of the unit
//                    (HealthTest, CapabilityTest), the control calls (ControlTest), what the page shows (MirrorPageTest), the lease of the AirPlay
//                    app on the quiet of the search (DiscoveryHoldTest)
//   robolectricTest  on Android 14 without a device (test/robolectric): the page with the remote (SettingsPageTest), the question over
//                    a picture and its time limit in every language (PromptTest), the provider for other apps (StateProviderTest),
//                    the receiver and Android's Wi-Fi Direct (WifiDirectTest)
// How the Wi-Fi Direct of a real chip behaves needs a projector: docs/casting/README.md.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
val res = listOf("lumen-common-strings", "lumen-icons", "lumen-ui").map { lumen.core(it).resolve("res") } + lumen.moduleDir.resolve("res")
lumen.classes("main", listOf(src), "org/lumen/miracast/core/*.java")
lumen.androidClasses(listOf(src, lumen.core("lumen-ui").resolve("src")), "org/lumen/miracast/SettingsActivity.java", "org/lumen/miracast/StateProvider.java",
    "org/lumen/miracast/BootReceiver.java", "org/lumen/miracast/MiracastService.java", "org/lumen/miracast/PromptOverlay.java")
lumen.resourceNames("org.lumen.miracast", *res.toTypedArray())

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "miracast.res", lumen.moduleDir.resolve("res"))
}
