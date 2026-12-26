// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-control host tests (docs/TESTING.md): ./gradlew :lumen-control:check
//   test    JUnit 5 + Truth (test/java): the keys, who is in the LAN
// The Android side (android/) compiles in every projector app.
plugins { id("lumen.host-test") }

tasks.test { lumen.readsTree(this, "vendors/xgimi/image/keylayout/Vendor_3697_Product_0002.kl") }
