// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-audio host tests (docs/TESTING.md): ./gradlew :lumen-audio:check
//   test             JUnit 5 + Truth (test/java): the rules of the output rows, of Auto, of the soundbar, of the vendor path and
//                    of the chip levels, and every chip volume table of the tree
//   robolectricTest  the classes that call Android (test/robolectric), over a sound system and an HDMI-CEC service that
//                    behave as those of Android 14: SoundOutput, PathSwitch, HalSink, DspOwned
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = listOf(lumen.moduleDir.resolve("src"))

lumen.classes("main", src, *listOf("A2dpPick", "AutoPick", "BootSoundRules", "ChipKey", "ChipLevels", "ChipTable", "CodecNames", "Jack", "MediaPath",
    "OutputDevice", "OutputRules", "OutputState", "SinkOrder", "SoundbarMode", "VendorAudioEvents").map { "org/lumen/audio/$it.java" }.toTypedArray())
lumen.androidClasses(src, "org/lumen/audio/SoundOutput.java", "org/lumen/audio/PathSwitch.java")

tasks.test {
    lumen.readsTree(this, "apps/core/lumen-audio/assets", *listOf("devices", "vendors/xgimi/lines", "vendors/xgimi/platforms").flatMap { top ->
        lumen.gsi.resolve(top).listFiles()!!.sorted().flatMap { listOf("$top/${it.name}/audio", "$top/${it.name}/app") }
    }.filter { lumen.gsi.resolve(it).isDirectory }.toTypedArray())
}
