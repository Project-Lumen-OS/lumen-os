// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the projector app on Gradle (docs/TESTING.md): ./gradlew :LumenProjector:check
//   test             JUnit 5 + Truth: LensShiftTest, the lens shift page of the X50 family (host/activity LensHold): held
//                    arrows, counted steps, the ends of the travel and calls that got lost
//   robolectricTest  VideoCardsTest (test/robolectric): the cards of a video format start as they are drawn
// The other suites run from core/test and host/activity/test (their run.sh).
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.classes("main", listOf("apps/LumenProjector/host/activity/src", "apps/LumenProjector/core/src", "apps/core/lumen-menu/src",
    "vendors/xgimi/hal/mt9681-aidl/src").map(lumen.gsi::resolve), "org/lumen/x50/projector/LensHold.java", "org/lumen/menu/LensPulse.java")

// the cards reach the menu through its OK key, and the menu reaches into most of the shared modules
val core = lumen.gsi.resolve("apps/LumenProjector/core")
val host = lumen.gsi.resolve("apps/LumenProjector/host/activity")
val modules = listOf("apps/core", "vendors/xgimi/modules").flatMap { lumen.gsi.resolve(it).listFiles()!!.sorted() }
    .filter { it.resolve("module.conf").isFile }
lumen.androidClasses(modules.map { it.resolve("src") }.filter { it.isDirectory } + core.resolve("src")
    + host.resolve("src") + lumen.gsi.resolve("vendors/xgimi/hal/mt9681-aidl/src"),
    "org/lumen/projector/video/VideoCards.java", "org/lumen/projector/video/VideoFormat.java")
val res = (modules + core + host).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray()
lumen.resourceNames("org.lumen.projector", *res)
lumen.resourceNames("org.lumen.x50.projector", *res)
lumen.resourceNames("org.lumen.icons")

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "projector.res", core.resolve("res"))
    lumen.fileProperty(this, "projector.font", lumen.core("lumen-menu").resolve("assets/fonts/InterVariable.ttf"))
}
