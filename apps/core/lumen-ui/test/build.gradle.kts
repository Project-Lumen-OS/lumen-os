// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-ui host tests (docs/TESTING.md): ./gradlew :lumen-ui:check
//   test             JUnit 5 + Truth (test/java): ThemeTest (the choice of the theme, Auto by the sun, the contrast of every pair of
//                    colours), ThemeApiTest (the text roles), ThemeFollowTest (the rules of the cross fade), ToastRuleTest
//                    (who draws a notice and how long), NewestTest (whose answer is heard)
//   robolectricTest  AskTest (test/robolectric): the question card with the keys of the remote, on a page, in the window over an
//                    activity and in the corner over any app; NoticeTest: where a notice shows, for how long, and that none is lost;
//                    ThemeLiveTest: a screen that is open takes another theme; TwoPaneTest: a page with more rows than the screen has room for
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

tasks.test { lumen.readsTree(this, "apps/overlays/packageinstaller/res") }
