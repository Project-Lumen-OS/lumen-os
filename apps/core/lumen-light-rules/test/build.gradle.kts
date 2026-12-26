// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-light-rules host tests (docs/TESTING.md): ./gradlew :lumen-light-rules:check
//   test     JUnit 5 + Truth (test/java):
//            BlackFrameTest and BlackFrameRunTest (Turn off light on black frames: the rule with its file, and a film from its start to every kind of end),
//            DynamicLightTest and DynamicLightRunTest (the same for Dynamic laser), FrameStatsTest (what is read of a captured frame)
//   pitest   ./gradlew :lumen-light-rules:pitest (mutation score of the plain classes: they switch and dim the light)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), *listOf("BlackFrame", "BlackFrameRun", "DynamicLight", "DynamicLightRun", "FrameStats").map { "org/lumen/aipq/$it.java" }.toTypedArray())

tasks.test {
    lumen.readsTree(this, "apps/core/lumen-light-rules/assets/lumen_aipq")
}

pitest {
    targetClasses = setOf("org.lumen.aipq.*")
}
