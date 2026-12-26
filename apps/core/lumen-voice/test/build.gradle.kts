// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-voice host tests (docs/TESTING.md): ./gradlew :lumen-voice:check
//   test             JUnit 5 + Truth: SpeechTurnTest (a turn of speaking over a recogniser that answers when the test says
//                    so), CommandsTest and AppMatcherTest (what the projector understands by itself)
//   robolectricTest  AssistantTest (test/robolectric): the mic key, Android's recogniser, the capsule and the rows of the
//                    menu on Android 14; OneTrackTest: a sound gives its track back, however it ends
//   pitest           ./gradlew :lumen-voice:pitest (mutation score of the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

sourceSets.main {
    java {
        srcDir(lumen.moduleDir.resolve("src"))
        include(listOf("SpeechTurn", "Commands", "CommandKind", "AppMatcher").map { "org/lumen/voice/$it.java" })
    }
}

// the assistant shows itself through the menu's windows, and the menu reaches into most of the shared modules
val modules = lumen.root.resolve("apps/core").listFiles()!!.filter { it.resolve("module.conf").isFile }.sorted()
lumen.androidClasses((modules + lumen.projector).map { it.resolve("src") }.filter { it.isDirectory },
    "org/lumen/voice/MicKey.java", "org/lumen/voice/VoiceKeyActivity.java")
lumen.resourceNames("org.lumen.projector", *(modules + lumen.projector).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")

// the languages that the menu offers have to be languages that the assistant can store
tasks.named<Test>("robolectricTest") { lumen.fileProperty(this, "menu", lumen.root.resolve("devices/_menu/base.menu.json")) }

pitest {
    targetClasses = setOf("org.lumen.voice.*")
}
