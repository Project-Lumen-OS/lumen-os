// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of Lumen Keyboard (docs/TESTING.md): ./gradlew :keyboard:check
//   test   KeyboardTest: which languages are on and which one comes next, the names on the language key, the way of the D-pad over
//          every page (PageModel lays them out as Android does), every letter of every language
//   robolectricTest  LanguagesTest: the languages as Android keeps them, and the screen that turns them on and off
// Pictures of it on an emulator: test/render.sh.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/keyboard/KeyGrid.java", "org/lumen/keyboard/KeyboardLanguage.java",
    "org/lumen/keyboard/LanguagePolicy.java")
tasks.test { lumen.readsTree(this, "apps/keyboard/res/values/dimens.xml", "apps/keyboard/res/xml") }

val ui = lumen.core("lumen-ui")
lumen.androidClasses(listOf(lumen.moduleDir, ui).map { it.resolve("src") }, "org/lumen/keyboard/LanguagesActivity.java")
lumen.resourceNames("com.android.inputmethod.leanback", *listOf("drawable", "values/strings.xml", "values/strings_lumen.xml").map { lumen.moduleDir.resolve("res/$it") }.toTypedArray())
