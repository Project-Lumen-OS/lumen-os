/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
// Host tests of the casting screen (docs/TESTING.md): ./gradlew :airplay:check
// The receiver itself is C and C++: test/native/run.sh.
plugins {
    id("lumen.host-test")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/airplay/cast/CastRules.java", "org/lumen/airplay/cast/CastModels.java",
    "org/lumen/airplay/cast/DlnaProbe.java")
tasks.test { lumen.readsTree(this, "apps/airplay/assets/cast/models.tsv") }
