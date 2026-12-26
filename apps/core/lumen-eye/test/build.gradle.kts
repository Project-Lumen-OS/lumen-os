// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the eye protection window (docs/TESTING.md): ./gradlew :lumen-eye:check
//   robolectricTest  EyeMaskViewTest (test/robolectric): the window in every language on both screens
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "eye.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "projector.res", lumen.root.resolve("vendors/xgimi/hal/gmpf-base/res"))
}
