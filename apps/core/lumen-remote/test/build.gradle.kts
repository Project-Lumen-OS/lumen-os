// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-remote host tests on Gradle (docs/TESTING.md): ./gradlew :lumen-remote:check
//   test             JUnit 5 + Truth (test/java): RemoteMatchTest (which advertisement is a remote), PairingWindowTest (when it is looked for,
//                    and how hard), RemoteRulesTest (was it reset, is it left alone, is it lost), BootReasonTest (after which restarts
//                    nobody is reminded of the remote), PublicAddressOfTheImagesTest (what every image has to say for a remote that
//                    comes back after a restart)
//   pairingTest      the pairing in a made-up Bluetooth world (test/pairing): what it does in each scenario is recorded in trace.txt
//   keysTest         Remote buttons over stand-ins that draw into a picture (test/keys)
//   robolectricTest  ReminderTest: when the reminder of the remote comes by itself and when it does not, over the real pairing engine
//                    and its window; LowBatteryTest: the battery report of a remote; KeyCodesTest: the numbers of the keys
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

// the window of the reminder is one of the projector app
lumen.app("LumenProjector", "g0082")

tasks.named<Test>("test") { lumen.readsTree(this, "image-plan/layer/plans", "devices", "vendors/xgimi") }
tasks.named<Test>("robolectricTest") { lumen.readsTree(this, "vendors/xgimi/remotes/fixed_keys.tsv", "vendors/xgimi/remotes/key_actions.tsv") }

/** A folder of the build for what a test leaves to look at, from the folder of the tests. */
fun left(name: String) = layout.buildDirectory.dir(name).get().asFile.relativeTo(projectDir).path

lumen.stubs("pairing", "pairing", "org/lumen/remote/RemotePairing.java").configure {
    lumen.fileProperty(this, "pairing.trace", file("pairing/trace.txt"))
    systemProperty("pairing.now", left("pairing/trace.txt"))
}

val models = lumen.models()
lumen.stubs("keys", "keys", "org/lumen/remote/keys/*.java").configure {
    lumen.fileProperty(this, "keys.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "keys.icons", lumen.core("lumen-icons").resolve("res/drawable"))
    lumen.fileProperty(this, "keys.shared", lumen.core("lumen-common-strings").resolve("res"))
    lumen.fileProperty(this, "font.inter", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
    lumen.fileProperty(this, "lumen.models", models)
    systemProperty("java.awt.headless", "true")
    systemProperty("keys.pictures", left("keys"))
}
// the reader of the texts
lumen.file("apps/core/lumen-testkit/robolectric/org/lumen/testkit/AppTexts.java", set = "keysTest")
