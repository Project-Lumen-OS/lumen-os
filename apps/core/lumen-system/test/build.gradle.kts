// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-system host tests (docs/TESTING.md): ./gradlew :lumen-system:check
//   robolectricTest  ProjectorAppTest, who gets a request to the projector app (test/robolectric)
// The rest of the module has its tests in test/run.sh.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.androidClasses(listOf(lumen.moduleDir.resolve("src")), "org/lumen/system/ProjectorApp.java")
