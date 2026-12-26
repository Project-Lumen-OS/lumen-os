// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-files-access host tests (docs/TESTING.md): ./gradlew :lumen-files-access:check
//   test    JUnit 5 + Truth (test/java): which app gets all files access, by which certificate, and that a user's no stays
//   pitest  ./gradlew :lumen-files-access:pitest (mutation score of the plain classes: it says who gets every file of the user)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/filesaccess/FilesAccessPolicy.java")

pitest {
    targetClasses = setOf("org.lumen.filesaccess.*")
}
