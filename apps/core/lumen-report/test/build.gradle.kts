// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-report host tests (docs/TESTING.md): ./gradlew :lumen-report:check
//   test    JUnit 5 + Truth (test/java): RedactionTest (what never leaves a projector), DumpsTest (the texts about HDMI, the settings and
//           power), AutomaticReportsTest (incidents, consent, limits, the queue), AliveTest (the unexpected stop, and whether it was only the plug),
//           TombstoneTest, UploadTest and PartUploadTest (the way to the server), NoContactNetTest (the switch No contact in every request), ReportFilesTest, ReportDraftTest,
//           ReportViewTest
// The script of the image has tests of its own, :lumen-report-image in image/test.
plugins { id("lumen.host-test") }

lumen.classes("main", listOf(lumen.moduleDir, lumen.core("lumen-privacy")).map { it.resolve("src") },
    *listOf("Scrubber", "LogcatFilter", "ReportZip", "ReportUploader", "PartUpload", "ReportFailure", "ReportKind", "CanceledException", "OwnApps", "PropFilter",
        "Incident", "IncidentScan", "AutoPolicy", "ReportQueue", "ReportUrl", "Alive", "AliveState", "AliveFile", "HdmiDump", "CecJournal", "RootLogs", "PowerDump",
        "ReportState", "ReportView", "ReportDraft", "SettingsDump", "BootLogs", "ReportDirs", "StartEnd", "Tombstone", "KnownNames").map { "org/lumen/report/$it.java" }.toTypedArray(),
    "org/lumen/privacy/LumenServers.java", "org/lumen/privacy/OneConnection.java")
