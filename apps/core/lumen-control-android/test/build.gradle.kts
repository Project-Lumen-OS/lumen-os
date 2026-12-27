// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-control-android host tests (docs/TESTING.md): ./gradlew :lumen-control-android:check
//   test    JUnit 5 + Truth (test/java): the keys of the vendor's key service. AndroidSink compiles in every projector app
plugins { id("lumen.host-test") }

tasks.test { lumen.readsTree(this, "vendors/xgimi/image/keylayout/Vendor_3697_Product_0002.kl") }
