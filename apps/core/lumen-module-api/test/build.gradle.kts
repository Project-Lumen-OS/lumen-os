// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-module-api host tests (docs/TESTING.md): ./gradlew :lumen-module-api:check
//   test     JUnit 5 + Truth (test/java): CoreProtocol, Signers, ModuleRows, HudFields, CorePort, ModuleLink
//   robolectricTest  ModuleServiceTest (test/robolectric): the life of a module's service and of its work on Android 14
//   pitest   ./gradlew :lumen-module-api:pitest (mutation score of the plain classes)
// CoreClient (Android binder client) compiles in every app that takes the module and is driven end to end by the
// lumen-core Robolectric tests.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

pitest {
    targetClasses = setOf("org.lumen.moduleapi.*")
}
