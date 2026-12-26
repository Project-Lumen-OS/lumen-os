// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-source host tests (docs/TESTING.md): ./gradlew :lumen-source:check
//   test    JUnit 5 + Truth (test/java): the cycle of the Source key, quick presses, the card's text, the table of every model
plugins { id("lumen.host-test") }

lumen.classes("main", listOf(lumen.moduleDir, lumen.core("lumen-hdmiports")).map { it.resolve("src") }, *listOf("SourceRule", "SourceCycle", "SourceStep", "SourcePress", "OsdText")
    .map { "org/lumen/source/$it.java" }.toTypedArray())

val models = lumen.models()
tasks.test {
    lumen.fileProperty(this, "lumen.models", models)
    lumen.readsTree(this, *fileTree(lumen.root) { include("devices/*/source.tsv", "vendors/*/*/*/source.tsv") }.map { it.relativeTo(lumen.root).path }.sorted().toTypedArray())
}
