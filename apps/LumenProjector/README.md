# LumenProjector

The app that is the projector: its menu, its keys, its picture, light and geometry. There is one for all makers, and the folder of a file says whose it is.

| folder | what |
| --- | --- |
| `core` | what every projector app does, whoever made the projector: the process and its boot, the keys of the remote, the door to the menu, recent apps, the choice of the home screen, memory |
| `parts/<part>` | what only some of them do, and more than one adapter serves. Each folder is one part with its classes, texts and manifest entries, and a recipe takes it with `feature <part>` |
| `app.modules` | what every recipe includes: `core`, the door to `parts`, and the shared modules of `apps/core` |
| `AndroidManifest.xml` | what belongs to the app `org.lumen.projector` itself. The Z9X HB and the JMGO line patch it, the Play 6 and the MT9681 have their own. Every module, part and adapter brings its components and permissions in `manifest/<name>.xml` |
| `vendors/<maker>/hal/<interface>` | everything that one interface to the hardware has alone: the clients with their codes, the rows of the menu, its own screens and texts |
| `vendors/xgimi/app` | the lines that every recipe of an XGIMI projector app includes, and those with the gmpf interface |

The windows, the pages and their rows are a shared module, [lumen-panel](../core/lumen-panel/README.md). How long a panel stays without a key is one table with its reasons there, `Stay`.

`core` and `parts` name no maker and no interface. They ask the class `Family` of the adapter, or an interface of their own that the adapter implements, as `ZoomIo` and `AkHost`.

| part | what | what it asks of the adapter | needs |
| --- | --- | --- | --- |
| `overlay-host` | the texts and themes of an app whose menu is an overlay window, the app keys, the events of the HDMI app | | |
| `activity-host` | the window of an app that adds no overlay windows: its menu is one translucent activity | | |
| `icon` | icon and banner of `org.lumen.projector` | | |
| `menu-requests` | the pages and tiles that other apps ask for | | `power-key` |
| `power-key` | the power key and its menu, sleep, the sleep timer, whether the display is on (`ScreenState`), what the vendor stops before a power off (`VendorHalt`) | `SleepPath`, `VendorHalt.Vendor` | |
| `heat-end` | the end of a projector that is too hot, whose fan has stopped or whose temperature nobody knows: the warning with its seconds, the power off, the word at the next start, the lines of `heat.txt` in a problem report | who guards calls `HeatEnd` | `power-key` |
| `heat-events` | hears a vendor whose own service guards over the heat, and which of its words end the projector (`heat_events.tsv` of the maker) | gives `HeatEvents.heard` to the vendor, and says whether it has it | `heat-end` |
| `update-state` | hears that an update is at work | | `power-key` |
| `deep-sleep` | what the vendor wants to be told before the chip sleeps | `StrPrepare.Vendor` | |
| `geometry` | the base of the cards that adjust the picture, who has the motors, held motors and how each one stops, what keeps the picture where it is (a game at top speed, 3D), the one gate of what the network API moves (`NetworkSteps`), closes owed to the vendor, the level angles of the keystone page | `CardIo`, `CardVendor`, `GeometryLimit.Vendor`, `LevelAngles.Vendor` | `game-mode` |
| `placement` | how the projector stands: table or ceiling, in front of the screen or behind it | | |
| `focus` | the card of the manual focus | `FocusCard.Lens` | |
| `corners` | the card of the four corners, and one corner moved without it for the network API | `CornersIo` | `geometry` |
| `rotation` | the card of the picture rotation | `RotateIo` | `geometry` |
| `zoom` | the screen of the zoom, the lens shift and the screen shift | `ZoomIo`, `ShiftIo` | `geometry` |
| `zoom-steps` | the steps of a motor zoom without a screen, for the network API | | `zoom` |
| `lens-memory` | the stored positions of a motor lens: the list, its page, the way back to one without the autofocus of the vendor, the recall of the network API | `LensMemoryHal`, `LensSnapshot.Lens`, `LensMemoryHost` | `geometry` |
| `autofocus-card` | the card and the tips of an autofocus | `AfCardHost` | |
| `auto-keystone` | the pattern and the steps of the auto keystone | `AkHost` | |
| `game-mode` | the game mode that goes on and off by itself, and what a console gets | `GameHal`, `GameSession.Host`, `GameHold.Host` | |
| `game-items` | the values of the game menu on their way to the vendor and back | `GameMenuIo.Unit` | `game-mode` |
| `quick-3d` | the one run of 3D | `StereoRun.Unit` | |
| `video-format` | the cards of HDR, Dolby Vision and Dolby sound | `VideoFormat.Hal` | |
| `picture-modes` | the picture modes and colour temperatures of the model, `hal/picture_modes.tsv` | | |
| `equalizer` | the equalizer of the built-in speaker: the curves of the user, when they are written, the page | `PeqEngine.Vendor` | |
| `earc` | the sound format over eARC | `Family.earcStatus` | |
| `hdmi-core-caps` | what Lumen Core reads of CEC and EDID | | |
| `setup-bridge` | what Lumen Setup may ask | a subclass of `SetupBridge` | |
| `remote-host` | the pairing of the remote | | `power-key`, `setup-bridge` |
| `voice` | the host of the voice assistant | `KeyActions` | |
| `screensaver` | the idle time, the clock, the light while a screensaver runs, the sleep after it, and its rows of the menu | `ScreensaverLight`, `SleepPath` | `power-key` |
| `diagnostics` | the row Diagnostics and the lines of its text | a `DiagPanel.Source` with the text | |

## A projector of another maker

The smallest recipe is `include apps/LumenProjector/app.modules`, the adapter of the maker, and `feature overlay-host icon`. It gives an app that starts, takes keys and opens its menu. The
model or its line brings `audio/chip_volume.tsv`, the levels that its chip keeps ([lumen-chip-volume](../core/lumen-chip-volume/README.md)), and the app is not built without it. Then the
adapter answers one interface after the other, and each answer is one more word behind `feature`. `vendors/jmgo/lines/n5s/app/LumenProjector.layers` has gone five steps so far: `power-key`, `menu-requests`, `placement`, `screensaver` and `heat-end`. Nothing of `vendors/xgimi` is needed for it.

A part that only one adapter serves stays in the folder of that adapter. It moves here on the day a second one does.

`./gradlew :LumenProjector:check` has the tests of core and parts (`test`), and each adapter has its own beside it.
