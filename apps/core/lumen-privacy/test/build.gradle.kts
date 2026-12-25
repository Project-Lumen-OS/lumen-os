// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-privacy host tests (docs/TESTING.md): ./gradlew :lumen-privacy:check
//   test     JUnit 5 + Truth: PrivacyTest (scrypt against RFC 7914, the unit, Lumen's servers, the carried choice)
//   pitest   ./gradlew :lumen-privacy:pitest (mutation score of the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

val src = lumen.moduleDir.resolve("src")

// the plain classes; NoContact reads an Android setting and stays out of the JVM tests
sourceSets.main {
    java {
        srcDir(src)
        include(listOf("Scrypt", "UnitId", "LumenServers", "Choice").map { "org/lumen/privacy/$it.java" })
    }
}

lumen.mutantsLeft = 7
pitest {
    targetClasses = setOf("org.lumen.privacy.*")
}
