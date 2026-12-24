// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen Setup host tests on Gradle (docs/TESTING.md): ./gradlew :setup:check
//   robolectricTest  SetupState on Android's own preferences (test/robolectric): what is left when the process dies
// The flow, the texts and the pointer still run from test/run.sh.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.androidClasses(listOf(lumen.moduleDir.resolve("src")), "org/lumen/setup/SetupState.java")
