// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-hal host tests (docs/TESTING.md): ./gradlew :lumen-hal:check
//   robolectricTest  AidlTransportTest: what of the one way to the AIDL services of a vendor reaches them, and what is refused before
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.androidClasses(listOf(lumen.moduleDir.resolve("src")), "org/lumen/hal/AidlTransport.java")
