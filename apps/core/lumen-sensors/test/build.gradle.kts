// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-sensors host tests (docs/TESTING.md): ./gradlew :lumen-sensors:check
//   test             JUnit 5 + Truth (test/java): the budget of the vendor calls, the rows, the kernel files, and the
//                    tables of the models
// What a model's reader asks its vendor is tested with the HAL adapter of its family (vendors/<vendor>/hal/<adapter>/test).
plugins {
    id("lumen.host-test")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), *listOf("SensorItem", "SensorItems", "SensorValues", "SensorBudget", "SensorSheet",
    "SystemStats").map { "org/lumen/sensors/$it.java" }.toTypedArray())

val tables = fileTree(lumen.gsi) { include("devices/*/sensors.tsv", "vendors/*/*/*/sensors.tsv") }
tasks.test { lumen.readsTree(this, *tables.files.map { it.relativeTo(lumen.gsi).path }.sorted().toTypedArray()) }
