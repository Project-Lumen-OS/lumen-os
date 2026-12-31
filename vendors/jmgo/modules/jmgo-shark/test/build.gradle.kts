// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// jmgo-shark host tests (docs/TESTING.md): ./gradlew :jmgo-shark:check
//   test             JUnit 5 + Truth: DlpPowerTest (the stock sleep / wake light sequence, Turn off screen), DlpEndTest (the light at the end of the guard), SharkCallTest (the
//                    allow list and wire codes = vendors/jmgo/hal-tables/shark), LightTableTest, DlpBrightnessTest (the light level, never
//                    brighter than at the start or than the guard opens it), DlpFlipTest (the projection mode), DlpHeatTest and DmdHeatTest (the
//                    temperatures), HeatGuardTest (the guard over the heat with the tables of the line: every limit from both sides), GuardTableTest
//   robolectricTest  SharkHidlTest: the parcels of each call, as the service of the stock reads them, and a service that starts again
//   pitest           ./gradlew :jmgo-shark:pitest (mutation score of the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

val tables = lumen.moduleDir.resolve("../../hal-tables/shark")

// the light levels of every model that has them, and what the guard over the heat goes by
val data = fileTree(lumen.root) { include("devices/*/hal/light.tsv", "devices/*/hal/dmd.tsv", "vendors/jmgo/lines/*/hal/*.tsv") }.map { it.relativeTo(lumen.root).path }.sorted().toTypedArray()

// the vendor as a test plays it, for the adapter too (vendors/jmgo/hal/jmgo-hidl/test)
sourceSets.test { java.srcDir("vendor") }

tasks.test {
    lumen.fileProperty(this, "shark.functions", tables.resolve("functions.tsv"))
    lumen.fileProperty(this, "shark.transactions", tables.resolve("transactions.tsv"))
    lumen.fileProperty(this, "jmgo.heat", lumen.root.resolve("vendors/jmgo/lines/n5s/hal/heat.tsv"))
    lumen.readsTree(this, *data)
}

pitest {
    targetClasses = setOf("org.lumen.jmgo.*")
}
