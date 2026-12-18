// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-scopes host tests (docs/repo/TESTING.md): ./gradlew :lumen-scopes:check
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

val src = lumen.moduleDir.resolve("src")
val api = lumen.core("lumen-module-api").resolve("src")
val core = lumen.core("lumen-core").resolve("src")

sourceSets.main {
    java {
        srcDirs(src, api, core)
        include(listOf("Matrix", "Transfer", "Scale", "Words", "Feed", "Plot", "Waveform", "Vectorscope", "Fmt", "Card",
            "Reads", "Brightness", "Scopes", "ScopeLoop").map { "org/lumen/scopes/$it.java" })
        include("org/lumen/moduleapi/CoreProtocol.java", "org/lumen/moduleapi/CorePort.java")
        // the feed's reduction on Core's side: the tests' frames go through it, as on a unit
        include("org/lumen/core/FrameFeed.java")
    }
}

pitest {
    targetClasses = setOf("org.lumen.scopes.*")
}

// the cards' and the three modules' English texts (En: every card a test checks reads as a unit in English shows it)
tasks.test {
    lumen.readsTree(this, "apps/core/lumen-scopes/res/values/strings_scopes.xml",
        "apps/modules/waveform/res/values/strings.xml", "apps/modules/vectorscope/res/values/strings.xml",
        "apps/modules/picture-brightness/res/values/strings.xml")
}
