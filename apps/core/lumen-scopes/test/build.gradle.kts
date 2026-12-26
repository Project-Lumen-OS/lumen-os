// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-scopes host tests (docs/TESTING.md): ./gradlew :lumen-scopes:check
//   test     JUnit 5 + Truth (test/java): the transfers (PQ, HLG, gamma), the encodings, the waveform, the RGB parade,
//            the vectorscope and the nits histogram of synthetic frames (RGB and Y'CbCr sources of both ranges, PQ)
//            reduced by Core's own FrameFeed, the cards and their limits, the hide rules, the loop's gate and pace,
//            the three modules' rows and texts, the cost of a card
//   pitest   ./gradlew :lumen-scopes:pitest (mutation score of the plain classes)
// ScopeService (the modules' Android service) compiles in every module APK and is not a host class.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

// the feed's reduction on Core's side: the tests' frames go through it, as on a unit
lumen.file("apps/core/lumen-core/src/org/lumen/core/FrameFeed.java")

pitest {
    targetClasses = setOf("org.lumen.scopes.*")
}

// the cards' English texts (En: every card a test checks reads as a unit in English shows it)
tasks.test { lumen.readsTree(this, "apps/core/lumen-scopes/res/values/strings_scopes.xml") }
