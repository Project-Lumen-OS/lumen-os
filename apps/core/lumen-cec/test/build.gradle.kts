// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-cec host tests (docs/TESTING.md): ./gradlew :lumen-cec:check
//   test             JUnit 5 + Truth: CecWakeFlagTest, the vendor's wake flag against the two switches; WakeRulesTest, who may turn
//                    the projector on; both also on recorded reports (test/fixtures); CecDefaultsTest, the stock defaults of every
//                    model and the steps that run once
//   robolectricTest  over the HDMI-CEC service of Android (lumen-testkit FakeCec) and a vendor that the test plays:
//                    CecVendorWakeTest, start, retry and power off; HdmiWakeTest; StandbyToDevicesTest, what the devices hear;
//                    CecPageTest, the page of both kinds of projectors; CecStockDefaultsTest, the steps that run once
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/cec/CecDefaults.java", "org/lumen/cec/CecWakeFlag.java",
    "org/lumen/cec/WakeRules.java")

tasks.test {
    lumen.fileProperty(this, "fixtures", file("fixtures"))
    lumen.readsTree(this, "devices/_image/cec_defaults.tsv")
}

// the page is one of the menu, and the menu reaches into most of the shared modules, as in every projector app
val modules = lumen.gsi.resolve("apps/core").listFiles()!!.filter { it.resolve("module.conf").isFile }.sorted()
val app = lumen.gsi.resolve("apps/LumenProjector/core")
lumen.androidClasses(modules.map { it.resolve("src") }.filter { it.isDirectory } + app.resolve("src"),
    *listOf("CecPage", "CecStockDefaults", "CecSwitches", "HdmiWake", "StandbyToDevices").map { "org/lumen/projector/cec/$it.java" }.toTypedArray())
lumen.resourceNames("org.lumen.projector", *(modules + app).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")
