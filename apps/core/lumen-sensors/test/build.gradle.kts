// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-sensors host tests (docs/TESTING.md): ./gradlew :lumen-sensors:check
//   test             JUnit 5 + Truth (test/java): the budget of the vendor calls, the rows, the kernel files, and the
//                    tables of the models
//   robolectricTest  on Android 14 without a device (test/robolectric): the card and the full sheet in every language
//                    (SensorLanguagesTest)
// What a model's reader asks its vendor is tested with the HAL adapter of its family (vendors/<vendor>/hal/<adapter>/test).
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

// the card is one of the projector app
lumen.app("LumenProjector", "g0082")

val tables = fileTree(lumen.root) { include("devices/*/sensors.tsv", "vendors/*/*/*/sensors.tsv") }

tasks.test { lumen.readsTree(this, *tables.files.map { it.relativeTo(lumen.root).path }.sorted().toTypedArray()) }

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "sensors.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "signal.res", lumen.core("lumen-signal").resolve("res"))
    lumen.fileProperty(this, "shared.res", lumen.core("lumen-common-strings").resolve("res"))
    lumen.fileProperty(this, "inter", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
}
