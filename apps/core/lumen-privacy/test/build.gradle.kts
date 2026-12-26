// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-privacy host tests (docs/TESTING.md): ./gradlew :lumen-privacy:check
//   test     JUnit 5 + Truth: PrivacyTest (scrypt against RFC 7914, the unit, Lumen's servers, the carried choice)
//   pitest   ./gradlew :lumen-privacy:pitest (mutation score of the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

pitest {
    targetClasses = setOf("org.lumen.privacy.*")
    excludedClasses = setOf("org.lumen.privacy.OneConnection*")     // its tests lie with those who send: lumen-report
}
