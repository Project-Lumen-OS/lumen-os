// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the JMGO adapter on Gradle (docs/TESTING.md): ./gradlew :jmgo-hidl:check
//   robolectricTest  JmgoMenuTest: the menu of every model with this adapter names the rows that the adapter serves, and Lumen Home hides the
//                    tiles of the others; JmgoFeaturesTest: each row over a vendor that keeps what it is sent; FirstLightTest: the limit of the
//                    light over a restart of the app; JmgoDreamLightTest: what a screensaver borrows of it; JmgoStartTest: the parts of the app, the display that goes off and on, the power key
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

// the classes of the adapter come before those of the core with the same names, as in the recipe of the app
val modules = listOf("apps/core", "vendors/jmgo/modules").flatMap { lumen.gsi.resolve(it).listFiles()!!.sorted() }.filter { it.resolve("module.conf").isFile }
val folders = listOf(lumen.moduleDir) + lumen.projector + modules
lumen.androidClasses(folders.map { it.resolve("src") }.filter { it.isDirectory }, "org/lumen/projector/App.java", "org/lumen/projector/Family.java",
    "org/lumen/projector/KeyReceiver.java", "org/lumen/projector/home/PanelRequestReceiver.java", "org/lumen/projector/device/DeviceStateProvider.java")
lumen.resourceNames("org.lumen.projector", *folders.map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")
// the vendor as a test plays it, and the models with their finished menus
sourceSets["robolectricTest"].java.srcDirs(lumen.gsi.resolve("vendors/jmgo/modules/jmgo-shark/test/vendor"), lumen.core("lumen-menu").resolve("test/support"))

val models = lumen.models()
tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "lumen.models", models)
    lumen.readsTree(this, "devices/kd11cn/hal")
}
