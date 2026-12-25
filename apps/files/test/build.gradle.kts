// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of Files (docs/TESTING.md): ./gradlew :files:check
//   test             the rules in plain Java (ModelTest: kinds, names, order, search, copy, move and delete with free space, cancel and
//                    clashes, archives with the guard against paths that lead out, DLNA), the network folders (SmbTest: the
//                    cryptography and the parsing on published examples; SmbLoopTest: whole sessions against a server on
//                    this computer)
//   robolectricTest  the apps on a USB stick (ApkFilesTest)
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
lumen.classes("main", listOf(src), "org/lumen/files/model/*.java", "org/lumen/files/net/Smb2.java", "org/lumen/files/net/Srvsvc.java")
lumen.androidClasses(listOf(src), "org/lumen/files/open/ApkFiles.java")
