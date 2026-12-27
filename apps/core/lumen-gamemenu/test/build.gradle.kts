// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of the game menu (docs/TESTING.md): ./gradlew :lumen-gamemenu:check
//   test             JUnit 5 + Truth (test/java): GmModelTest (the rules), GmFocusTest (where a key leads), GmThemeTest (the picture of a device), GmMotionTest (focus, popup, rows), Gm3dTest (the model on the card, its reader and its motion),
//                    PictureTest (the still picture that holds its place)
//   controllerTest   GmControllerTest (test/controller): the keys and the picture of the device, over stand-ins for the window
//   robolectricTest  GameMenuTest (test/robolectric): the way in from the projector menu, the first game, a controller that the GPU does not draw, a unit without it,
//                    the credits
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

// the menu that it hangs on is the one of the projector app
lumen.app("LumenProjector", "g0082")

tasks.test {
    lumen.fileProperty(this, "gm3d", lumen.moduleDir.resolve("assets/gm3d"))
    lumen.fileProperty(this, "pictures", lumen.moduleDir.resolve("assets/gamemenu"))
}

lumen.stubs("controller", "controller", "org/lumen/projector/panel/GmController.java")
