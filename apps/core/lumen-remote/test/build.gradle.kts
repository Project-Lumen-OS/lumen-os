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

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")),
    *listOf("BootReason", "RemoteMatch", "PairingWindow", "RepairCandidate", "BondPause", "LostRemote").map { "org/lumen/remote/$it.java" }.toTypedArray())
tasks.named<Test>("test") { lumen.readsTree(this, "image-plan/layer/plans", "devices", "vendors/xgimi") }

// the window of the reminder is one of the projector app
val modules = lumen.root.resolve("apps/core").listFiles()!!.filter { it.resolve("module.conf").isFile }.sorted()
lumen.androidClasses((modules + lumen.projector).map { it.resolve("src") }.filter { it.isDirectory },
    "org/lumen/remote/RemotePairing.java", "org/lumen/remote/LowBattery.java", "org/lumen/remote/keys/KeyTable.java")
lumen.resourceNames("org.lumen.projector", *(modules + lumen.projector).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")
tasks.named<Test>("robolectricTest") { lumen.readsTree(this, "vendors/xgimi/remotes/fixed_keys.tsv", "vendors/xgimi/remotes/key_actions.tsv") }

val src = lumen.moduleDir.resolve("src")
/** A folder of the build for what a test leaves to look at, from the folder of the tests. */
fun left(name: String) = layout.buildDirectory.dir(name).get().asFile.relativeTo(projectDir).path

lumen.stubs("pairing", "pairing", listOf(src, lumen.core("lumen-system").resolve("src")), "org/lumen/remote/RemotePairing.java").configure {
    lumen.fileProperty(this, "pairing.trace", file("pairing/trace.txt"))
    systemProperty("pairing.now", left("pairing/trace.txt"))
}

val models = lumen.models()
lumen.stubs("keys", "keys", listOf(src, lumen.core("lumen-ui").resolve("src")), "org/lumen/remote/keys/*.java").configure {
    lumen.fileProperty(this, "keys.res", lumen.moduleDir.resolve("res"))
    lumen.fileProperty(this, "keys.icons", lumen.core("lumen-icons").resolve("res/drawable"))
    lumen.fileProperty(this, "keys.shared", lumen.core("lumen-common-strings").resolve("res"))
    lumen.fileProperty(this, "font.inter", lumen.core("lumen-ui").resolve("assets/fonts/InterVariable.ttf"))
    lumen.fileProperty(this, "lumen.models", models)
    systemProperty("java.awt.headless", "true")
    systemProperty("keys.pictures", left("keys"))
}
// R of the texts and icons, and the reader of the texts
tasks.named<JavaCompile>("compileKeysJava") { options.sourcepath = options.sourcepath!!.plus(files(tasks.named("resourceNames"))) }
sourceSets["keysTest"].java { srcDir(lumen.core("lumen-testkit").resolve("robolectric")); include("org/lumen/remote/keys/*.java", "org/lumen/testkit/AppTexts.java") }
