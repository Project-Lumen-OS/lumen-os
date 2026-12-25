// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-ui host tests (docs/TESTING.md): ./gradlew :lumen-ui:check
//   test             JUnit 5 + Truth (test/java): ThemeTest (the choice of the theme, Auto by the sun, the contrast of every pair of
//                    colours), ThemeApiTest (every token of the theme), ThemeFollowTest (the rules of the cross fade), ToastRuleTest
//                    (who draws a notice and how long)
//   robolectricTest  AskTest (test/robolectric): the question card with the keys of the remote, on a page, in the window over an
//                    activity and in the corner over any app; NoticeTest: where a notice shows, for how long, and that none is lost;
//                    ThemeLiveTest: a screen that is open takes another theme
// A notice over a running emulator: test/emu/run.sh.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = listOf(lumen.moduleDir.resolve("src"))
lumen.classes("main", src, *listOf("Grid", "Palette", "SolarCalc", "ThemeFollow", "ThemeMode", "ThemeRule", "ToastRule", "theme/OverlayRule", "theme/TextStyle",
    "theme/Theme*").map { "org/lumen/ui/$it.java" }.toTypedArray())
tasks.test { lumen.readsTree(this, "apps/overlays/packageinstaller/res") }

lumen.androidClasses(src, "org/lumen/ui/page/AskDialog.java", "org/lumen/ui/page/AskWindow.java", "org/lumen/ui/ThemeFade.java", "org/lumen/ui/TvFocus.java")
lumen.resourceNames("org.lumen.ui", lumen.moduleDir.resolve("res"))
