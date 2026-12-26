// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the Play 6 adapter on Gradle (docs/TESTING.md): ./gradlew :play6-hidl:check
//   test             P6AfRulesTest: what the vendor says about its autofocus
//   robolectricTest  Play6DeviceStateTest: what Lumen Home hears of the battery and of the tiles; Play6SetupEventsTest: the remote
//                    module that starts late, as Lumen Setup hears of it; Play6StartTest: the start gate and the order behind it; LampStandbyTest: the standby with the light off, also over HDMI-CEC;
//                    Play6EqualizerTest, panel/Play6PeqPageTest: the equalizer; Play6SensorsTest: the sensors;
//                    Play6EventsTest: how the vendor is asked for its events; Play6LightModesTest: the lamp and the light of the closed projector
//                    Play6CornersTest, Play6ZoomTest: the calls of the four corners and of zoom and shift
//                    Play6ScreensaverTest: the light while a screensaver runs
//                    Play6HandshakeTest: what the vendor hears first in a boot
//                    Play6UpdateTest: the settings after an update
//                    Play6GuardTest (gmpf/test/vendor SetterGuard): what a setter sends for every number
//                    Play6EyeTest (gmpf/test/eyes): somebody in front of the lens, with both kinds of detectors
//                    Play6LiveMenuTest: its menu over the vendor: no row and no option is dead, and the picture mode has one name on the
//                    card, in its list and on its page
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/projector/P6AfRules.java")

// the classes of the adapter come before those of the core with the same names, as in the recipe of the app
val modules = listOf("apps/core", "vendors/xgimi/modules").flatMap { lumen.gsi.resolve(it).listFiles()!!.sorted() }
    .filter { it.resolve("module.conf").isFile }
val app = lumen.projector
val adapter = listOf("play6-hidl", "hidl", "gmpf-base").map { lumen.moduleDir.resolveSibling(it) }
lumen.androidClasses((adapter + app + modules).map { it.resolve("src") }.filter { it.isDirectory },
    "org/lumen/projector/device/DeviceStateProvider.java", "org/lumen/projector/setup/SetupEvents.java",
    "org/lumen/projector/power/Play6Sleep.java", "org/lumen/projector/App.java")
lumen.androidClasses((adapter + app + modules).map { it.resolve("src") }.filter { it.isDirectory }, "org/lumen/projector/audio/Play6Peq.java",
    "org/lumen/projector/panel/PeqPage.java", "org/lumen/projector/panel/GmpfSensorReader.java")
lumen.resourceNames("org.lumen.projector", *(modules + app + adapter).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")
sourceSets["robolectricTest"].java.srcDirs(listOf("gmpf/test/vendor", "gmpf/test/eyes", "hidl/test/robolectric").map { lumen.moduleDir.resolveSibling(it) })
// the models with their finished menus, and the menu in its window
sourceSets["robolectricTest"].java.srcDirs(listOf("support", "screen").map { lumen.core("lumen-menu").resolve("test/$it") } + lumen.core("lumen-system").resolve("test/support"))

val models = lumen.models()
tasks.named<Test>("robolectricTest") {
    lumen.fileProperty(this, "lumen.models", models)
    lumen.readsTree(this, "platform/image/lumen_legacy_names.tsv", "devices/g0058/sensors.tsv", "devices/g0058/hal", "vendors/xgimi/hal-tables/gmpf-hidl")
}
