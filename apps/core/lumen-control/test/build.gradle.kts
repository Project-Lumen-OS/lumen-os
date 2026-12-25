// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-control host tests (docs/TESTING.md): ./gradlew :lumen-control:check
//   test    JUnit 5 + Truth (test/java): the answers of the stock phone remote field for field, its JSON and its frames, the
//           keys, who is in the LAN, and the sockets end to end on loopback
// The Android side (android/) compiles in every projector app that has the remote.
plugins { id("lumen.host-test") }

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/control/ucontrol/*.java", "org/lumen/control/utils/*.java", "org/lumen/control/vcontrol/*.java")

tasks.test { lumen.readsTree(this, "vendors/xgimi/image/keylayout/Vendor_3697_Product_0002.kl") }
