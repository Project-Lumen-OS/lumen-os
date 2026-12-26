// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-report host tests (docs/TESTING.md): ./gradlew :lumen-report:check
//   test    JUnit 5 + Truth (test/java): RedactionTest (what never leaves a projector), DumpsTest (the texts about HDMI, the settings and
//           power), AutomaticReportsTest (incidents, consent, limits, the queue), AliveTest (the unexpected stop), UploadTest and
//           PartUploadTest (the way to the server), NoContactNetTest (the switch No contact in every request), ReportFilesTest, ReportDraftTest,
//           ReportViewTest
// The scripts of the image have suites of their own (tools/suites.tsv): report_helper_test.sh, logkeep_test.sh, logkeep_rss_test.sh.
plugins { id("lumen.host-test") }

lumen.classes("main", listOf(lumen.moduleDir, lumen.core("lumen-privacy")).map { it.resolve("src") },
    *listOf("Scrubber", "LogcatFilter", "ReportZip", "ReportUploader", "PartUpload", "ReportFailure", "ReportKind", "CanceledException", "OwnApps", "PropFilter",
        "Incident", "IncidentScan", "AutoPolicy", "ReportQueue", "ReportUrl", "Alive", "AliveState", "AliveFile", "HdmiDump", "CecJournal", "RootLogs", "PowerDump",
        "ReportState", "ReportView", "ReportDraft", "SettingsDump", "BootLogs", "ReportDirs").map { "org/lumen/report/$it.java" }.toTypedArray(),
    "org/lumen/privacy/LumenServers.java", "org/lumen/privacy/OneConnection.java")
