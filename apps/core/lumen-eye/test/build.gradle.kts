// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the eye protection window (docs/TESTING.md): ./gradlew :lumen-eye:check
//   robolectricTest  EyeMaskViewTest (test/robolectric): the window in every language on both screens
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.androidClasses(listOf(lumen.moduleDir.resolve("src"), lumen.core("lumen-ui").resolve("src")), "org/lumen/eye/EyeMaskView.java")
// NamedResources and AppTexts of lumen-testkit come with it
lumen.resourceNames("org.lumen.eye", lumen.moduleDir.resolve("res"))

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "eye.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "projector.res", lumen.gsi.resolve("apps/LumenProjector/parts/overlay-host/res"))
}
