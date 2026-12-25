// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The rules that decide whether the installer of a trial may write at all (docs/TESTING.md): ./gradlew :live-installer:check
//   test   JUnit 5 + Truth (test/java): which stock version is open, and which image belongs to which projector
// What the engine does with the answer is played through on made-up partitions by test/run.sh, the suite live-installer.
plugins {
    id("lumen.host-test")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/dsuinstall/Revisions.java", "org/lumen/dsuinstall/Profile.java")
