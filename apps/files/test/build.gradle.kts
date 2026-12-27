// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of Files (docs/TESTING.md): ./gradlew :files:check
//   test             the rules in plain Java (ModelTest: kinds, names, order, search, copy, move and delete with free space, cancel and
//                    clashes, archives with the guard against paths that lead out, DLNA), the network folders (SmbTest: the
//                    cryptography and the parsing on published examples; SmbLoopTest: whole sessions against a server on
//                    this computer)
//   robolectricTest  OpenerDoorTest: the child lock before the app that a file opens in; FilesWalkTest: walks with the remote through every page, recorded/ has what each
//                    key does
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

sourceSets["robolectricTest"].java.srcDir(lumen.core("lumen-testkit").resolve("src"))

tasks.named<Test>("robolectricTest") {
    lumen.readsTree(this, "apps/files/test/recorded", "apps/files/res", "apps/core/lumen-common-strings/res")
    systemProperty("lumen.recorded", layout.buildDirectory.dir("recorded").get().asFile.relativeTo(rootDir).path)
}
