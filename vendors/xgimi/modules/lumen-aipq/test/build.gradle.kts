// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-aipq host tests (docs/TESTING.md): ./gradlew :lumen-aipq:check
//   test     JUnit 5 + Truth (test/java), each option over a vendor that the test plays:
//            AiPqTest (the AI picture mode of the stock), PictureHoldTest (Same contrast and DBLE everywhere), ThreeDBlackTest (Turn off DBLE and Turn off
//            rainbow reduction in 3D), ThreeDOriginalFrameTest and GameOriginalFrameTest (the original frame rate in 3D and in games),
//            AutoSwitchTest, StyleFilterTest, DolbyModeTest, DolbyScreenTest, HdrScreenTest, DynamicBlackTest (rows that more than one family has), VssWireTest (the frame capture of
//            MediaTek)
//   pitest   ./gradlew :lumen-aipq:pitCheck
// The light rules that read the captured frames are those of apps/core/lumen-light-rules, with tests of their own.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

lumen.classes("main", listOf(lumen.moduleDir, lumen.core("lumen-light-rules")).map { it.resolve("src") },
    *listOf("AiPq", "AutoSwitch", "DolbyMode", "DolbyScreen", "DynamicBlack", "FrameStats", "GameOriginalFrame", "HdrScreen", "PictureHold", "StyleFilter", "ThreeDBlack", "ThreeDOriginalFrame", "VssWire").map { "org/lumen/aipq/$it.java" }.toTypedArray())

pitest {
    targetClasses = listOf("AiPq", "AutoSwitch", "DolbyMode", "DolbyScreen", "DynamicBlack", "GameOriginalFrame", "HdrScreen", "LentValue", "PictureHold", "StyleFilter", "ThreeDBlack", "ThreeDOriginalFrame", "VssWire")
        .flatMap { listOf("org.lumen.aipq.$it", "org.lumen.aipq.$it\$*") }.toSet()
    targetTests = setOf("org.lumen.aipq.*Test")
}
