// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// jmgo-tv host tests (docs/TESTING.md): ./gradlew :jmgo-tv:check
//   test             JUnit 5 + Truth: TvKeyTest (the allow list and the numbers of the calls = vendors/jmgo/hal-tables/tvapi), TvPictureTest (what the
//                    stock does with a picture mode and a reset, in its order, and a service that refuses, forgets or is gone)
//   robolectricTest  TvBinderTest: the parcels of each call, as the service of the stock reads and writes them
//   pitest           ./gradlew :jmgo-tv:pitCheck (the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
val tables = lumen.moduleDir.resolve("../../hal-tables/tvapi")

sourceSets.main {
    java {
        srcDir(src)
        exclude("org/lumen/jmgo/tv/TvBinder.java")
    }
}

// the service as a test plays it, for the adapter too (vendors/jmgo/hal/jmgo-hidl/test)
sourceSets.test { java.srcDir("vendor") }

lumen.androidClasses(listOf(src), "org/lumen/jmgo/tv/TvBinder.java")

tasks.test {
    lumen.fileProperty(this, "tv.keys", tables.resolve("keys.tsv"))
    lumen.fileProperty(this, "tv.transactions", tables.resolve("transactions.tsv"))
    lumen.fileProperty(this, "tv.modes", lumen.root.resolve("vendors/jmgo/lines/n5s/hal/picture_modes.tsv"))
}

pitest {
    targetClasses = setOf("org.lumen.jmgo.tv.*")
}
