// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of lumen-testkit (docs/TESTING.md): ./gradlew :lumen-testkit:check
//   robolectricTest  HeldThreadsTest: when the threads of an app work in a Robolectric test, and in which order; HangsTest: the end of
//                    a JVM whose test hangs
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}
