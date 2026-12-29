// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-chip-volume host tests (docs/TESTING.md): ./gradlew :lumen-chip-volume:check
//   test             JUnit 5 + Truth (test/java): the levels, the file with the table, and that the projector app of every model brings one
//   robolectricTest  StockVolume, DspOwned (test/robolectric) over a sound system that behaves as that of Android 14
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val models = lumen.models()

tasks.test { lumen.fileProperty(this, "lumen.models", models) }
