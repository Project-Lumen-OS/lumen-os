// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-source host tests (docs/TESTING.md): ./gradlew :lumen-source:check
//   test             JUnit 5 + Truth (test/java): the cycle of the Source key, quick presses, the card's text, the table of every model
//   robolectricTest  SourceKeyDoorTest: the child lock before an input that the key, the lists or the network open; SourceInputsTest: which
//                    input a port is
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

// the card and its texts are those of the projector app
lumen.app("LumenProjector", "g0082")

val models = lumen.models()

tasks.test {
    lumen.fileProperty(this, "lumen.models", models)
    lumen.readsTree(this, *fileTree(lumen.root) { include("devices/*/source.tsv", "vendors/*/*/*/source.tsv") }.map { it.relativeTo(lumen.root).path }.sorted().toTypedArray())
}
