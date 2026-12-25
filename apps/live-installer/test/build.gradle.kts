// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the installer of Lumen OS Live (docs/TESTING.md): ./gradlew :live-installer:check
//   test             the rules that decide whether it may write at all, JUnit 5 + Truth (test/java): which stock version is
//                    open, and which image belongs to which projector
//   robolectricTest  on Android 14 without a device (test/robolectric): its texts (InstallerTextsTest), its screens in every
//                    language (InstallerScreensTest)
// What the engine does with the answer is played through on made-up partitions by test/run.sh, the suite live-installer.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
lumen.classes("main", listOf(src), "org/lumen/dsuinstall/Revisions.java", "org/lumen/dsuinstall/Profile.java")

val modules = listOf("lumen-snapshot", "lumen-fwcopy", "lumen-icons", "lumen-ui", "lumen-download", "lumen-common-strings", "lumen-privacy", "lumen-stats").map(lumen::core)
lumen.androidClasses(listOf(src) + modules.map { it.resolve("src") }.filter { it.isDirectory },
    "org/lumen/dsuinstall/InstallActivity.java", "org/lumen/dsuinstall/AboutActivity.java", "org/lumen/dsuinstall/WriteActivity.java")
val res = (modules + lumen.moduleDir).map { it.resolve("res") }.filter { it.isDirectory }
lumen.resourceNames("org.lumen.dsuinstall", *res.toTypedArray())
lumen.resourceNames("org.lumen.icons")

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "installer.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "shared.res", lumen.core("lumen-common-strings").resolve("res"))
    lumen.fileProperty(this, "report.res", lumen.core("lumen-report").resolve("res"))
    lumen.fileProperty(this, "inter", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
}
