# The MT9681 adapter

What the projector app has alone on XGIMI's projectors with the MT9681 chip: the X50, TITAN, RS30, MIRA and AURA lines and the Dangbei S9 Ultra Max. Everything
else in this app comes from [apps/LumenProjector](../../../../apps/LumenProjector/README.md) and the shared modules of `apps/core`. The recipe is
`vendors/xgimi/platforms/mt9681/app/LumenProjector.layers`.

The package on the projector is called `org.lumen.x50.projector`, because the X50 was the first of them. Older images, the Store and stored settings know it by
that name, so it stays. In the code it stands only in the folder `src/org/lumen/x50/projector`, with the three classes that others start by their name: the
receivers `KeyReceiver` and `SourceReceiver` of older images, and `LauncherActivity`, the tile that launchers keep.

## Where to find what

All of it is in `src/org/lumen/projector`, with the folders that the other adapters have too.

| folder | what |
| --- | --- |
| (top) | `Family` answers the core. `Mt9681Modules` starts the parts of the app in their order, `Mt9681Keys` and `Mt9681Menu` are its keys and its menu. `Mt9681Part` is an optional part, `Mt9681Parts` asks those that this app has |
| `model` | which projector this is and what its stock has: `Unit`, `ModelMenu` and `StockLight` (the tables of the model), `ModelRows` (its rows of the menu), `FirmwareRows`, `RealCinema` |
| `hal` | the way to the vendor: `Gmpf` with the guards, a client for each subject (`GeometryGmpf`, `PictureGmpf`, `HdmiGmpf`, ...), `Clients` with all of them, the allow list `GmpfCall`, the thread "lumen-hal", the events |
| `panel` | the menu: `Mt9681Features` puts it together, each `Mt9681...Rows` is a page, a list of rows (`Mt9681Row`: what the row takes, how it is read, what the stock asks and refuses, what is sent), `Mt9681Rules` has what the stock refuses for several rows at once, `MenuTokens` the words of the rows and their numbers at the vendor, `MenuHost` the window |
| `picture`, `display`, `video` | picture modes, light level, iris, colours, the values that Lumen holds against the vendor's resets; 3D; the cards of the video formats and IMAX |
| `geometry` | focus, keystone, placement, and what an open page owes the vendor (`GeometryOwed`) |
| `game`, `audio`, `source`, `cec` | the game mode, the sound, its equalizer and the path of its output, the HDMI input on screen, HDMI-CEC |
| `eye`, `power` | the card over the cover of the eye protection, the sleep, the light that goes off, and what the vendor is told before a power off (`ModelMenu.haltStop`: only where the stock of the model was read) |
| `dream` | the light during a screensaver. The rest of the screensaver is shared |
| `ak`, `setup`, `diag`, `sys` | one class each, what the shared auto keystone screen, Lumen Setup, the row Diagnostics and the 120 Hz of the menus ask of this family |
| `modules` | what Lumen Core and the modules of the Store get here: the light, the vendor's dynamic black, the frames of the picture, Dolby Vision black, multichannel sound, the fans, the Bluetooth 3D glasses |
| `parts/<part>` | what only some models have, a folder for each: its row, its calls, its screen |

A class called `Mt9681...` answers something that every projector app has, so it has brothers such as `GmpfZoom` and `Play6Zoom`. The others are only here.

## How a row reaches the vendor

```
panel/Mt9681PictureRows  ->  picture/PictureSequences  ->  picture/PictureHal  ->  hal/PictureGmpf  ->  hal/Gmpf  ->  org.lumen.hal.AidlTransport
the row and its words        the stock's order of calls        one method, one call        values checked       guards         the only place that sends
```

- **A sequence is what the stock does**, call by call, and its comment names the place in the stock. It takes the client itself. An interface (`PictureHal`, `GeometryHal`,
  `ZoomHal`, `EyeHal`) is there only where a test plays that part of the vendor alone. All other tests answer below the clients, at the parcel (`FakeVendor`).
- **Only what is in `GmpfCall` can go out.** The list is one for all clients, made of `calls.tsv` by `./gradlew generateHalCodes`. `./gradlew :image-plan:appRules` compares it with that list and with the
  calls of every firmware (`vendors/xgimi/hal-tables/gmpf-aidl`), and `dexRules` asks the finished package again.
- **Fail closed.** An interface with an unknown hash gets nothing, a call that this firmware does not have is not sent, and neither is one whose row the stock of the model
  does not have. No motor, corner or placement moves on a model until its table says that somebody has read these calls in its own stock (`ModelMenu.MOVES`, the row `proven`).
- **After every write the vendor is asked again.** The menu shows what it answers. A value that none of the options names is the word "" (`Mt9681Rows.word`): the list stays open and says Other.
  A read that fails throws, and the row stays without a value. A row that means nothing now, as those of an HDMI input without one, is hidden.
- **The rules answer from the state that they are given**, never from what was read last: `Mt9681Features.Reads` goes with it (`MenuState.source`).
- **Nothing is taken without its mark.** `GeometryOwed.owe` and `Marks` say whether the disk has it, and without it the call does not go out ([docs/STATE.md](../../../../docs/STATE.md#what-lumen-borrows)).
- **The light has to come back.** Whoever puts it out asks again until the vendor has taken the on (`Mt9681LampOff`, `VendorSleep`, `Mt9681SwitchBlank`), until the next word about the light.
- **A vendor that starts again knows nothing.** `VendorEvents` waits for each new process, gives it the callbacks, and then everybody who asked with `whenConnected` tells it
  what it has to know. The callback for the heat is among them: the guard is the vendor's, and only the app turns the projector off (`HeatEvents`). The others are the path of the sound, the input on the window, the equalizer, the held picture values, the stop of a motor that got lost. `VendorRestartTest` plays it over the whole app.
- Calls never go out on the main thread. The menu, "lumen-hal", the focus and the cards of the geometry have a thread each, and on each one call follows the other.

Never sent: 56 generateLogoByTrapezoid (the vendor draws its boot logo by itself), the numbers for XGIMI's statistics, and the factory channel for brightness.

### A new call

1. A line in `calls.tsv` with the number, the values that may go out and who sends the call in the stock, then `./gradlew generateHalCodes`, which writes `GmpfCall`.
2. A method in the client of its subject, and the row in its `Mt9681...Rows`. `ModelRows.BASE` names a row that every model has, `rows` in `hal/stock_rows.tsv` one that only some have. If those need classes of their own, it is a part, as `parts/altitude`.
3. A door in `VendorDoors` of the tests: `VendorGuardTest` then calls it with every number, on every model and firmware.

## What a model has

Data, never code. `hal/stock_rows.tsv` and `hal/picture_modes.tsv` of the model or its line are assets of the app. `ModelMenu` describes the keys. A row of the menu needs
three things: the menu of the model shows it, the tables name it, and the part behind it is in the app. `StockTablesTest` and the task `isolation` hold them together.

**A part** is a feature of the recipe (`../mt9681-aidl.features`): the folder `parts/<part>`, its texts and its entries in the manifest (`manifest/<part>.xml`). An app
without the part has nothing of it. A family names its parts twice, in `app/LumenProjector.parts` for the recipe and in the class `Parts` beside it for the code, and
`PartsTest` compares the two. A new one is a folder with its class `...Part`, a client that extends the one whose calls it needs, a line in the table, and its name in the families
that have it ([README-apps.md](../../../../image-plan/README-apps.md)).

## Eye protection

The detector and the black cover belong to LumenEyeGuard ([README](../../apps/eyeguard/README.md)). `EyeCover` is the one rule here: while its cover is in front, or nobody can say
what is, no key, tile, request or page of this app opens anything, because light would come out over the cover. Only the gear key opens `EyeCard`, the switch with the question
of the stock. Nothing is sent before the answer. For the same reason the windows of this app are activities and never overlays: the cover always lies above them.

## Tests

`./gradlew :mt9681-aidl:check`. The tests lie in the packages of what they ask about, and the head of `test/build.gradle.kts` lists them. Most of them play an evening: the real menu of
every model over a vendor that writes down what it hears (`Mt9681Evening`, `FakeVendor`). `VendorGuardTest` calls everything with every number, on every model and firmware.

## Files for the image

`image/`: the permission to pair the remote before anybody can answer a dialog, the copy of the unit's laser tables for the light at f/5.5 and f/7, and the SELinux rules of the
frame capture.
