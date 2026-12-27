# lumen-gamemenu: the game menu

The menu over an HDMI game: hold the gear while the game mode runs. A dock with three presets and the tiles of the model, the
card of the console with its controller, the crosshair and the frame counter.

Only a projector whose menu profile has `"game_menu": {"enabled": true}` gets this module, with `module lumen-gamemenu` in the
recipe of its app. `assembleApps` refuses the one without the other, so no app has the 1.7 MB of models and pictures for nothing, and no key
opens a menu that is not there.

| class | what it does |
|---|---|
| `GameMenu` | the way in, the window, the watcher of the game mode |
| `GameMenu.Io` | what the menu reads and writes on the projector. The projector app has one for every family, `GameMenuIo`: it turns the menu's numbers into the vendor's, and `game/GameWrites` sends them |
| `GmItem` | the items: one entry each with its group, its name, its icon, its values and the text over them. A new item is one entry here and its token in `GameProfile.ITEMS` of `lumen-menu` |
| `GmModel` | what this unit has of the items, the vendor's values and the menu's, what refuses what (`GmRefusal`) and the writes of a preset (`GmPreset`). With it, plain Java too: `GmFocus` where a key leads, `GmTheme` which picture stands for the device, `GmShift` the lines of the screen shift |
| `GmController` | the state and the keys of an open menu |
| `GmView` | its drawing, in parts: `GmStatusCard` the device, `GmDock` the tiles and the presets, `GmPopup` the values of a tile, `GmNotes` the question, the notes and the screen shift; `GmPart` is what they share. `GmMotion` says how far each thing has moved, plain Java, `GmTexts` what is said of the values of now, `GmIcons` has the icons (`GmSpot`: an item, a preset or a `GmSign`) |
| `GmOverlays` | the layers over the game: crosshair and frame counter |
| `Gm3d*` | the turning controller on the GPU. Without it `GmPicture` leaves the still picture in `assets/gamemenu` on the card |

An app starts it with `GameMenu.install(context, io, host)`. With `io` null the unit has no game menu, and only the credits of
the pictures go to the page Licences. The projector menu (`lumen-menu`) knows the module as `GameMenuEntry` and works without it:
the held gear does what it does without a game menu, and the key "Game menu" of a remote opens the page Game.

Settings of the user stay in the preferences `lumen_gamemenu`.

## The controller

`assets/gm3d/<theme>.lgm` are the models, `env.lge` the light of the room, `assets/gamemenu/<theme>.webp` the still picture of each. They were made once out of fan models with the licence
CC BY 4.0: the DualSense by Taohid Animation, the Xbox One controller by paxillop, which is also the controller without a brand, and the Joy-Cons by Wille Evensson. Logos and symbols are
gone, the meshes are reduced. `GmLicences` has the credits that the licence asks for, and they stay with the files.

`Gm3dModel` is the only reader. It checks every offset, size and index before the GPU sees one, and `Gm3dTest` asks each file for its budget: 1.5 MB, textures of at most 512 px, less than
60000 triangles. The still picture stays when a file is bad, when the window draws in software, when no first frame comes in 2.5 s, or after `setprop debug.lumen.gm3d 0`. The log
`LumenGameMenu` says how long the first frame took and how many came late.

Tests: `./gradlew :lumen-gamemenu:check`.
