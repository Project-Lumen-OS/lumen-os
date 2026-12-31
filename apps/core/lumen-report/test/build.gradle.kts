// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-report host tests (docs/TESTING.md): ./gradlew :lumen-report:check
//   test    JUnit 5 + Truth (test/java): RedactionTest (what never leaves a projector), DumpsTest (the texts about HDMI, the settings and
//           power), AutomaticReportsTest (incidents, consent, limits, the queue), AliveTest (the unexpected stop, and whether it was only the plug),
//           TombstoneTest, UploadTest and PartUploadTest (the way to the server), NoContactNetTest (the switch No contact in every request), ReportFilesTest, ReportDraftTest,
//           ReportTextsTest (what the parts of the app say in every report), ReportViewTest
//   robolectricTest  HelperLogsTest (test/robolectric): the logs of the image's helpers that a report takes as they are; AutoReportsTest: what an automatic
//           report is about stays on the disk until the report lies in the queue
// The script of the image has tests of its own, :lumen-report-image in image/test.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}
