// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-remote host tests on Gradle (docs/TESTING.md): ./gradlew :lumen-remote:check
//   test             JUnit 5 + Truth: BootReasonTest (after which restarts nobody is reminded of the remote),
//                    PublicAddressOfTheImagesTest (what every image has to say for a remote that comes back after a restart)
//   robolectricTest  ReminderTest: when the reminder of the remote comes by itself and when it does not, over the real pairing engine
//                    and its window; LowBatteryTest: the battery report of a remote
// The pairing itself runs from run.sh (a made-up Bluetooth world, the traces of the engines before it), Remote buttons from keys/run.sh.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/remote/BootReason.java")
tasks.named<Test>("test") { lumen.readsTree(this, "image-plan/layer/plans", "devices", "vendors/xgimi") }

// the window of the reminder is one of the projector app
val modules = lumen.gsi.resolve("apps/core").listFiles()!!.filter { it.resolve("module.conf").isFile }.sorted()
val app = lumen.gsi.resolve("apps/LumenProjector/core")
lumen.androidClasses(modules.map { it.resolve("src") }.filter { it.isDirectory } + app.resolve("src"),
    "org/lumen/remote/RemotePairing.java", "org/lumen/remote/LowBattery.java")
lumen.resourceNames("org.lumen.projector", *(modules + app).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")
