// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen Setup host tests on Gradle (docs/TESTING.md): ./gradlew :setup:check
//   test             FirstLocale: the language of the first screen; StepPath: the way through the steps
//   robolectricTest  SetupState on Android's own preferences (test/robolectric): what is left when the process dies;
//                    SetupScreensTest: the steps and their questions in every language, and where the focus goes;
//                    FinisherTest: the end of the setup, and what it leaves on when a part of it fails;
//                    WifiAttemptTest: what a try to join a network has come to; NetworkStepTest: its pages
//                    FlowTest: the rules behind the steps (the counter, the search for the remote, the networks, the order of the
//                    languages, a QR code that a phone can read)
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/setup/FirstLocale.java", "org/lumen/setup/StepPath.java")

val modules = listOf("lumen-common-strings", "lumen-system", "lumen-ui", "lumen-icons", "lumen-remote-art", "lumen-qr").map(lumen::core)
val res = (modules + lumen.moduleDir).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray()
lumen.androidClasses((modules + lumen.core("lumen-remote") + lumen.moduleDir).map { it.resolve("src") }.filter { it.isDirectory }, "org/lumen/setup/SetupActivity.java")
for (p in listOf("org.lumen.setup", "org.lumen.icons", "org.lumen.remote.art")) lumen.resourceNames(p, *res)

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "setup.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "shared.res", lumen.core("lumen-common-strings").resolve("res"))
    lumen.fileProperty(this, "inter", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
}
