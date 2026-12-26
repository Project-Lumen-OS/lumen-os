// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-parental host tests (docs/TESTING.md): ./gradlew :lumen-parental:check
//   test    JUnit 5 + Truth (test/java): the state as a text, the rules, the time limits, the password, the writes of the menu
//   pitest  ./gradlew :lumen-parental:pitest (mutation score of the plain classes: the lock for children)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), *listOf("ControlRange", "LimitState", "PinCode", "Quiz", "ParentalState", "ParentalRules",
    "ParentalSettings").map { "org/lumen/parental/$it.java" }.toTypedArray())

pitest {
    targetClasses = setOf("org.lumen.parental.*")
}
