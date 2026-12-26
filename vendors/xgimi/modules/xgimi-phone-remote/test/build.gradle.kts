// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// xgimi-phone-remote host tests (docs/TESTING.md): ./gradlew :xgimi-phone-remote:check
//   test    JUnit 5 + Truth (test/java): the answers of the stock phone remote field for field, its frames, and the sockets end to end on loopback
// The Android side (PhoneRemote, AndroidFacts) compiles in every projector app of the maker.
plugins { id("lumen.host-test") }

lumen.classes("main", (listOf(lumen.moduleDir) + listOf("lumen-control", "lumen-json").map(lumen::core)).map { it.resolve("src") }, "org/lumen/xgimi/phone/VcontrolServer.java", "org/lumen/xgimi/phone/HashedId.java")
