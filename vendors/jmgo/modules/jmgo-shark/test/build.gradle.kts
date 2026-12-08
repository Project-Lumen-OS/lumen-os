// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// jmgo-shark host tests (docs/repo/TESTING.md): ./gradlew :jmgo-shark:check  (test/run.sh calls the same)
//   test             JUnit 5 + Truth: DlpPowerTest (the stock sleep / wake light sequence), SharkCallTest (the allow
//                    list and wire codes = vendors/jmgo/hal-tables/shark)
//   android          SharkHidl compiled against Android 14 (the hwbinder transport; no host test can reach a HAL)
//   pitest           ./gradlew :jmgo-shark:pitest (mutation score of the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
val tables = lumen.moduleDir.resolve("../../hal-tables/shark")

sourceSets.main {
    java {
        srcDir(src)
        exclude("org/lumen/jmgo/shark/SharkHidl.java", "org/lumen/jmgo/power/DlpLight.java")
    }
}

sourceSets.named("android") {
    java {
        srcDir(src)
        include("org/lumen/jmgo/shark/SharkHidl.java", "org/lumen/jmgo/power/DlpLight.java")
    }
}

tasks.test {
    lumen.fileProperty(this, "shark.functions", tables.resolve("functions.tsv"))
    lumen.fileProperty(this, "shark.transactions", tables.resolve("transactions.tsv"))
}

pitest {
    targetClasses = setOf("org.lumen.jmgo.*")
}
