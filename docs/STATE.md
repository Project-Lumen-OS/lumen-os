# Where a value lives

One question to every value of a projector: who has the true one? For what the hardware does it is the vendor. Lumen asks, shows the answer and keeps none of it: a class that
remembers such a value for later is a second owner and a mistake. What Lumen adds itself has one owner in Lumen, which stores it and hands it to everybody else.

## What is known of a value

| | meaning | a row | the network API | a module |
|---|---|---|---|---|
| CONFIRMED | read, after the last write too | the value | the value, `confirmed` after a change | the value |
| UNKNOWN | not read yet, or it may have changed since | three dots | 503, or its name in `unread` | `not_ready`, or its name in `unread` |
| FAILED | the projector has it and did not say it | a dash | its name in `unread` | its name in `unread` |
| ABSENT | this model, or this picture, has no such thing | no row | 501, not listed | not listed |

The four are `Known` of lumen-menu. No likely value stands for one of the last three. A command that was taken confirms nothing: `Answer.now` is the value read after the write, and
only that is told to the others.

## The way of a value

    vendor  <->  adapter (ProjectorFeatures of the family)  <->  FeatureStore, one per process  <->  whoever shows or changes it

The rows of the menu, the game menu, the keys of the remote, Lumen Core with the network API and the modules, and RS-232 all go through the store, so a rule, a question or a refusal
holds for each of them. The voice opens pages and apps, and changes only the volume. What an adapter learns by an event of the vendor makes the values old (`outdated`, `stale`), and the next one who needs them reads again. A late answer never stands over a
newer one ([lumen-menu](../apps/core/lumen-menu/README.md#one-change-from-the-key-to-the-hardware), `Newest` of lumen-ui).

| value | true one | read by | written by | confirmed by | who hears of it |
|---|---|---|---|---|---|
| Picture mode | the vendor, for each input | the adapter, as a `PictureNow`: a mode of the stock, of the user, the one of a game, or another | the store | the read after the write | menu, signal card, modules (`EV_PICTURE_MODE`), and by the vendor's own event |
| Names of the user's picture modes | `Settings.System` `customize_data_key`, as the stock has it | `CustomPictures` | `CustomPictures` | the setting read again | the options of the row |
| Colour temperature, white balance, gamma, MEMC and the other picture values | the vendor, for each input, mode and kind of signal | the adapter | the store; for the other inputs `InputCopy`, when they are on screen | the read after each write | menu, `InputCopy` |
| HDR or SDR | the signal | the adapter (`HdrFormat` in the `MenuState`), the signal card by itself | nobody | | menu (`SignalRule` greys what does not go with it), `VideoFormat` (tips and logos), `GameKeep` |
| Game mode | the vendor, for each input | `GameState` out of the vendor's own property | `GameSwitch` for the user, `GameSession` for the rule Auto, `GameHold` for a console | the property | menu, game menu, `GameKeep`, and by the vendor's events |
| Speed and the items of the game menu | the vendor, for each input | `GameWrites.read` | `GameWrites`, the one door for the row and for the game menu | its getter, asked until it agrees; one that disagrees closes the item until the next boot (`GameRead.closed`) | row Game speed, game menu |
| What an input had before Lumen set it up for a console | `GamePrefs`, on the disk before the first write | `GameHold` | `GameHold` | | `GameHold`, which puts it back |
| Brightness | the vendor | the adapter | the store. A module: `LightGovernor` of Lumen Core, never brighter than the user's. A page of the Play 6: `LevelLoan`. On JMGO the guard over the heat, `HeatGuard`, takes light away and says how much there may be; the level of the user for the next start is `LightWish` | the read after the write | menu, modules |
| The end of a projector that is too hot, whose fan has stopped or whose temperature nobody knows | the guard of the family, [below](#who-guards-over-the-heat) | `HeatEvents`, which hears the vendor, or `HeatGuard` | nobody: no key and no cooler projector calls it off once the vendor has asked for it | | `HeatEnd`, which warns, counts, turns the projector off and says at the next start why; every sleep, which is the power off then (`SleepRule`); Diagnostics and the problem report, `heat.txt` |
| Light off ("Turn off screen") | the vendor, with a mark (`BootMark`) that is on the disk before the light goes off and goes when it is back | `LampOff` | `LampOff` | | keys, power |
| Iris | the vendor | the adapter | the store, once for each sweep of the keys. `FormatIris`, when the format on screen has changed to one with a stop of its own | the read after the write | menu. `IrisRule`: while it holds the light, the row of the brightness is closed |
| The iris of SDR and the one of HDR ("Separate iris for SDR and HDR", off as it comes) | `FormatIris`, on the disk | `FormatIris.stop` | the row of the iris and a stored lens position, for the group that is on screen then | what the vendor reads back: only a stop that it took is kept, and of a lens position the one that it was saved with, where Lumen knows that | the line under the switch. `IrisLooks` says when the format is looked at |
| DBLE, the dynamic black | the vendor, for each input, picture mode and kind of signal | the adapter | the store. A module: `DbleLease`, which gives it back with the last holder. Turn off DBLE in 3D: `ThreeDBlack`, which keeps what both of them owe the user | the read after the write | menu, modules |
| Sound output and format | `SoundOutput` of lumen-audio | `SoundOutput.state` | `SoundOutput` | the route of Android. The format is the one asked for: no projector tells the one in use | menu, HDMI-CEC |
| Volume | Android, the music stream | `ModuleScreens` | the keys, the store | the stream read again | menu, voice, network API |
| Equalizer | `PeqEngine`: the vendor has no getter | `PeqEngine` | `PeqEngine` | the answer to each write | the page of the equalizer |
| eARC | the vendor | `EarcLink`: event 11, one read after each connection | the store (`setEARCEnable`) | the event | `SoundOutput`, the copies of the EDID |
| HDMI input on the window | the vendor | `InputWindow` | `InputWindow`, after the HDMI app has opened or closed a session | the source read again | menu, game mode, `InputCopy` |
| What is plugged in, its name | `org.lumen.tvinput` | `HdmiPorts` | | | menu, Home, game menu |
| Keystone, focus, zoom, lens shift | the vendor | the screen that adjusts it (`CornerSession`, `ZoomSession`) | whoever has the motors: `GeometryOwner` gives them to one at a time, to the network API through `NetworkSteps` | the corners or the place read after a move | menu, network API. What was opened and not closed is owed on the disk: `OwedStore` |
| Saved network folders (SMB) | `NetServers` of Files, the passwords sealed with a key of the keystore | Files | the form of Files; once, the list of Home's former panel (`ServersMove`) | the answer of the disk: `NetServers.Kept` | Files, a player through `NetFilesProvider` |
| Eye protection | the vendor | the adapter | the store | the read after the write | menu. What covers the picture: `EyeGuard` with `EyeRequest`, on the MT9681 projectors the app eyeguard |
| First setup is over | `Settings.Secure`, both flags | `FirstSetup.done` | `SetupWizard` | the flags read again | everything that may open something over it |
| Child lock | Lumen Home, `ParentalState` in its own store | `ParentalClient.open`, at once out of `LockSign` (`Settings.Global`, which Home alone writes and which can only say yes); every other answer from Home, `ParentalClient.door` | the parent's page and the password screen, through Home. A write is done when it is on the disk and the sign is written | the sign is taken away before the state changes and written after it | every start of an app or an input. The last word on an input has the HDMI viewer (`HdmiDoor`), also for a way that nobody thought of |
| What the password has let in | the memory of Lumen Home, `Opening` | `ParentalClient.enter`, by the HDMI viewer alone | the right password: one entry, half a minute | | it ends with the home screen, another app or input, and the viewer |
| Home screen | Android, the role HOME | `HomeScreens` | `LauncherSwitcher` | the role read again; a switch that failed puts the choice of before back | menu, setup |
| On, off, asleep | Android's `PowerManager` | `ScreenState`: ON, OFF or UNKNOWN. An unknown state makes no light and moves no motor | `PowerActions`, one action at a time | the broadcasts of the display | every part that follows the screen |

## Who guards over the heat

Two things, and only the second one is shared. The guard knows the temperatures, the fans and the limits, and it is one for each interface to the hardware. The end is one for all of them, the part `heat-end` of the projector app: it knows no
temperature, reads nothing and sends the vendor nothing. It is told a fault (`HeatFault`: too hot, no temperature, a fan) and the seconds.

| projectors | who guards | who counts and turns off in the stock | who tells `HeatEnd` |
|---|---|---|---|
| Z9X, RS 20, T10, Play 6 | the vendor's service (`libxgimi.so`), under Lumen as in the stock, with its own limits (`tempctrl_pid.json`) | SystemUI of XGIMI, by the event of the vendor | `HeatEvents`, on IGmpf 432 and 440 (`GmpfHeat`) |
| Z9X HB, Z6X Pro | the same | the same | `HeatEvents`, on TemperatureManager 1 (`GmpfHeat`) |
| X50, TITAN, RS 30, MIRA, AURA, Dangbei S9 Ultra Max | the same | the same, in the SystemUI of XGIMI that the Dangbei has too | `HeatEvents`, on TemperatureManager 1 (`VendorEvents`) |
| Z6X 5th generation | the vendor's service too, with another guard in it: `Msrv_Temperature_Control_V4`, its limits in `tempctrl.xml` | SystemUI of XGIMI, by the event of the vendor | `HeatEvents`, on TemperatureManager 1 (`GmpfHeat`) |
| JMGO N5S Ultra and Ultra Max | `HeatGuard` in the projector app, with the numbers of the stock | hippo, which is the guard too and does not run under Lumen | `JmgoGuard`, which counts by itself, because its guard looks once more before the end, and has the light off first |

The vendor of the first three rows says its word several times a second, that of the Z6X 5th generation once a second, from the moment at which it has found the fault until the projector sleeps or is off. Which words end the projector, and after how many seconds, is data
(`vendors/xgimi/heat_events.tsv`). If nobody turns it off, that service puts the light out by itself after some minutes, on the Z6X 5th generation after less than two, though not for a fan alone, and the rest runs on: a second net that was read in five of its libraries and tried on no projector.

The window of `HeatEnd` is only for somebody who can see it. While Lumen has the light off (`SleepPath.dark`: a standby, "Turn off screen", a page without light) a window may light the lamp, and over the eye protection it would take the keys that give the picture back, so there is
none, and the projector turns off at the same second. The same question keeps the light off when the power off itself begins (`CurtainSleep.darken`).

## What counts as kept

A value is kept when the disk has said so. `apply()` says nothing, and a `commit()`, a rename or a delete whose answer nobody looks at says nothing either.

- Before the only other copy goes (a mark, an old file, the settings of another app) or the projector is changed on the strength of a mark, the answer is asked for, off the main thread.
  A no leaves everything as it was, and the user who asked for it hears of it. `InputCopy.keep`, `NetServers.takeOver`, `CecWakeFlag.holdOffKeeping`, `Store.setPending` of the updater do so.
- A setting of Android (`Settings.Secure` and its like) is answered from memory and comes to the disk up to two seconds later. What it replaces stays until the settings have
  outlived that: `InputNames`, `LayoutStore`.
- Not readable is not empty. Nothing is written over a list that cannot be read now: `InputCopy`, `LayoutStore`, `PhotoStore`. `NetServers` puts a broken one aside.
- What comes from an older place may come again and again until its end is confirmed, and changes nothing that the user has done since: `ServersMove`, `KeyBinds`, `LegacyPrefs`.
- `apply()` is right for a switch that nobody else relies on, and for what can be asked for again: the weather, the last tile, a snooze.

## Five frequencies

They are five values and never stand for one another. All of them are a `Rate`, which knows how exactly it was read, and `Rate.NONE` says nothing.

| | what it is | field of the signal card |
|---|---|---|
| content | the frames of the film, by the decoder or the player | `videoRate` |
| signal | what comes in over HDMI, steady after two reads | `rate` |
| Android | the refresh rate of the display that Android draws for | `screenRate` |
| panel | what the panel gets from the picture chip | `panelRate` |
| chip | what the DMD controller says it does | `chipRate` |

The frame counter of a game shows the panel while VRR runs and else the signal, as the stock does (`GameWrites.fps`).

## What Lumen borrows

Some values Lumen takes from the user for a while: the sound of a standby, the light under a screensaver, the keystone after a move while a page is open. A crash or a power cut can come right after, so each of
them has a mark, and all marks follow one rule (`Marks` of lumen-panel):

1. The mark is on the disk before the hardware changes. The write says whether it was kept, never on the main thread, and where the vendor or a sleep waits for it, after a second at the latest.
2. Not kept, or too late, means not taken. The values of before stand again, so nobody gives back what was never borrowed.
3. The mark goes after the vendor has taken the way back. When that fails or throws, it stays, and the next end, connection or start of the app gives back.
4. To give back twice changes nothing: a level goes back only while it still reads as ours, and a sound that plays or a switch that is on stays so. Only a choice that the user made in between could be undone
   by a mark that is too old, so a mark that the disk does not let go is written again for ten minutes, and with every later write of its file.

The protections of the eyes, the light, the motors and against heat ask for no mark. The light of a standby goes off with or without one.

| borrowed | mark | without its mark |
|---|---|---|
| the sound in a standby (gmpf, Play 6) | `QuietSession` in `PowerMarks` | the players are paused, nothing is muted |
| the sound in the light standby (MT9681) | `VendorSleep` | the player is paused, nothing is muted |
| keystone and autofocus after a move, in a standby | `MotionHold` in `PowerMarks` | they stay on; the watch of the standby takes a light away that a bump brings |
| the light under a screensaver, before the sleep timer, on a page of the Play 6, on a JMGO | `DreamLamp`, `TimerLamp`, `LevelLoan`, `JmgoDreamLight` | it stays as bright as it is |
| the light before 3D (Z9X HB) | `RuntimeStereoHal` | no 3D |
| the volume before the sleep timer | `TimerFade` | no step down |
| the lamp under a black page (Play 6), Turn off screen | `LampLoan`, `BootMark` | the lamp stays on |
| what a page of the keystone, the zoom or the rotation opened, a motor that runs | `OwedCalls` in `OwedStore` | the page stays shut, the motor stands, the keystone after a move is not paused |
| Ultra 120 Hz and the game settings of an input | `GamePrefs` | the game mode does not start by itself |
| the user's screensaver, while it is switched off | `IdleOwner` | it stays switched on |

The light that a module of the Store holds has its marks in RAM (`LightGovernor`): the vendor stores nothing of it, so a power cut gives it back. The dynamic black that a module holds off is stored by the vendor as if the
user had chosen it, for the picture on screen, so what he had is on the disk under that picture and comes back when it is on screen again (`DbleSwitch`, over the debts of `ThreeDBlack`).
The step of the fans is stored by the vendor, for every system on the projector, so its mark is on the disk (`FanCap`): without it no step is sent. Before another system starts Auto goes back.
The place of the Bluetooth 3D glasses between Android and the vendor's service is in RAM, and so is its mark (`sys.lumen.rf3d`, lumen-rf3d): a restart takes both away. A projector app that starts again in the same boot finds the mark and gives the place back, or the remote would stay away.
Every wake lock has a time limit or its own `finally`, whatever fails before it.
