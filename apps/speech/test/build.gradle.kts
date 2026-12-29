// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of Lumen Speech (docs/TESTING.md): ./gradlew :speech:check
//   test             TurnTest: a turn over a recogniser that writes what the test says; PacksTest: a pack comes over a server in small, cut, wrong and
//                    whole; VocabularyTest, HintsTest, LanguageTest: what the recogniser is given, and that the licences name it
//   robolectricTest  LanguageActivityTest: the cards of the languages; SpeechServiceTest: what an app that listens is told without a pack and without the microphone
//   pitest           ./gradlew :speech:pitest (mutation score of the plain classes)
// The recogniser itself is a library for the processor of a projector: how it was measured is in apps/speech/README.md.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

lumen.file("apps/core/lumen-download/test/support/org/lumen/download/ReleaseServer.java")

tasks.test { lumen.readsTree(this, "apps/speech/NOTICE", "apps/speech/assets", "inputs.lock") }

pitest {
    targetClasses = setOf("org.lumen.speech.*")
    excludedClasses = setOf("org.lumen.speech.Engine*")     // only the library behind it can answer
}
