// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-parental host tests (docs/TESTING.md): ./gradlew :lumen-parental:check
//   test    JUnit 5 + Truth (test/java): ParentalTest, the state as a text, the rules, the time limits, the password, the writes of the menu;
//           DoorRulesTest, what every app may know of the lock, and what the password lets in
//   pitest  ./gradlew :lumen-parental:pitest (mutation score of the plain classes: the lock for children)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

pitest {
    targetClasses = setOf("org.lumen.parental.*")
}
