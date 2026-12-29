// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-voice host tests (docs/TESTING.md): ./gradlew :lumen-voice:check
//   test             JUnit 5 + Truth: SpeechTurnTest (a turn of speaking over a recogniser that answers when the test says
//                    so), CommandsTest, SwappedWordsTest and AppMatcherTest (what the projector
//                    understands by itself, and that another word is never another deed)
//   robolectricTest  AssistantTest (test/robolectric): the mic key, Android's recogniser, the capsule and the rows of the
//                    menu on Android 14; OneTrackTest: a sound gives its track back, however it ends
//   pitest           ./gradlew :lumen-voice:pitest (mutation score of the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

// the assistant shows itself through the windows of the projector app
lumen.app("LumenProjector", "g0082")

// the languages that the menu offers have to be languages that the assistant can store
tasks.named<Test>("robolectricTest") { lumen.fileProperty(this, "menu", lumen.root.resolve("devices/_menu/base.menu.json")) }

pitest {
    targetClasses = setOf("org.lumen.voice.*")
}
