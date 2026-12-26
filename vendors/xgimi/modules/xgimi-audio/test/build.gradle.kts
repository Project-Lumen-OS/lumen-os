// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// xgimi-audio host tests (docs/TESTING.md): ./gradlew :xgimi-audio:check
//   test             JUnit 5 + Truth (test/java): the vendor's path of a route and the steps of a switch, the chip levels, every chip volume
//                    table of the tree against its stock, and what the images say about Bluetooth volume
//   robolectricTest  PathSwitch, HalSink, DspOwned (test/robolectric) over a sound system that behaves as that of Android 14
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = listOf(lumen.moduleDir, lumen.core("lumen-audio")).map { it.resolve("src") }

lumen.classes("main", src, *listOf("ChipLevels", "MediaPath", "SinkOrder", "VendorAudioEvents").map { "org/lumen/xgimi/audio/$it.java" }.toTypedArray())
lumen.androidClasses(src, "org/lumen/xgimi/audio/PathSwitch.java")
sourceSets["robolectricTest"].java.srcDir(lumen.core("lumen-testkit").resolve("robolectric"))

val models = lumen.models()
tasks.test {
    lumen.fileProperty(this, "lumen.models", models)
    lumen.readsTree(this, "vendors/xgimi/image/bt_volume.rc", "image-plan/layer/plans",
        *listOf("devices", "vendors/xgimi/lines", "vendors/xgimi/platforms").flatMap { top ->
        lumen.root.resolve(top).listFiles()!!.sorted().flatMap { m ->
            listOf("$top/${m.name}/audio") + (m.resolve("image").listFiles { f -> "_prop" in f.name }?.sorted()?.map { "$top/${m.name}/image/${it.name}" } ?: emptyList())
        }
    }.filter { lumen.root.resolve(it).exists() }.toTypedArray())
}
