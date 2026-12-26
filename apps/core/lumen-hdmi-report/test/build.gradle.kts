// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-hdmi-report host tests (docs/TESTING.md): ./gradlew :lumen-hdmi-report:check
//   test    JUnit 5 + Truth (test/java): what goes in a report and what never does, its limits, the screen that lists it, the switch
//           No contact, the answer of the server, the preview and the send of the page
//   robolectricTest  ReportScreenTest (test/robolectric): the screen on the projector over a Core that the test plays. No app of this
//           repository has it, the modules of lumen-modules take its sources
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.with("lumen-netapi", "lumen-control")

tasks.test { lumen.fileProperty(this, "report.texts", lumen.moduleDir.resolve("res/values/lumen_hdmi_report_strings.xml")) }

tasks.named<Test>("robolectricTest") { lumen.fileProperty(this, "report.res", lumen.moduleDir.resolve("res")) }
