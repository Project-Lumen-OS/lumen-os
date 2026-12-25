// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the game menu (docs/TESTING.md): ./gradlew :lumen-gamemenu:check
//   robolectricTest  GameMenuTest (test/robolectric): the way in from the projector menu, the first game, a unit without it,
//                    the credits
// Rules, keys, pictures, texts and the packed models still run from test/run.sh and test/gm3d/run.sh.
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

// the menu that it hangs on reaches into most of the shared modules, as in every projector app
val modules = lumen.gsi.resolve("apps/core").listFiles()!!.filter { it.resolve("module.conf").isFile }.sorted()
val app = lumen.gsi.resolve("apps/LumenProjector/core")
lumen.androidClasses(modules.map { it.resolve("src") }.filter { it.isDirectory } + app.resolve("src"), "org/lumen/projector/panel/GameMenu.java",
    "org/lumen/projector/panel/AppStore.java")
lumen.resourceNames("org.lumen.projector", *(modules + app).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")
