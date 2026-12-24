// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the projector app on Gradle (docs/TESTING.md): ./gradlew :LumenProjector:check
//   test   JUnit 5 + Truth: LensShiftTest, the lens shift page of the X50 family (host/activity LensHold): held arrows,
//          counted steps, the ends of the travel and calls that got lost
// The other suites run from core/test and host/activity/test (their run.sh).
plugins {
    id("lumen.host-test")
}

lumen.classes("main", listOf("apps/LumenProjector/host/activity/src", "apps/LumenProjector/core/src", "apps/core/lumen-menu/src",
    "vendors/xgimi/hal/mt9681-aidl/src").map(lumen.gsi::resolve), "org/lumen/x50/projector/LensHold.java", "org/lumen/menu/LensPulse.java")
