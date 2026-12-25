/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
// Host tests of the casting screen (docs/TESTING.md): ./gradlew :airplay:check
// The receiver itself is C and C++: test/native/run.sh.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/airplay/cast/CastRules.java", "org/lumen/airplay/cast/CastModels.java",
    "org/lumen/airplay/cast/DlnaProbe.java")
// the screen itself (test/robolectric CastScreenTest); its lease on the search of screen mirroring is tested in :miracast
val shared = listOf("lumen-common-strings", "lumen-icons", "lumen-ui").map { lumen.core(it) }
lumen.androidClasses((shared + lumen.moduleDir + lumen.gsi.resolve("apps/miracast")).map { it.resolve("src") }.filter { it.isDirectory }, "org/lumen/airplay/CastActivity.java")
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.airplay", *(shared + lumen.moduleDir).map { it.resolve("res") }.toTypedArray())
tasks.test { lumen.readsTree(this, "apps/airplay/assets/cast/models.tsv") }
