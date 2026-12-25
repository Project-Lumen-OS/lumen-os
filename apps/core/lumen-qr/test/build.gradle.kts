// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-qr host tests (docs/TESTING.md): ./gradlew :lumen-qr:check
//   test    JUnit 5 + Truth (test/java): the size of a code, the longest text, the matrices of 58 texts
plugins { id("lumen.host-test") }

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/qr/QrCode.java")
