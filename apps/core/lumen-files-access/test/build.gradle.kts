// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-files-access host tests (docs/TESTING.md): ./gradlew :lumen-files-access:check
//   test    JUnit 5 + Truth (test/java): which app gets all files access, by which certificate, and that a user's no stays
plugins { id("lumen.host-test") }

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/filesaccess/FilesAccessPolicy.java")
