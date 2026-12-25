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

sourceSets.main {
    java {
        srcDirs(lumen.moduleDir.resolve("src"), "stubs")
        include(listOf("AreaReset", "CecLog", "EdidBridge", "EdidFlip", "EdidModes", "HdmiAudio", "HdmiAudioKeys", "HdmiLink",
            "InactiveSleep", "InputWindow", "RelinkHost", "SleepCec", "SourceOff", "SwitchBlank", "TvEvents")
            .map { "org/lumen/hdmi/$it.java" })
        include("android/**", "org/lumen/hdmi/sim/**")
    }
}

tasks.test {
    lumen.fileProperty(this, "fixtures", file("fixtures"))
}

lumen.mutantsLeft = 117
pitest {
    targetClasses = setOf("org.lumen.hdmi.*")
    excludedClasses = setOf("org.lumen.hdmi.sim.*")
}
