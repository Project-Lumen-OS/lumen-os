// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-ui host tests on Gradle (docs/TESTING.md): ./gradlew :lumen-ui:check
//   robolectricTest  AskTest (test/robolectric): the question card with the keys of the remote, on a page, in the window over an
//                    activity and in the corner over any app; NoticeTest: where a notice shows, for how long, and that none is lost
// The theme, its generator and the rules in plain Java run from test/run.sh.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.androidClasses(listOf(lumen.moduleDir.resolve("src")), "org/lumen/ui/page/AskDialog.java", "org/lumen/ui/page/AskWindow.java", "org/lumen/ui/TvFocus.java")
lumen.resourceNames("org.lumen.ui", lumen.moduleDir.resolve("res"))
