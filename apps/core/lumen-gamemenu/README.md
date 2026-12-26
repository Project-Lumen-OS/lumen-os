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
| `GmModel` | items, rules, presets and the way of the focus, plain Java |
| `GmController` | the state and the keys of an open menu |
| `GmView` | its drawing. `GmMotion` says how far each thing has moved, plain Java, `GmTexts` what an item and its values are called, `GmIcons` has the icons |
| `GmOverlays` | the layers over the game: crosshair and frame counter |
| `Gm3d*` | the turning controller on the GPU. Without it `GmPicture` leaves the still picture in `assets/gamemenu` on the card ([tools/gm3d](tools/gm3d/README.md)) |

An app starts it with `GameMenu.install(context, io, host)`. With `io` null the unit has no game menu, and only the credits of
the pictures go to the page Licences. The projector menu (`lumen-menu`) knows the module as `GameMenuEntry` and works without it:
the held gear does what it does without a game menu, and the key "Game menu" of a remote opens the page Game.

Settings of the user stay in the preferences `lumen_gamemenu`.

Tests: `./gradlew :lumen-gamemenu:check`.
