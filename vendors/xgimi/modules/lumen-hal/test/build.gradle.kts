// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-hal host tests (docs/TESTING.md): ./gradlew :lumen-hal:check
//   test             JUnit 5 + Truth (test/java): GmpfModelTest and HashRuleTest (which image may talk to which vendor, on which firmware),
//                    HalLogTest (the lines about the calls)
//   pitest           ./gradlew :lumen-hal:pitCheck (those three classes)
//   robolectricTest  AidlTransportTest: what of the one way to the AIDL services of a vendor reaches them, and what is refused before
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), *listOf("GmpfModel", "HalLog", "HashRule").map { "org/lumen/hal/$it.java" }.toTypedArray())

pitest {
    targetClasses = setOf("org.lumen.hal.GmpfModel", "org.lumen.hal.HalLog", "org.lumen.hal.HashRule")
    targetTests = setOf("org.lumen.hal.*")
}

lumen.androidClasses(listOf(lumen.moduleDir.resolve("src")), "org/lumen/hal/AidlTransport.java")
