// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of Lumen Keyboard (docs/TESTING.md): ./gradlew :keyboard:check
//   test   KeyboardTest: which languages are on and which one comes next, the names on the language key, the way of the D-pad over
//          every page (PageModel lays them out as Android does), every letter of every language
//   robolectricTest  LanguagesTest: the languages as Android keeps them, and the screen that turns them on and off
//                    SoundLevelTest: the circle behind the microphone needs no frames while nobody speaks
//                    SpaceBarTest: the space bar with the name of a language on it
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

tasks.test { lumen.readsTree(this, "apps/keyboard/res/values/dimens.xml", "apps/keyboard/res/xml") }
