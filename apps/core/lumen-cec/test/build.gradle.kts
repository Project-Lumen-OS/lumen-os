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

// the page is one of the menu of the projector app
lumen.app("LumenProjector", "g0082")

tasks.test {
    lumen.fileProperty(this, "fixtures", file("fixtures"))
    lumen.readsTree(this, "devices/_image/cec_defaults.tsv")
}
