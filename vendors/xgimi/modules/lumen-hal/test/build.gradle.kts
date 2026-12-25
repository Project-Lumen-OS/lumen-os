// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-hal host tests (docs/TESTING.md): ./gradlew :lumen-hal:check
//   test             JUnit 5 + Truth (test/java): GmpfModelTest and HashRuleTest (which image may talk to which vendor, on which firmware),
//                    HalLogTest (the lines about the calls), GmpfFirmwareTest (the rows that came with a firmware), ArgSpecTest (the numbers
//                    that a call may carry), ParcelWordsTest (texts and bytes as the words of a parcel)
//   pitest           ./gradlew :lumen-hal:pitCheck (those classes)
//   robolectricTest  AidlTransportTest: what of the one way to the AIDL services of a vendor reaches them, and what is refused before
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), *listOf("ArgSpec", "GmpfFirmware", "GmpfModel", "HalLog", "HashRule", "ParcelWords").map { "org/lumen/hal/$it.java" }.toTypedArray())

pitest {
    targetClasses = setOf("ArgSpec", "GmpfFirmware", "GmpfModel", "HalLog", "HashRule", "ParcelWords").map { "org.lumen.hal.$it" }.toSet()
    targetTests = setOf("org.lumen.hal.*")
}

lumen.androidClasses(listOf(lumen.moduleDir.resolve("src")), "org/lumen/hal/AidlTransport.java")
