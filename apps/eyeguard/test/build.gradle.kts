// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the generic half of LumenEyeGuard (docs/TESTING.md): ./gradlew :eyeguard:check
//   robolectricTest  the cover's window on Android 14 without a device (test/robolectric): Cover and CoverActivity
// The rules of the guard (what is armed, when the picture is covered) are plain Java and sit with the XGIMI half:
// vendors/xgimi/apps/eyeguard/test.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.androidClasses(listOf(lumen.moduleDir.resolve("src"), lumen.core("lumen-ui").resolve("src")),
    "org/lumen/x50/eyeguard/Cover.java", "org/lumen/x50/eyeguard/CoverActivity.java")
lumen.resourceNames("org.lumen.x50.eyeguard", lumen.moduleDir.resolve("res"))
