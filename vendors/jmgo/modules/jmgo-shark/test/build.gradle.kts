// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// jmgo-shark host tests (docs/TESTING.md): ./gradlew :jmgo-shark:check
//   test             JUnit 5 + Truth: DlpPowerTest (the stock sleep / wake light sequence, Turn off screen), SharkCallTest (the
//                    allow list and wire codes = vendors/jmgo/hal-tables/shark), LightTableTest, DlpBrightnessTest (the light level, never
//                    brighter than at the start), DlpFlipTest (the projection mode), DlpHeatTest (the temperatures)
//   android          SharkHidl compiled against Android 14 (the hwbinder transport; no host test can reach a HAL)
//   pitest           ./gradlew :jmgo-shark:pitest (mutation score of the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
val tables = lumen.moduleDir.resolve("../../hal-tables/shark")
// the light levels of every model that has them
val lights = fileTree(lumen.root) { include("devices/*/hal/light.tsv") }.map { it.relativeTo(lumen.root).path }.sorted().toTypedArray()

sourceSets.main {
    java {
        srcDir(src)
        exclude("org/lumen/jmgo/shark/SharkHidl.java", "org/lumen/jmgo/power/DlpLight.java")
    }
}

// the vendor as a test plays it, for the adapter too (vendors/jmgo/hal/jmgo-hidl/test)
sourceSets.test { java.srcDir("vendor") }

sourceSets.named("android") {
    java {
        srcDir(src)
        include("org/lumen/jmgo/shark/SharkHidl.java", "org/lumen/jmgo/power/DlpLight.java")
    }
}

tasks.test {
    lumen.fileProperty(this, "shark.functions", tables.resolve("functions.tsv"))
    lumen.fileProperty(this, "shark.transactions", tables.resolve("transactions.tsv"))
    lumen.fileProperty(this, "jmgo.heat", lumen.root.resolve("vendors/jmgo/lines/n5s/hal/heat.tsv"))
    lumen.readsTree(this, *lights)
}

pitest {
    targetClasses = setOf("org.lumen.jmgo.*")
}
