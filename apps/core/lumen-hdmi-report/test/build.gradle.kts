// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-hdmi-report host tests (docs/TESTING.md): ./gradlew :lumen-hdmi-report:check
//   test    JUnit 5 + Truth (test/java): what goes in a report and what never does, its limits, the screen that lists it, the switch
//           No contact, the answer of the server, the preview and the send of the page
plugins { id("lumen.host-test") }

lumen.classes("main", listOf("lumen-hdmi-report", "lumen-module-web", "lumen-netapi", "lumen-control", "lumen-module-api", "lumen-privacy").map { lumen.core(it).resolve("src") },
    *listOf("HdmiReport", "Texts", "Upload", "ReportApi").map { "org/lumen/hdmireport/$it.java" }.toTypedArray())

tasks.test { lumen.fileProperty(this, "report.texts", lumen.moduleDir.resolve("res/values/lumen_hdmi_report_strings.xml")) }
