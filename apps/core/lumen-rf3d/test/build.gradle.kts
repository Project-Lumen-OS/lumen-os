// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-rf3d host tests (docs/TESTING.md): ./gradlew :lumen-rf3d:check
//   test     JUnit 5 + Truth (test/java):
//            LifeTest (every way there and back, in a made-up projector with time of its own), Mt7920Test (when the chip is written, and when never),
//            EyesTest (left and right over a jump of the beat), TimingTest (the beat of the screen on the clock of the chip), DisplayTest (Android and the glasses at one chip),
//            InitServicesTest (the name of the vendor's service)
plugins { id("lumen.host-test") }

tasks.test { lumen.readsTree(this, "apps/core/lumen-rf3d/assets/lumen_rf3d") }
