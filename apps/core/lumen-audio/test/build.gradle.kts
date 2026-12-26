// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-audio host tests (docs/TESTING.md): ./gradlew :lumen-audio:check
//   test             JUnit 5 + Truth (test/java): the rules of the output rows, of what is heard, of Auto, of the soundbar, of the power-on sound, and the
//                    two files that a projector plays when it starts and when it wakes
//   robolectricTest  SoundOutput (test/robolectric), over a sound system and an HDMI-CEC service that behave as those of Android 14
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = listOf(lumen.moduleDir.resolve("src"))

lumen.classes("main", src, *listOf("A2dpPick", "AutoPick", "BootSoundRules", "CodecNames", "Jack", "OutputDevice", "OutputRules", "OutputState", "SoundbarMode")
    .map { "org/lumen/audio/$it.java" }.toTypedArray())
lumen.androidClasses(src, "org/lumen/audio/SoundOutput.java")
sourceSets["robolectricTest"].java.srcDir(lumen.core("lumen-testkit").resolve("robolectric"))

tasks.test { lumen.readsTree(this, "apps/core/lumen-audio/assets", "platform/image/bootanimation.zip") }
