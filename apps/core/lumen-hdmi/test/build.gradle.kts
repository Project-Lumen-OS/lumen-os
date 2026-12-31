// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-hdmi host tests (docs/TESTING.md): ./gradlew :lumen-hdmi:check
//   test     JUnit 5 + Truth: the input window, the TV events, the HDMI rules on recorded sessions and CEC traces
//            (test/fixtures), HdmiAudio and EdidBridge in virtual time against the few classes of test/stubs
//   pitest   ./gradlew :lumen-hdmi:pitest (mutation score of the plain classes)
// HdmiRelink, SourceFollow and SleepSource compile in every projector APK build.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

tasks.test {
    lumen.fileProperty(this, "fixtures", file("fixtures"))
}

pitest {
    targetClasses = setOf("org.lumen.hdmi.*")
    excludedClasses = setOf("org.lumen.hdmi.sim.*", "org.lumen.hdmi.CecDump")     // the second is one call of ServiceDump, which only Android can answer
}
