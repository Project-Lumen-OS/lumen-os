// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The rules of the shared updater in plain Java (docs/TESTING.md): ./gradlew :lumen-updater:check
//   the modes and the idle window (AutoModeTest), the jobs of the service (JobRunnerTest, CancelFlowTest), what is shown
//   (ShownTest, LiveScreenTest, ChangelogTest, NoticeTest), the download of a package (PackageDownloadTest), the last copy of
//   an install and the request to the boot gate (FinishTest, LiveNextTest), what a restart brought (OutcomeTest), the
//   translations (UpdaterTextsTest)
//   pitest   ./gradlew :lumen-updater:pitest (mutation score of these classes: they say what is installed and when)
// What needs Android or the facts of a target is asked of the assembled app: apps/updater/test.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

// a target, whose class Target is made out of its data
lumen.app("LumenUpdater", "g0130")
// the server that answers as GitHub does
sourceSets.test { java.srcDir(lumen.core("lumen-download").resolve("test/support")) }

tasks.test {
    lumen.readsTree(this, "apps/core/lumen-updater/res", "apps/core/lumen-common-strings/res")
}

pitest {
    targetClasses = setOf("org.lumen.updater.*")
    // what the facts of a target decide is asked of the finished app: apps/updater/test
    excludedClasses = listOf("ApplyEnd", "Channel", "Check", "DeltaRule", "InstallChecks", "InstallKind", "InstallWay", "Target", "Trust", "UpdateManifest", "UpdateTarget", "UpdaterScreen", "VersionScheme", "Ways")
        .map { "org.lumen.updater.$it*" }.toSet()
}
