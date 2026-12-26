// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the game menu (docs/TESTING.md): ./gradlew :lumen-gamemenu:check
//   test             JUnit 5 + Truth (test/java): GmModelTest (the rules), GmMotionTest (focus, popup, rows), Gm3dTest (the model on the card, its reader and its motion),
//                    PictureTest (the still picture that holds its place)
//   controllerTest   GmControllerTest (test/controller): the keys and the picture of the device, over stand-ins for the window
//   robolectricTest  GameMenuTest (test/robolectric): the way in from the projector menu, the first game, a controller that the GPU does not draw, a unit without it,
//                    the credits
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = listOf(lumen.moduleDir, lumen.core("lumen-hdmiports")).map { it.resolve("src") }
lumen.classes("main", src + lumen.core("lumen-ui").resolve("src"), *listOf("GmModel", "GmMotion", "Gm3dModel", "Gm3dMotion", "Gm3dGate").map { "org/lumen/projector/panel/$it.java" }.toTypedArray())
tasks.test {
    lumen.fileProperty(this, "gm3d", lumen.moduleDir.resolve("assets/gm3d"))
    lumen.fileProperty(this, "pictures", lumen.moduleDir.resolve("assets/gamemenu"))
}

lumen.stubs("controller", "controller", src, "org/lumen/projector/panel/GmController.java")
tasks.named<JavaCompile>("compileControllerJava") { options.sourcepath = options.sourcepath!!.plus(files(tasks.named("resourceNames"))) }

// the menu that it hangs on reaches into most of the shared modules, as in every projector app
val modules = lumen.root.resolve("apps/core").listFiles()!!.filter { it.resolve("module.conf").isFile }.sorted()
lumen.androidClasses((modules + lumen.projector).map { it.resolve("src") }.filter { it.isDirectory }, "org/lumen/projector/panel/GameMenu.java",
    "org/lumen/projector/panel/AppStore.java")
lumen.resourceNames("org.lumen.projector", *(modules + lumen.projector).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray())
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.remote.art")
