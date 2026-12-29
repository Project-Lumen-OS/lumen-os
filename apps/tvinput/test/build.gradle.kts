// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the HDMI app (docs/TESTING.md): ./gradlew :tvinput:check
//   test             its rules in plain Java: BACK on the picture (BackKeyTest), the tip before an automatic switch (PlugTipTest,
//                    PlugSwitchTest), one routing call for one input (RouteTest), when the TV takes the source back
//                    (ExitSelectTest), the sound of the player (HdmiFocusTest), what opens after a start, over a recorded one
//                    (BootWindowTest), the state and name of a port (PortRuleTest), how long a device that was woken is turning on (WakingTest)
//   robolectricTest  the source of a start and where its choice comes from (BootSourceTest); the viewer without a picture (ViewerTest); the child lock
//                    at the viewer and at the session of another app (ViewerDoorTest, SessionDoorTest); a socket that the vendor lists twice
//                    is one port (PortOnceTest)
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

tasks.test { lumen.readsTree(this, "apps/tvinput/test/boot_x50_g0111.tsv") }
