// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of Files (docs/TESTING.md): ./gradlew :files:check
//   test             the rules in plain Java (ModelTest: kinds, names, order, search, copy, move and delete with free space, cancel and
//                    clashes, archives with the guard against paths that lead out, DLNA), the network folders (SmbTest: the
//                    cryptography and the parsing on published examples; SmbLoopTest: whole sessions against a server on
//                    this computer)
//   robolectricTest  the apps on a USB stick (ApkFilesTest); FilesWalkTest: walks with the remote through every page, recorded/ has what each
//                    key does
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
lumen.classes("main", listOf(src), "org/lumen/files/model/*.java", "org/lumen/files/net/Smb2.java", "org/lumen/files/net/Srvsvc.java")

// what the app is put together from (app.layers)
val modules = listOf("lumen-icons", "lumen-ui", "lumen-common-strings").map(lumen::core)
val res = (modules + lumen.moduleDir).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray()
lumen.androidClasses((modules + lumen.moduleDir).map { it.resolve("src") }.filter { it.isDirectory }, "org/lumen/files/**/*.java")
file("../R_EXTRA_PACKAGES").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.plus("org.lumen.files").forEach { lumen.resourceNames(it, *res) }

sourceSets["robolectricTest"].java.srcDir(lumen.core("lumen-testkit").resolve("src"))
tasks.named<Test>("robolectricTest") {
    lumen.readsTree(this, "apps/files/test/recorded", "apps/files/res", "apps/core/lumen-common-strings/res")
    systemProperty("lumen.recorded", layout.buildDirectory.dir("recorded").get().asFile.relativeTo(rootDir).path)
}
