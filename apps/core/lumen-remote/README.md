# lumen-remote

The remote of every Lumen projector: its pairing, its battery, its reminder and what its buttons do. One source module, taken
into each projector app by a recipe line (image-plan/README-apps.md).

## Pieces

| file | role |
|---|---|
| `vendors/xgimi/remotes/remotes.tsv` | every XGIMI remote and remote-like input device known from the stock dumps (data) |
| `RemoteCatalog.java` | generated from the table by `./gradlew generateRemotes` (never edit by hand; `./gradlew guardGenerated` compares) |
| `RemoteMatch` | which advertiser is a remote and may be bonded now (pure rules over the table) |
| `RemotePairing` | the way in, one machine: the window, the bond, the re-pair of a reset remote, what Bluetooth and the screen tell |
| `RemoteScan` | the radio of it: the one LE scan, how often it may start, what it lets through |
| `PairingWindow` | when it looks for a remote and how hard the radio does it (plain rules) |
| `RepairCandidate`, `BondPause` | was a bonded remote reset or does it only wake up; which address is left alone after failures (plain rules) |
| `SilentLinks` | does a bonded remote have the keys of another system: its links come up and are never encrypted. Its bond goes, and it pairs again when its keys are held (plain rule) |
| `BondedRemotes`, `HidLink`, `Bluetooth` | which bonded device is the remote, its input device and battery; its connection; the adapter and the permissions |
| `RemoteReminder`, `LostRemote` | when the user is reminded of a remote that does not answer, and the plain rule of it |
| `RemoteFirmware`, `FocusGuide` | what kind the remote in use is, by its firmware string over GATT, and the picture of its focus key that follows from it (`vendors/xgimi/remotes/focus_guide.tsv`) |
| `RemotePrompt` | the window of the reminder (texts `lumen_remote_*` in `res/`, the picture of the remote is the module `lumen-remote-art`) |
| `BootReason` | after which restarts the remote only sleeps, because nobody at the remote started them |
| `LowBattery` | the report of a remote with weak batteries, which is no key: every KeyReceiver asks it first. One notice in half an hour |
| `RemoteState` | snapshot for the Setup bridge (`remote_state`) and the menus |
| `RemoteHost` | the only per-app part: setup event, what of the app keeps the reminder and the battery notice off the picture (`promptGate`), standby |

Host: `apps/LumenProjector/parts/remote-host/.../ProjectorRemoteHost.java`, the same in every projector app that has the module. Bluetooth itself is AOSP on every image (the stock
vendor HAL `IBluetoothHci/default` on X50, RS30 and Titan, same rc), so there is no per-model Bluetooth code.

## Remote buttons (package `org.lumen.remote.keys`)

"Rebind a button": the user gives a remote or keyboard key an app or a projector action, saved on the projector
(prefs `lumen_key_binds`, one value per Android key code, so the same key of any remote of any model does the same).
In the menu it is the row "Remote buttons" beside the pairing row (`settings.remote_keys` of lumen-menu), on every model.

- Screen (`KeyBindActivity`, drawn by `KeyBindView`, logic in `KeyScreen`): "Assign a button", then "Press a button on
  the remote". A fixed key says "This button cannot be reassigned" and the screen keeps waiting. A key the user may
  change opens its choice: "As before", the projector actions, then the installed apps with a TV or normal launcher
  entry (icons, by name in the current language). Below "Assign a button": every key with its app or action (OK =
  change it) and "Reset all". Rows follow the stock Android TV lists: an icon at the start of each row (the app's
  icon, each action its own icon on a tile: input, HDMI port, keystone, focus, the gear for quick settings), a radio
  button at the end of every entry of the choice (the chosen one filled), a chevron on a key's row, the row under the
  last one fading out when there are more.
- Key names say what is printed on the key (`keys.tsv` column `name`, evidence in its `note`): the app keys by their
  logo (Youku, Tencent Video, iQIYI, Mango TV, bilibili: XRMService `XrmDoAction` map of the stock default remote,
  the iQIYI and bilibili texts are the Z9X ones), the screensaver key and the Shortcut button (keys 1 to 4 on the pro
  remotes) by their stock names, keyboard keys by their own label ("F5 key"). Some remote versions print another logo
  on a key (B992B, B995C, see `note`). The remote does not tell Lumen its version, so the name follows the stock default.
- Open to more actions: a `key_actions.tsv` row adds one (stable `id`, saved as `do:<id>`, text, icon, no code). An
  action presses a key or sends an intent to the projector app itself (`KeyActions.run`: its activity if one answers,
  else a broadcast), and a `feature` row is offered only where the device profile (`devices/<c>/menu.json`, in the
  app as `assets/lumen_menu/menu.json`, read by `KeyFeatures`) names that feature. The 3D action (`do:3d`, "3D", icon
  `lumen_ic_3d`, stock function 1011) sends `org.lumen.projector.action.QUICK_3D` and needs `picture.3d`. Merge point
  with branch quick-3d (the small 3D window: Off, Side by side, Top and bottom, 3D to 2D): it must declare that intent
  action in the projector apps and add `picture.3d` to the menu.json of every model whose stock has 3D, or change
  this row to its names. Until then no profile has it and 3D is offered nowhere (`appRules` of image-plan refuses a menu
  with the feature while no app declares the intent).
- Run-time actions: a module of the projector app may offer actions that exist only at run time
  (`KeyActions.More`, set once at app start): listed after the table's, saved as `do:<its prefix><key>`, kept while
  the module knows the prefix, run by it. lumen-menu `ProKeys` offers one per row of the model's professional
  settings page (`do:pro:<row>`, "Professional: <row>", icon palette).
- Icons: Material Symbols of the Lumen icon set `apps/core/lumen-icons` (`res/drawable/lumen_ic_*` there,
  `KeyIcons` names them), so every recipe that names module lumen-remote names lumen-icons too.
- Which keys (data, `./gradlew generateRemotes` writes `org/lumen/remote/keys/KeyTable.java`): `vendors/xgimi/remotes/keys.tsv` (the
  shortcut keys of every remote of `remotes.tsv` and the keyboard keys F1 to F12 and launch keys, never letters or
  digits), `fixed_keys.tsv` (arrows, OK, Home, Back, the gear, the microphone, the focus key, power and volume: never
  changed, so they always work), `key_actions.tsv` (input, HDMI 1 / 2, keystone, focus, quick settings: an action
  presses that key, so each model runs its own route for it; HDMI rows only with that many HDMI inputs).
- Handler (`KeyBind`, one for all models): remote keys come from each projector app's KeyReceiver
  (`KeyBind.onGlobalKey` after its guards), keyboard keys from `KeyFilterService` (an accessibility key filter, on
  only while a keyboard key has something or the screen waits for a key). A short press runs the choice at the key's
  UP, a held remote key opens its choice. A key with nothing keeps its normal action (the stock shortcut key 184 the
  app list, the custom keys 1 to 4 ask which app). An app that is gone loses the key, which works as before again.
  While the screen is open keys run nothing, while it waits for a key it gets every key except power.
- Child lock: an app that a key opens passes the door of lumen-parental first (`ParentalClient.door`). Lumen Home answers, off the main thread:
  start it, the password screen starts it, or nobody does while there is no answer.
- Module hook (`KeyHook`): a module that must see keys while something of its own is on screen (lumen-signal
  `CardHold`: holding OK on a developer card) sets one hook. While it is set KeyFilterService runs and asks the hook
  first, a key it does not take goes on unchanged; cleared, the filter runs only for the keyboard binds again.
- Stock: X50, RS30 and Titan have the same feature (SystemUI `RemoteCustomKeyUI`, `shortcut_function_bind_list`,
  custom keys 1 to 4 of the B975D remote, 1 and 2 of the RS30 remote; function list `res/_i.json`). Lumen offers at
  least the same keys and, of the stock functions, the ones Lumen has (keystone and lens, HDMI, brightness and
  picture through quick settings), plus any app, on every model.

## Rules (RemoteMatch)

- A remote is an advertised name that contains a name of a `ble_remote` row, ignoring case and reading `-` and `_`
  as spaces (stock RcPair: `String.contains`; Lumen OS 1.0 Z9X: prefix `XGIMI RC`; both stay accepted). The remotes
  of the X50 and HB families advertise `Xgimi-RC-<model>` (`Xgimi-RC-X50`, `Xgimi-RC-Z9XHB`, `Xgimi-RC-S3R`, HID
  000d:3843), names no stock name list has: they are table names, and any other `Xgimi-RC-<model>` is an `XGIMI RC`.
- The reminder of the remote comes by itself only while General, "Show the remote reminder at start" is on (lumen-menu
  `settings.remote_reminder`, `RemoteReminder.on`, prefs `lumen_remote` key `ask_reconnect`, unset = off). The switch is
  about this window alone: pairing by itself, Pair remote, the step of the first setup, the network control and the keys
  are the same with and without it. In older versions the row is "Don't ask to reconnect the remote" (`settings.remote_quiet`) with the
  opposite value; lumen-menu `FormerIds` keeps that id for stored menus and for clients of the API. Stock never asks after the
  first setup: btservices `BluRemConService` (RS30 / X50 dumps) scans for the HID service while the screen is on and
  bonds a remote in pairing mode, a bonded remote reconnects by itself on its first key press, and the only pairing
  page is the bootwizard's (`pair_remote_page`). The scan windows (NEW, RECOVER) stay as they are, so a remote held
  in pairing mode still pairs without the prompt. Scenarios S39 to S41, `ReminderTest`.
- Nothing of the module lies over the cover of the eye protection or the pattern of an auto keystone: `promptGate` is asked before the
  reminder shows, each second while it shows, and before the battery notice.
- Which bond is the remote (remote-lost prompt, setup state, reconnect): a bond with a table name, an address
  lumen-remote bonded, or a bond whose input device is up with the HID ids of a `ble_remote` row (then remembered, so
  it stays the remote while it sleeps). The prompt waits for any of them: an old bond of a remote that is gone does
  not hide the one in use (scenarios S34 to S38).
- Unattended windows (first-run setup, no remote bonded, remote lost, the recover window after boot or screen on):
  connectable, not this projector's own name, and either the stock RcPair pairing advert (the HID service plus the
  manufacturer data of company 0x000D starting `38 38 02 00 00`, flags ignored, a table name or no name at all) or a
  table remote in pairing mode = LE Limited or General Discoverable, or the HID service while no remote is bonded
  and either no flags (X50 rule) or the first-run setup (stock checks no flags). Other XGIMI products, the music
  controller X_Remote (mark `39 38`), a sleeping remote after the setup and strangers are never bonded.
- Every advert with an XGIMI or table name, the 0x000D company data or the HID service gets one log line per address
  and scan (`adb logcat -s LumenRemote`, `advert <addr> name= rssi= flags= hid= connectable= xgimi=<hex> bond= -> verdict`):
  a remote that does not pair on a new model shows there which rule refused it.
- The user-started window (Settings "Pair remote", the X50 menu row, 120 s): also an XGIMI name with RC / REMOTE /
  HID / Limited, and any Bluetooth LE HID remote or keyboard in pairing mode.
- The remotes of another maker (`RemoteHost.remoteNames`, such as `JMGO Controller`): an advert whose own name is exactly one of them is a remote whose
  keys are held, whatever its flags and services are, and an old bond of it goes, but only after 6 seconds
  without a link that stays: nobody has seen yet what such a remote advertises when it only wakes. JMGO's stock pairs by the name too (hippo `RemoteControlRepo`), and has
  a limit of the distance and a service that Lumen does not look at ([KD11CN](../../../devices/kd11cn/README.md#features-of-stock-11526-and-the-jmgo-layer)). Scenarios S46 to S52.
- Pairing keys: Home + Back held until the light blinks (every `ble_remote` row; the table's `combo` column). An image whose projector has a remote with
  other keys says so in `ro.lumen.remote.pair` (`PairKeys` of lumen-remote-art): `settings_menu` for JMGO. The texts and the picture follow.
- Any XGIMI remote pairs with any projector: the rules depend on the table only, never on the model.

## Trial (DSU, empty data)

Nothing comes from stock: the first boot runs the setup window, which bonds a remote held in pairing mode.
SCAN and CONNECT come from the image's default-permissions file at the first boot of the user, and the module
grants them to itself (GRANT_RUNTIME_PERMISSIONS, platform key) when they are missing; BLUETOOTH_PRIVILEGED is a
signature grant (the build of the image writes the list of the privileged apps for the HB). The scenarios
S01, S02, S17, S21 and S25 of PairingTest prove it in the made-up Bluetooth world.

## Tests

`./gradlew :lumen-remote:check`:

- which advertisement is a remote (RemoteMatchTest), when it is looked for (PairingWindowTest), when it was reset or is lost, the boot reasons, the Bluetooth address of every image;
- `pairingTest`: the engine in a made-up Bluetooth world on virtual time (`test/pairing`). What it does in each of the 41 scenarios is recorded
  in `trace.txt`. A change that is meant changes the record: the new one lies in `build/gradle/lumen-remote/pairing` after a run;
- `keysTest`: Remote buttons over stand-ins that draw into a picture (`test/keys`), with the screens in Russian, English and Arabic, their icons,
  radio buttons and names checked by pixels. The pictures lie in `build/gradle/lumen-remote/keys`;
- `robolectricTest`: when the reminder comes and when it does not, the battery report, the numbers of the keys against those of Android.

A key mapped to a code Android 14
PhoneWindowManager eats before the global keys (any KEYCODE_*_APP_*, ALL_APPS) never arrives: `appRules` of image-plan refuses it.
