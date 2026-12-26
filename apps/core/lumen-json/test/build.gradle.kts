// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-json host tests (docs/TESTING.md): ./gradlew :lumen-json:check
//   test    JUnit 5 + Truth (test/java): what is read, what is refused, how a text is written
plugins { id("lumen.host-test") }

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/json/Json.java")
