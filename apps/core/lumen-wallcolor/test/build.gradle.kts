// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-wallcolor host tests (docs/TESTING.md): ./gradlew :lumen-wallcolor:check
//   test             JUnit 5 + Truth (test/java): the vendor's messages, the flow of the stock, the pattern, the data of a model, the log
//   robolectricTest  WallColorTextsTest: a text for every message
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = listOf(lumen.moduleDir.resolve("src"))
lumen.classes("main", src, *listOf("WallColorStep", "WallColorHal", "WallColorEvent", "WallColorMessage", "WallColorView", "WallColorFlow",
    "WallColorPattern", "WallColorModel", "WallColorLog").map { "org/lumen/wallcolor/$it.java" }.toTypedArray())

// its windows are windows of the projector app
val modules = lumen.gsi.resolve("apps/core").listFiles()!!.filter { it.resolve("module.conf").isFile }.sorted()
val app = lumen.gsi.resolve("apps/LumenProjector/core")
lumen.androidClasses(modules.map { it.resolve("src") }.filter { it.isDirectory } + app.resolve("src"), "org/lumen/wallcolor/WallColorWindows.java")
lumen.resourceNames("org.lumen.projector", *(modules + app).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")
