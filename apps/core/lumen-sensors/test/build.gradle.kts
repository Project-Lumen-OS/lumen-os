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

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), *listOf("SensorItem", "SensorItems", "SensorValues", "SensorBudget", "SensorSheet",
    "SystemStats").map { "org/lumen/sensors/$it.java" }.toTypedArray())

val tables = fileTree(lumen.root) { include("devices/*/sensors.tsv", "vendors/*/*/*/sensors.tsv") }
tasks.test { lumen.readsTree(this, *tables.files.map { it.relativeTo(lumen.root).path }.sorted().toTypedArray()) }

val modules = listOf("lumen-signal", "lumen-common-strings", "lumen-remote", "lumen-icons", "lumen-ui").map(lumen::core)
lumen.androidClasses(listOf(lumen.moduleDir.resolve("src")) + modules.map { it.resolve("src") }.filter { it.isDirectory }, "org/lumen/sensors/SensorPanel.java")
lumen.resourceNames("org.lumen.projector", *(modules + lumen.moduleDir).map { it.resolve("res") }.toTypedArray())
lumen.resourceNames("org.lumen.icons")

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "sensors.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "signal.res", lumen.core("lumen-signal").resolve("res"))
    lumen.fileProperty(this, "shared.res", lumen.core("lumen-common-strings").resolve("res"))
    lumen.fileProperty(this, "inter", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
}
