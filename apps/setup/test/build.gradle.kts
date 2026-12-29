// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen Setup host tests on Gradle (docs/TESTING.md): ./gradlew :setup:check
//   test             FirstLocale: the language of the first screen; StepPath: the way through the steps
//   robolectricTest  SetupState on Android's own preferences (test/robolectric): what is left when the process dies;
//                    SetupScreensTest: the steps and their questions in every language, and where the focus goes;
//                    FinisherTest: the end of the setup, and what it leaves on when a part of it fails;
//                    WifiAttemptTest: what a try to join a network has come to; NetworkStepTest: its pages;
//                    WifiTextTest: every space of a name and a password arrives as typed;
//                    UnitWatchTest: a projector app that answers late
//                    FlowTest: the rules behind the steps (the counter, the search for the remote, the networks, the order of the
//                    languages, a QR code that a phone can read)
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "setup.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "shared.res", lumen.core("lumen-common-strings").resolve("res"))
    lumen.fileProperty(this, "inter", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
}
