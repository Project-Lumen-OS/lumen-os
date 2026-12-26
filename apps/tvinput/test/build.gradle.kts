// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the HDMI app (docs/TESTING.md): ./gradlew :tvinput:check
//   test             its rules in plain Java: BACK on the picture (BackKeyTest), the tip before an automatic switch (PlugTipTest,
//                    PlugSwitchTest), one routing call for one input (RouteTest), when the TV takes the source back
//                    (ExitSelectTest), the sound of the player (HdmiFocusTest), what opens after a start, over a recorded one
//                    (BootWindowTest), the state and name of a port (PortRuleTest)
//   robolectricTest  the source of a start and where its choice comes from (BootSourceTest); the viewer without a picture (ViewerTest)
// The keys on an emulator: test/emu/run.sh.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
lumen.classes("main", listOf(src), *listOf("BackKey", "BootWindow", "ExitSelect", "HdmiFocus", "PlugSwitch", "PlugTip", "PortRule", "Route")
    .map { "org/lumen/tvinput/$it.java" }.toTypedArray())
tasks.test { lumen.readsTree(this, "apps/tvinput/test/boot_x50_g0111.tsv") }

val modules = listOf("lumen-ui", "lumen-icons", "lumen-system", "lumen-hdmiports").map(lumen::core)
val res = (modules + lumen.moduleDir).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray()
lumen.androidClasses((modules + lumen.moduleDir).map { it.resolve("src") }, "org/lumen/tvinput/BootSource.java", "org/lumen/tvinput/PassthroughActivity.java")
for (p in listOf("org.lumen.tvinput", "org.lumen.icons")) lumen.resourceNames(p, *res)
