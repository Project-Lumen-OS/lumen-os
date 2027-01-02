# Lumen Core API

Lumen Core is the system side in every image (inside the one projector app, the only HAL client of its family); a Store
module is a plain APK that asks Core. The algorithm lives in the module, the hardware access and the safety limits live
in Core, so that future add-ons need no system update. This file says how it works.
[LUMEN_CORE_API_REF.md](LUMEN_CORE_API_REF.md) lists every name of the protocol and is generated from the code. The
modules of the Store are in a repository of their own, [lumen-modules](https://github.com/Project-Lumen-OS/lumen-modules),
which is built with one named commit of this one and has no copy of anything here. No image has a module: Lumen Store brings them, and it can bring a newer Lumen Core too.

A published module relies on what stands here. So a name, a key, a value or an anchor of the menu that is in use only gets
company: it does not go away and keeps its meaning. What is new gets a new level. Two checks hold that. `published.tsv`
beside the module API has the operations and words of every package that the Store has given out, and `CoreApiTest` asks
for each of them. `./gradlew storeModules` builds the modules of today with this tree and runs their tests on its Core.

## Transport, trust, versions

- Door: one Binder call per operation, `ContentResolver.call("org.lumen.core", op, null, Bundle)` answered by
  `LumenCoreProvider` (`apps/core/lumen-core`). It is a Binder transaction with a typed Bundle schema (String, Boolean,
  Integer, Long, String[], int[]; one IBinder: the session token). No generated AIDL stub on purpose: the projector app
  of a stable AIDL family keeps exactly one HAL transport (`./gradlew :image-plan:appRules`), and a provider call needs
  no bind before the first call. Wire names: `apps/core/lumen-module-api/src/org/lumen/moduleapi/CoreProtocol.java`.
- Permission `org.lumen.permission.CORE`, `signature|knownSigner`, declared by the projector app of every family
  (`apps/core/lumen-core/manifest/lumen-core.xml`) with
  `knownCerts` = the Lumen module key (`res/values/lumen_core_certs.xml`). `CoreGuard` checks the caller's signer again
  on every call (a provider's call() is not checked by Android).
- Levels: `CoreProtocol.API` = 20, `API_MIN` = 1 (a level 1 module, ClipGuard 1.0, keeps working). Level 3 =
  `hdmi_audio`, level 4 = module rows: `rows`, level 5 = `control` and a running module's live line under its row,
  level 6 = `stereo` and `rows.set`, level 7 = `kmod`, level 8 = `cec` and `edid`, level 9 = the analysis feed
  `frames.feed`, the overlay host `overlay`, the HUD fields `hud` and `byte[]` in the door's Bundle (section "Level
  9"), level 10 = `hdmi_dv`, level 11 = `dv_black`, level 12 = `colorspace` and the `signal` event, level 13 =
  `hud.line`, level 14 = the rates of `signal.info` one by one, level 15 = several parameters in one `kmod.param`, `unread` of `read` and the value in the answer of `set`, level 16 = `control.corners` and `control.corner_step`, level 17 = `fan`, level 18 = the reason of a pause in `light.state`, and the `light` of MT9681 dims in 2D and comes back at the user's level (section "The light"), so a module that dims asks for it, level 19 = `want` of `signal.info`, and `hgig` in its answer, and `colorspace.label` and `in_game` of `colorspace.info`, which a module gets along without, and `system`, level 20 = `glasses` and the event `glasses`. A Core lists in `caps` only what it has. `info` answers both numbers; it also answers `unit`
  (lumen-privacy `UnitId`: 4 hex digits of a slow hash of the serial, never the serial; "" when the serial is not
  readable) and `stock` (the stock firmware's version, "" when unknown), what a module may send to Lumen's servers
  instead of `serial_sha256` (a plain hash of a structured serial, so never part of a report); a catalog build names
  `min_core`; an older Core never sees a module that needs more.
- `min_core` is never typed. `apps/core/lumen-module-api/levels.tsv` has the level of every operation, and the build of
  lumen-modules looks up what the finished classes of a module ask for. A repair of Core that a module cannot do without
  gets a level too, and the module says so in its `store/entry.json` with the reason. There it also names an operation that
  it gets along without on an older Core (`without`), and that one asks for no level.
- Core itself updates through the Store: a new level reaches a
  unit as a Core update, not an image. A module whose `min_core` the unit's Core lacks is shown with "Needs a newer
  Lumen Core" and its page offers that Core update first (Store `Access.coreFirst`). When `LumenCore.start` went through,
  Core writes its health line `sys.lumen.core.health` = "PACKAGE VERSION_CODE" (`org.lumen.core.CoreHealth`); the image's
  watchdog takes back a Store update of Core that does not write it in time or keeps crashing.
- Which images may get it is looked up: `./gradlew :release:storeImages` compares what this Core asks for
  (`apps/store/core_permissions.tsv`) and needs beside that (`apps/store/core_needs.tsv`) with the tree behind each release
  tag, and prints the first release of each model that has all of it. The catalog names that one as `min_os`.
- What a Core update can change: everything inside the APK (this API and its levels, capabilities, HAL call tables and
  codes, family rows, limits, menu, strings). What it cannot: the image's privileged permission grants (an update
  requests no permission its image Core does not, `apps/store/core_permissions.tsv`), `persistent`, `sharedUserId`, the
  signer, init services and their verbs (`lumen_edid`, `lumen_hdmirx`, `lumen_kmod`, ...), SELinux, overlays, base
  patches, props. Those need an image.
- The image's generic root verbs for later Core updates: `lumen_kmod` (kernel modules, level 7) and `lumen_nodes`
  (`platform/image/lumen_nodes.rc` / `.sh`, root oneshot on `sys.lumen.nodes.req`, only after the boot completed): Core
  writes `files/lumen_nodes/req` ("req TOKEN", then `write PATH VALUE` / `prop NAME VALUE` lines, at most 32) and sets
  `sys.lumen.nodes.req` = TOKEN; the answer is `sys.lumen.nodes.done` = "TOKEN ok" | "TOKEN refused WHY" | "TOKEN failed
  LINE". Only Lumen Core's own request (packages.list name, platform signer, owner uid), only what the installed Core
  APK declares in `assets/lumen_core/root_nodes.tsv` (apps/core/lumen-core; empty today, a Core update adds a row with
  the code that needs it), and only inside the image's fence: `/sys` and `/proc/sys` nodes except block, storage, bus,
  firmware, debug, DLP, factory, calibration, power-state, driver-binding and panic ones (also after symlinks);
  `persist.lumen.*`, `sys.lumen.*`, `vendor.lumen.*` properties except the watchdog's `*.lumen.core.*`. One refused line
  = nothing done. No capability uses it yet (no API level): the first Core update that needs it adds the client.
- Threads: a capability's monitor guards its state only and is never held across a
  vendor, bridge or root helper call that can take long (a menu write, a receiver read, an EDID bridge or kernel
  module loader answer); such calls run under a lock of their own, taken only by module calls and workers. The kill
  switch (`clientGone`) returns at once and leaves its vendor calls to a worker; `limits`, a fresh `info` and the
  unit's change listeners never wait for a slow call. Host test: `MainThreadWaits` (lumen-core tests) holds one
  caller inside the slow call and fails when another action waits for it (HdmiAudioCapTest, StereoCapTest,
  KernelModulesTest). `light` is the other way round: the monitor of LightGovernor keeps the calls to the vendor in their
  order, so the main thread never takes it (a sleep, a wake, a new level of the user). Not yet so: the frame and DBLE
  capture of MT9681 ("Frames" below).

### Signers per family (who may call)

| projector app | families | preinstalled module (image key) | Store module (module key) |
|---|---|---|---|
| `apps/LumenProjector` manifest: platform-signed, no sharedUserId (platform_app; priv-app where the family's recipe puts it) | the gmpf, HIDL and Play 6 families | `signature`: same platform key | `knownSigner` |
| `vendors/xgimi/hal/mt9681-aidl` manifest: platform-signed, `sharedUserId android.uid.system` (system_app) | MT9681 (X50/TITAN, RS30, MIRA/AURA) | `signature`: same platform key | `knownSigner` |

The permission's owner is the projector package in both cases; Android grants `signature` against its signer and
`knownSigner` against `knownCerts`, independent of the owner's uid or SELinux domain, so one module APK signed by the
module key gets CORE on every family. Preinstalled modules are re-signed with each model's platform key by the image
signing like every image app (`ModuleTrust` of lumen-module-api, one rule for Lumen Core and Lumen Store: an `org.lumen.module.*` package with the image key); their Store
updates are per-model builds (kind `app`).

## Operations and capabilities

Menu operations (every model, the menu's own values, refusals and writes, without a menu on screen): `info`, `caps`,
`features`, `read`, `set`, `run`, `open`. `features` lists what can be done from outside on this unit now; a row that stays on
the projector (network debugging, the hotspot, parental controls, updates) is refused with `not_offered` when it is named all the
same, an option that the menu greys for the content on screen with `not_for_this_content`, and a row that leaves the menu while
the first-run setup runs with `setup_running`. A row whose id changed answers to the former one too, in `features`, `read`, `set` and
the event `feature`: `settings.remote_quiet` (on = nobody is asked for the remote) is `settings.remote_reminder` now, with the opposite
value. Everything else is `CAPABILITY.VERB`; `caps` answers which capabilities THIS unit has, their verbs and
limits, so a module adapts instead of guessing by model. Every answer carries `event_seq`.

A value is only what the projector has said. `read` without an id has the ones that it has and did not say now in `unread`, and `read` of one of them answers `not_ready`, where a name
that nobody knows answers `bad_args`. `set` with `ok` says that the projector took the command; its `value` is what the projector reads after it, and without one nobody has read it yet (all level 15).

`read` of `picture.mode` may answer a token that is not among the options of the row: `game` (the vendor's own game picture
is on screen), `custom_ID` (a mode of the user), `hdr_vivid` (a mode that the signal chose) and `other` (a mode that no list
of this model has).

| capability | where | verbs | what |
|---|---|---|---|
| `session` | Core, every model | open, close | `open` takes a Binder of the module's process; Core links to its death: the kill switch. One session per module: another token ends the one before it, as `close` does |
| `settings` | Core, every model | get, put, remove, all | a store per module package in the projector app's data; 64 keys, 64-char keys, 4 KB values |
| `events` | Core, every model | poll | `screen` on/off, `source` (about to change), `feature` ID=VALUE (every write of a menu row, whoever made it), `picture_mode`, `light_back`, `stereo` (the 3D mode now: a mode token or `off`), `glasses` (level 20: the state of the Bluetooth 3D glasses); newest 64 kept |
| `rows` | Core, every model | value, set | the value of one of the caller's own menu rows (ModuleRows): the user's choice or the row's default; kept in the module's settings store (`row.ID`), each change an event `feature` `PACKAGE/ID=VALUE` (level 4). Level 6: `set ID VALUE` writes one of the caller's own rows (a value the row has; the menu and the module's run follow, an event `feature` as for the user's write). Level 5: a module that runs may write `settings.put note.ID TEXT`; while the row is on the menu shows TEXT under it instead of the row's summary (the network API app: pairing code and address), and removes it when it stops |
| `control` | Core, every model | key, volume, volume_set, awake, standby, picture_off, picture_off_set, inputs, input, input_set, autofocus, notice, lens_memory, lens_busy, lens_motors, lens_step, lens_recall, corners, corner_step | level 5, only for apps signed with this image's platform key (a module-key caller is denied): the remote's and Lumen Home's requests besides the menu rows, each one method of the menu engine (lumen-menu MenuRemote, no HAL call of its own); the network API app (`netapi`) answers its HTTP clients with these and the menu operations (`apps/core/lumen-netapi`); `info` also answers `name` and `device`. `input_set` passes the child lock: `ok` only when the input opens, `refused` with the `reason` `child_lock` while the projector asks for the password (it opens after the right one, nobody else can type it), `not_ready` when Lumen Home, which has the lock, does not answer. Level 16: `corners` reads the four corners of the manual keystone in pixels of the panel, `corner_step` moves one of them by pixels. Every move of the lens and of a corner is `refused` with `eye_protection` while the eye protection covers the picture, and with `screen_open` while a screen of the projector or an auto keystone has the motors. The motor `shift_fine` of `lens_motors` is the lens shift in small steps; a Core that does not name it has none |
| `light` | family light + Core limits | info, user, dim, back, off, on, state | LightGovernor (below); MT9681 today |
| `stereo` | Core, every model whose hardware shows 3D (StereoCap, `LumenCore` StereoCaps) | info, set, back, receiver | level 6: the projector's 3D mode for the 3D Store modules (`modes3d`, `auto3d`). `info`: the modes this unit takes (`options`) and the mode now (`value`, read at most once per the unit's limit); `set VALUE`: a mode or `off`, the stock refusals pass through (`refused`, `reason`: `no_video`, `hdr`, `uhd`, `vendor` or the menu's own text), the last module to set holds the mode; `back`: the holder's mode goes off, only while it still shows (a mode the user or the vendor changed is never touched); the holder's stop, death or removal does the same (the kill switch). An off that the projector refuses is sent again (below). `receiver` (where `lumen_hdmirx` ships, at most once per `receiver_ms`): the HDMI receiver's active size, interlace and the 3D_Structure the source announces in a whole, checked VS packet (-1 none). The 3D path is data: the menu's stock `picture.3d` row on every family that has one (the menu engine's refusals and read-back, no vendor call of Core), a family's own runtime path where the stock menu hides 3D while the hardware shows it (`LumenCore.stereo`, aidl-gmpf `display/RuntimeStereo`: DisplayManager 22/24, its conditions checked first, the light level given back, the end of the video watched). Limits: `modes`, `read_ms`, `receiver_ms`, `receiver_periodic` |
| `frames` | family capture | info, lit, stats, level, close, feed | MT9681: one capture thread for all modules, numbers only; level 9 `feed`: per-frame stats and a 160 x 90 thumbnail at 4 a second, reduced once for every subscriber (section "Level 9") |
| `dble` | family | off, back | vendor dynamic black off, held per module, busy while an owner holds it. The vendor stores that off as a choice of the user, so Core owes him his own in every picture (below) |
| `signal` | every model with a signal panel | info | what the signal panel shows, from the projector's one signal state (section "The signal" below): port, size, rates, HDR type, VRR/ALLM/game, range, DV mode, chip timing, the receiver's report; ask once a second at most |
| `sensors` | every model with a sensor card | read | the family's SensorReader, asked for what the model's sensors.tsv lists: temperatures (system, light, DMD, SoC), ToF; at most one read a second |
| `system` | Core, every model | load, apps | level 19: how busy the projector is, and who takes the most of its processor and memory (section "How busy the projector is"). It only reads, and never asks the vendor; limits `min_ms`, `apps_ms` |
| `hdmi_audio` | families whose image ships the EDID bridge (MT9681 today) | info, pcm, back | the HDMI inputs' EDID offers LPCM 5.1 / 7.1 while the sound goes to an eARC receiver (level 3, below) |
| `kmod` | Core, every model; loads only where the image's kprofiles.tsv has a row for the running kernel | info, load, unload, param | level 7: the calling module's own kernel modules into the running stock kernel through the image's root loader `lumen_kmod` (below); limits `profile` (empty: this kernel loads nothing), `hub_api` |
| `cec` | every family whose framework runs a CEC TV (`HdmiControlManager.getTvClient()`; installed at start, absent elsewhere) | info, devices, history, send | level 8: the HDMI-CEC bus through Android's HdmiControlService (section below); limits `history_ms`, `send_ms`, `sends` |
| `edid` | families whose image ships the EDID bridge (MT9681 today) | info, read | level 8: the HDMI inputs' stock EDID files, READ ONLY (section below); limits `read_ms`, `write` = none |
| `overlay` | Core, every model | info, show, hide | level 9: one declarative card of the calling module in Core's one overlay window, hidden under every menu (section "Level 9") |
| `hud` | Core, every model | info, put, line | the line at the top of the picture. Level 9: `put`, the calling module's fields on it, kept 2 s after its last put. Level 13: `line`, the module Picture HUD gives the line itself (section "Level 9") |
| `hdmi_dv` | families whose image ships the EDID bridge; verbs only where an input's stock files carry the Dolby Vision block (MT9681 but MIRA) | info, set, back | level 10: Dolby Vision off per HDMI input in the same EDID copy set as `hdmi_audio` (section below); limits `ports` |
| `dv_black` | MT9681 models with the DV screen page whose image's EDID bridge answers the dv verbs | info, set, back | level 11: the black floor of the projector's own Dolby Vision target from a RAM layer, and the matching EDID Target Min (section below); limits `tmin`, `value` |
| `colorspace` | models whose signal reader has the stock colour space read (`getHdmiColorSpaceInfo`: X50 Ultra, Ultra Max on v1.3.38, every TITAN, the RS30 Flagship line G0155 / G0169 / G0171) and whose menu has the colour space row with BT.2020 and BT.709, and the gmpf families with the receiver bridge (Z9X, Z9X HB: the label from the receiver's AVI report, the write a control of the family beside the row) | info, set, auto, label | level 12: the HDMI input's HDR type and AVI colour space label (the signal panel's reads), the menu's or the family's colour space (section below), and the module's mark for the signal panel; limits `options`, `min_ms`. Level 19: `label`, the label alone, where the vendor has a call for it |
| `fan` | X50 Ultra and Ultra Max on v1.2.54, v1.2.64 and v1.3.38, the TITANs on v1.3.38 (`fan_steps` in `hal/stock_rows.tsv`: where somebody has read both the menu of the stock and the vendor's way back to Auto) | info, set | level 17: the fans as the hidden page of the stock has them, `auto` or a fixed step `1` to `10`. `info`: what the vendor has now (`value`, absent while it has the fans for itself, as behind a dark screen). `set VALUE`: `refused` with `performance` (the stock closes its page in that picture mode), `changed` (below), `not_now`, `vendor`, `busy` or `value`, and in `value` what the fans have all the same. `set auto` over a step that no module has set changes nothing and answers with that step. A step is a fixed speed and not a floor: a low one can cool less than Auto. The heat protection of the vendor stays in charge: at the warning temperature it goes back to Auto for good, and Core never sends the step again (section "The fans"); limits `options` |
| `glasses` | models with a calibration of their own (`glasses_shift` in `hal/stock_rows.tsv`: where somebody has looked through a pair; the RS30 Pro Flagship G0171 today) | info, set, back | level 20: 3D glasses with Bluetooth, which the projector's own Bluetooth chip tells when each eye is to open, beside glasses for DLP-Link (section "The Bluetooth 3D glasses"). `info`: `state`, with `failed` also `reason`. `set ready` takes them, `set on` also broadcasts, with `swap_eyes`, `guard_us` and `trim_us`. `back`: lets go at once. To take them and to give them back starts Android's Bluetooth anew, so the remote is gone for some seconds; the broadcast itself starts and stops without that. Nothing waits: each new state is the event `glasses`. Limits `guard_min_us`, `guard_max_us`, `trim_max_us` |

## When two modules want the same

Core decides, never the modules among themselves. `ModulesTogetherTest` (lumen-core) asks all of it over one Core, and it
asks for a row here when a capability is new.

| what | who gets it | what the other one hears |
|---|---|---|
| `light` | the first one to dim. `off` goes before a dim: a black frame turns the light off although another module dims it | `busy`, until the first one lets go |
| `dble` | the module that drives the light (`owner=1`) goes before those that only switch the vendor's dynamic black off. These share it: it comes back when the last one lets go | `busy` |
| `hdmi_audio`, `hdmi_dv`, `dv_black` | the first one, each a layer of its own. Core makes the EDID copies of the inputs out of all three layers | refused `busy` |
| `colorspace` | the one that says what its Auto stands for (`colorspace.auto`) | `set` and `auto` refused `busy` |
| `fan` | the first one, until it sets `auto`. A step that waits for its module after a sleep or a restart is no hold | refused `busy` |
| `glasses` | the first one, until it lets go or ends. A place that only waits for its module, after a sleep or in the seconds after its end, goes to whoever comes, without another restart of Bluetooth | refused `busy` |
| `hud.line` | the first one | refused `replaced` |
| `overlay` | the newest card of a module whose row is on | refused `replaced`, until the panel is free |
| `stereo` | the last one to set a mode, so the row of the user goes before Auto 3D | `busy` in `stereo.info`, and the event `stereo` |
| `frames`, `signal`, `sensors`, `system`, `cec`, `edid`, `events` | everybody, from one capture and one read of the vendor or of the kernel | |
| `session`, `settings`, `rows`, `kmod` | each its own | |
| a row of the menu (`set`) | the last writer, as if the user had written it. A module writes only what the user has asked of it | the event `feature` |

What a module holds comes back when its row goes off, when it is updated or removed, when its process dies (the session
tells) and, for a hold with a lease, when it falls silent. A client that has no session, such as an older module that
runs on while Core starts anew, counts as gone after a minute without a call (`CoreSessions.heard`).

**What is owed.** A module that lets go is out at once, whatever the vendor says, and the next one can take the thing. The record of the loan stays until the way
back is confirmed: taken by the vendor and, where it can be read, read again. A refusal, an exception or no answer leaves it owed, and Core asks again after 5 s and
then after twice as long each time, at most 5 minutes (`Debt` in lumen-core, one for all). The debt ends when it is paid, when the user or the vendor has changed the
thing (it is his then), or when a new holder has taken it (his end pays). A record that outlives Core is written before the vendor is asked to change anything.

| loan | the record, and where | goes away when | tried again |
|---|---|---|---|
| `light` | a mark each for off and dimmed, RAM property | the vendor has taken the call that gives it back | with the watchdog of the lease, about 3 times a second, not during a sleep; at the wake |
| `dble` | what the user had, with its level, for each input, picture mode and kind of signal, on the disk, for the vendor stores the off of a module there (`ThreeDBlack`, the debts of the option Turn off DBLE in 3D) | the vendor has taken it back, or the user has set DBLE in that picture | when that picture is on screen again (the vendor's event for it, a wake, a start); and 5 s, twice as long each time |
| `stereo` | the modes that modules have sent, RAM property | the screen shows another mode | 5 s, twice as long each time; a Core that has just started 2 s |
| `hdmi_audio`, `hdmi_dv` | the binds themselves: the bridge knows them | the bridge has taken them away, and the input on screen has read its EDID again | 5 s, twice as long each time, and with each input that comes on screen |
| `dv_black` | the layer itself: Core reads it at its start | the layer, the vendor's rebuild and the EDID copies have the stock floor | 5 s, twice as long each time |
| `fan` | the package and its step, on the disk, for the vendor stores the step too | the vendor says Auto after Core has sent it. If the vendor went there by itself the mark stays until the module has heard of it | 5 s, twice as long each time. Not behind a dark screen, after which the vendor would put its step back |
| `glasses` | the name of the vendor's init service, RAM property `sys.lumen.rf3d`, for the place before that service is in RAM too | the vendor's service is under its name again and Android's Bluetooth is on | 30 s, twice as long each time, at most 5 minutes |
| `kmod` | the kernel modules of each package, on the disk | the loader says that they are out | 5 s, twice as long each time, for 5 minutes, since each try starts the root loader; then by the next Core |
| `overlay`, `hud` | none, it is Core's own window | at once | |
| `frames` | none, the capture ends with Core | its last client has gone | |
| `colorspace.auto` | none, a word for the signal panel | at once. The colour space itself is the vendor's value of that input: the module remembers what it replaced and gives it back | |
| the line under a row (`note.ID`) | the module's own settings | the module removes it. It shows only while the row is on, and a module that starts writes it anew | |

When Core itself ends (a crash, its own update) or the power goes, nobody is left to give anything back, so the next Core does it at its start:

| what | after the end of Core | after a restart or a power cut |
|---|---|---|
| light off or dimmed | the RAM marks tell it, and the light of the user comes back | the vendor's stored light |
| dynamic black (`dble`) | the disk tells it, and it comes back as the user had it, in each picture when that is on screen | the same: the vendor has stored the off |
| 3D mode | the RAM mark `sys.lumen.stereo` tells it, also when the Core before this one tried and was refused: the mode goes off if it still shows and no module has set one again | nothing is left of it. The light level from before 3D, where the vendor keeps the one of 3D, is on the disk |
| EDID copies (`hdmi_audio`, `hdmi_dv`) | the binds go, and an input that had one reads the vendor's file when it is on screen. A bridge that does not answer yet is asked again | the binds were in RAM |
| `dv_black` | the stock floor goes into the layer, unless the module asks again within a minute. The same when the layer cannot be read | the vendor's own files |
| `fan` | the step stays with the vendor and waits for its module for a minute, then Auto | an installed Lumen: the same. Lumen OS Live: a restart gives Auto back, a power cut leaves the step to the system of XGIMI (section "The fans") |
| `glasses` | Android's Bluetooth ends with the process that stood before the vendor's service, and waits for a name that nobody has, for the vendor registers once. The mark tells it: before any module asks, Core starts the vendor's init service anew and looks until Bluetooth is on. So long the remote is gone | nothing is left: the place, its mark and the program in the chip were in RAM |
| kernel modules | they stay, for they are the wish of the module and not of its process. Those that nobody wants any more go | Core loads them again after the boot, unless one took the kernel down |
| cards, the line of the HUD | gone with the app | gone |

A module that is removed has no files any more, so Core remembers itself which kernel modules it may have loaded: from before the load until the loader says that they are out.

## The signal (signal.info, apps/core/lumen-signal SignalState)

The projector keeps one state of the signal on screen. The signal panel, `signal.info`, `colorspace`, `stereo.receiver`,
the `transfer` of the frames feed and the network API all look at it, so they never disagree, and the vendor is read once
for all of them (at most two calls a second together, [README](../../apps/core/lumen-signal/README.md)).

- `port`: the HDMI input on screen, 0 = the projector's apps. `width`, `height`, `interlaced`, `dvi`, `vrr`, `allm`, `range`,
  `dv_mode`: the HDMI input's. Over the apps the sizes are 0 and the others are absent.
- `game`: the game mode runs.
- `want` (String[], level 19): only the items that it names are read for this answer, by their names in the limit `items` of `signal`, each at most a second old. It
  is for a module that has to know one thing for hours. A question without it keeps the whole state fresh for 5 s, so who asks again and again costs
  up to two calls of the vendor a second. One with it costs the calls of its items and nothing after them. What others keep fresh comes along. An older
  Core does not know the word and answers everything, so no module has to wait for a newer one because of it (`levels.tsv`).
- `hgig` (level 19), only for who names it in `want`: HGiG is on in the game menu, so the console maps the tones and the projector does not. A
  module with a tone curve of its own steps aside then. It is absent where the model has no HGiG or the vendor does not answer, and on an older
  Core; a module must not take that for a no that was said. The vendor drops HGiG with the game mode and with every change of the input.
- Every answer is about the signal on screen now. A new input, a new format (the vendor's event) or another size drops what
  the old one told, and a value that nobody has read for the new one yet, or that the vendor does not answer, is absent.
  An answer waits for the first reads of a signal, 1.5 s at the most.
- The rates, each with its own key and unit, none ever stands in for another:

| key | level | what | unit |
|---|---|---|---|
| `rate_centi` | 2 | the HDMI input's nominal rate: 2397 for 23.976 Hz, 5994 for 59.94, whatever the vendor rounds to; 0 over the apps and without a signal | 1/100 Hz |
| `rate_milli` | 14 | the same, 23976 and 59940; absent when there is none | mHz |
| `video_milli` | 14 | the frame rate of the film an app plays, only over the apps, only where the model's own rows have it and only while it is proven | mHz |
| `panel_hz` | 14 | the panel's own timing, over the apps, where the model's rows have it | Hz |
| `android_centi` | 14 | Android's display mode | 1/100 Hz |
| `chip_rate_centi` | 2 | the picture on the chip, cut to whole Hz; 0 where the model does not read it | 1/100 Hz |

  Before level 14 `rate_centi` was the vendor's raw read (2390, 5990) and over the apps the film's rate in mHz in the same
  field (24000, which reads as 240 Hz). A module that wants the content's rate takes `video_milli` when it is there, else
  `rate_centi`, else its own default.
- `hdr_type`, `hdr`: the vendor's kind, over the apps a local film's, or the kind of the receiver's HDR packet where the
  vendor missed it, as the panel names it (`colorspace.info` keeps the vendor's own word).

## The light (LightGovernor, apps/core/lumen-core)

The family hands over the calls it already makes and its limits; Core enforces for every module:
- range: `dim` clamped to the family floor and to the user's own light (never brighter than he set it), answered
  `clamped`;
- rate: one dim per `write_ms`, an off at least `off_ms` after the last on, else `limited` and nothing written;
- one holder per kind, off over dim, another module gets `busy`;
- lease: a holder silent past `lease_ms` gets its light back; a good frame of that module renews it;
- kill switch: the module's process dies (session token), Core unbinds it, or the package is removed: what it held
  comes back at once; a sleep parks it for the standby, the wake gives it back. This holds for every capability, and it
  is about one life of the module (`CoreCalls.Caller.life`): what a restarted module has taken again before the undo of
  its old process ran stays, and it hears no `busy` because of its old process;
- RAM marks (`sys.lumen.black_frame.off`, `sys.lumen.dynamic_light.dim`) written before the light goes off or dims: a
  restart of the projector app gives it back, a reboot brings the stored light back by itself; the crash handler gives
  it back first;
- the app itself comes first: its screensaver lowers the light through the same governor (`lower`), a module that dims
  loses its hold with the event `light_back` and hears `busy` until the screensaver is over;
- nothing is written while the light is the user's: an `on` or `back` of a module that holds nothing makes no HAL call.

`light.state` answers `held` (this module holds the light), `user_off` (the user's own Turn off screen) and `paused` (the light has to stay as it is now). Since level 18 a pause has a
`reason`, so that a module can tell the user what to change. It is the first of these that holds:

| `reason` | why |
|---|---|
| `off` | the light is off |
| `hdr` | the video is HDR |
| `3d` | 3D is on |
| `game` | the game mode is on |
| `boost` | the Boost is on |
| `iris` | the iris is at Dynamic, F5, F5.5 or F7, where the projector drives the light itself |
| `dble` | the user has turned DBLE on while a module holds it off |
| `unread` | the vendor does not answer |

Without a pause there is no `reason`, and an older Core never has one. A word that a module does not know is a pause like the others. The log of Core says the same words.

MT9681 (`CoreLight`): floor 0, full 1000, write 80 ms, off 40 ms, lease 1500 ms, user light re-read every 2 s and
before the first dim after a change of it by the user; dim = DisplayManager 116 with bSave 0, back = the same call at
the user level (a hundred for each of its ten steps), off/on = picture mute (DM 27), pause = HDR, 3D, game, light off, a light of the
vendor's own, a vendor DBLE turned on against a module's hold. The vendor has a light of its own with the Boost and at a stop
of the iris that holds the light (`PicturePageSequences.ownLight`, the rule of the screensaver too). The stored level is not
what the lasers do then, so a dim is refused, nothing goes back to that level, and `user` answers the full light. It is read as
often as the user's level, and after each choice of the user that moves the light (`CoreLight.lights`).
Before level 18 the pause took the vendor's word for 2D (1) for 3D and never ended, and the way back sent the
lowest light. The log says when a pause begins and ends and why, and who held DBLE off and why it came back, at most six lines
a minute each (`StateLog`): a problem report has the lines of Core and none of a module.

## The fans (FanCap, MT9681 `FanFamily`)

The vendor turns the fans, stores what was chosen (`fan_speed`) and brings it back itself after a restart, a standby and a dark screen. The stock settings app sends a value once, when the
user chooses it, and so does Core. Whatever else would send it again would undo the one thing that has to stay the vendor's: when one sensor reaches its warning temperature, it sets Auto and stores
that, and the step does not come back.

- Only TemperatureManager 2 `setFanMode` with 0 to 10 goes out (10 is Auto, step N is N - 1), after the reads that the stock makes. Never 4 `setFanRotationRate`: it moves one fan without changing
  the mode, and the way back at the warning temperature does not run then. Never 10 `setFanStandMode`.
- A sleep ends the run of a module, but not its step. A module that comes back after a sleep, or after a restart of Core or the projector, sets the step that its row has. If the vendor still has it, the module holds
  it again and nothing is sent. If not, it hears `changed` with the value of now and puts its row there. The same after its process has died: Core does not take the Auto of the vendor for its own.
- A module that is switched off, removed or dead leaves Auto.
- The vendor keeps the step on its own partition (xgimicri), one for the system of XGIMI, Lumen OS Live and an installed Lumen, and the mark of Core is only in the data of one of them. So Core gives Auto back
  before another system starts: at a power off or a restart of Live, while the final install writes, and before a factory reset. A module of Live sends its step again at the next start of Live.
  Nothing can be done at a power cut, or at a restart that Android does not announce (`adb reboot`): the step stays in the system of XGIMI, until Live starts again, or the user chooses Auto on the
  hidden page. Before an installed Lumen is taken away for the stock firmware, choose Auto.
- So a step may be there that no module has set. `set auto` tells it, and the module puts its row there, so that the user sees it and can choose Auto.
- A step does not follow the heat. In the picture mode Performance Auto runs at 220 to 255 of 255 and step 5 at 153, and high altitude mode only makes Auto stronger. The stock allows both beside a step, and so does Core.
- `fan_steps` names each firmware whose `libxgimi.so` somebody has read (`Msrv_Temperature_Control_Pid`, `SetFanMode` and `innerThread::run`), for a low step is safe only with that code. Not read, and so
  without the capability: X50 v1.2.66, TITAN v1.2.54 (its settings app), v1.2.99 and v1.3.44.
- All this was read in files and not tried on a projector: how loud a step is, and that the way back to Auto at the warning temperature works as it reads.

## The Bluetooth 3D glasses (GlassesCap, MT9681 `GlassesFamily`, lumen-rf3d)

Glasses for the 3D Synchronization Profile (sold as Full HD 3D Glasses) take the beat of the screen from a Bluetooth broadcast, to which any number of pairs may listen (one was tried), and glasses for DLP-Link go on beside them.
The engine is [lumen-rf3d](../../apps/core/lumen-rf3d/README.md). It stands between Android's Bluetooth and the vendor's service, passes everything of Android through, and adds the commands of the
glasses. `GlassesCap` says who may have them and for how long, `GlassesFamily` brings the two together with the calibration of the model.

- `glasses.set value=ready|on [swap_eyes] [guard_us] [trim_us]`: `ready` takes the place, `on` also broadcasts, and between the two Bluetooth does not start anew. `guard_us` is how long both eyes stay shut at
  each edge of a picture (500 to 3000, at first 1200). `trim_us` moves the calibration by up to 2000 microseconds to each side. A number that is left out stays as it was for this module. The answer is
  that of `info`, and it does not wait: the state is mostly `starting`. Refused: `busy`, `value`, and `not_now` while Android sleeps or goes down.
- `glasses.info`: `state`, `held`, `busy`, and while a module has the glasses what it wants: `value`, `swap_eyes`, `guard_us`, `trim_us`.

| `state` | what it means |
|---|---|
| `off` | nobody has them |
| `starting` | on the way, or back there after the chip, the vendor's service or Bluetooth has started anew |
| `ready` | taken, and nothing is sent |
| `on` | the chip broadcasts. Whether a pair listens nobody can tell |
| `other_firmware` | the chip has a firmware that the program was not made for. Nothing was written and nothing taken |
| `failed` | `reason` says why. By themselves heal `no_chip` (it is not on the USB bus or does not answer) and `bluetooth` (off, or not back yet; Core never switches on what the user has switched off). The others stay until the module has let go and asks again: `restart` (an earlier program is in the chip, and only a restart of the projector takes it out), `chip` (it did not keep the program, refused a command, or started anew more than three times in ten minutes), `service` (no service of the vendor that Core knows, no certain way back to it, or that service or Android's Bluetooth fell more than three times in ten minutes) |

- **The chip.** The firmware of the MT7920 refuses the commands of the glasses, so a program of ours goes into its memory, over the USB control endpoint and beside the driver of Android's
  Bluetooth. Before the first word is written the three words that it changes and 54 more, at each place of the firmware that the program calls, have to read as they did in the one firmware that it was made for, and its jumps are set only after all of it was read
  back. Nothing goes into the flash. The program stays until the chip or the projector starts anew, also after the module is gone, and does nothing without our commands.
- **The place.** `AppRules` lets one class of the projector app have binders beside `AidlTransport`: `AidlLink` of lumen-rf3d, and only for names that begin with `android.hardware.bluetooth.`. It serves nobody but
  Android's Bluetooth.
- **The end of a module** (its row goes off, it is removed, it dies) ends the broadcast at once. The place goes back 5 s later, so that an update or a crash costs the remote once and not twice. `glasses.back`
  does not wait. A failure is forgotten with it, and a module that is switched on anew is a new try. One that comes back after a sleep is none: a try may take the remote away twice.
- **A sleep** ends the broadcast before the module hears of it, and the place stays: nothing is taken or goes back while the remote has to wake the projector, and a restart of Bluetooth that is under way comes to its
  end before the projector sleeps. From the first look after the wake the module has a minute
  to come back. At a power off and a restart the chip falls silent and the place stays, for the restart gives it back.
- **A model** takes part with the row `glasses_shift`, the time from the beat of the screen to the first picture of a pair. Every other model has no such capability, and nothing asks its chip.
- Android does not say which of the two pictures of a pair is the left one, so a broadcast may begin with the eyes swapped. `swap_eyes` is for that. While it runs they stay as they are.

Seen on a G0171: the shutters open in turn and follow our values, and an earlier version of the program in the chip has broadcast for 17.5 hours without refusing a command. Not checked yet: a 3D picture, and so a whole
film, with this calibration from the projector's own chip (it was measured while another chip sent, with `guard_us` 2000), the picture with a shorter `guard_us`, many hours with this version of the program, Bluetooth sound at
the same time, the remote during the broadcast, and a sleep and a wake.

## Frames (MT9681 ModuleCaps)

No raw frame ever leaves Core. ONE capture thread (`FrameHub`, thread `LumenFrames`) captures at a fixed pace
(`pace_ms` 40 in the limits, `rate=pace`) while any module holds a frames lease, and reduces each frame in ONE pass
(`FrameStats.scan`) to what its clients asked: `lit` (black, noise_max, allowance) counts its lit pixels (Turn off
light on black frames) and says whether the user's own Turn off screen holds the light; `stats` (bar, subtitle)
answers mean, bright end, picture rows between bars, the 32-bin luma histogram and the scene pixels (Dynamic laser),
plus `peak` (the brightest channel of the brightest 0.05 % of the picture between the bars, subtitles included: what
the vendor's DBLE sees), `white` (pixels whose brightest channel is 250 or more and that are not warm, red minus blue at
most a tenth of red: FenceMan's near-white light, ClipGuard.h 2.49.0) and `area` (the pixels those two count); `level`
= `peak` alone (ClipGuard on a level 1 client). `info`/`caps` give the capture size, the pace and `dble_level`;
per-zone statistics are not offered (`zones=0`).

Per frame (level 2): every capture gets the next frame number. A call answers the first frame newer than `after` (the
module's own last `seq`) or, without it, than the last frame this session got, waiting at most `wait_ms` (300) for it;
a frame already there is read without a lock, and no call waits for a capture in progress or for another module. So a
module calls in a loop and gets each frame once, at the capture's pace, without polling. The answers carry `seq`,
`age_ms` (since the capture) and `capture_ms` (what the vendor's captureOneSync took). The pace: the vendor delivered
about 20 frames a second on a TITAN Noir Max (600 frames in 30 s); 40 ms caps it at 25. The
one pass cost 0.41 ms per 640x360 frame on a build host against 0.44 ms for the two passes it replaces (measured
in November 2026): about 1 % of one host core at the pace. A Core of API 9 or older captures once for every module call, with a full pass each, and a DBLE switch can wait
behind a capture there.

DBLE: `dble.off` holds the vendor's dynamic black off for this module (renew within 3 s), `dble.back` ends this
module's hold. While somebody holds it Core looks once a second whether the vendor has switched it on again, as it does with
another picture or signal, and switches it off (`DbleSwitch.retake`; one read when it is off); DBLE comes back only when the LAST holder lets go (`DbleLease`), and Core ends a module's hold by itself
when its session dies, closes or its lease runs out (kill switch, ModuleDbleTest). A back that the vendor refuses is sent
again while nobody holds DBLE. `owner=1` on off: the module
drives the laser (Dynamic laser) and owns DBLE while it holds it; the others' off answers `busy` and holds nothing, an
owner arriving takes over from the switchers (ClipGuard), who learn `busy` at their next call; one owner at a time.
Dynamic laser holds DBLE only while its rule acts (`DynamicLightRun.active`): paused for HDR, 3D, game, a light of the vendor's own, Full frame to
black or a DBLE turned on, it gives DBLE back at once. On the HAL side a DBLE that is on because nobody holds it is no
pause; only one that the user turned on against a hold is (`DbleSwitch.user`, no fight). The answers carry `dble_ms` (what
the vendor's last DBLE call took on the HAL thread, outside the capture) and `dble_level`, the user's DBLE strength
(`DbleStrength`): `high`, `low` or empty. DisplayManager 175 getDynamicBlackLevel (3 high, else low) on a firmware with
that row (X50/TITAN 1.3.38 and later), else the vendor's `xgimiconfig/<MODEL>/dlp/dynamicBlack.ini`: `type = 2` with
`force_level = 3` high (RS30 G0169, G0171), `force_level = 1` low (X50/TITAN 1.2.x, G0155, MIRA), anything else (type
3: G0170, the old RS30 line, AURA) empty. The path: provider call, the HAL thread's queue, then off = two vendor calls
(read the DBLE type, write 0) and the reads of the picture it is owed to, back = one write. What the laser does after the write (at once or
with its own ramp over several frames) is in no trace or note; FenceMan measured DBLE's climb with DBLE on (about
1.3 s to full at High), not the switch. Until a device run measures it, a module must assume the switch may take
several frames.

What this gives ClipGuard's scene rules (FenceMan's HTPC rules, clipguard SceneRules): a bright scene
gate on APL or peak with hysteresis, and a hold at cuts (DBLE off on the first bright frame seen, held N frames of the
signal, at the frame rate ClipGuard reads from `signal.info` every second: 32 frames of a 24p film = 1.33 s; over the apps
`rate_centi` is 0 and the film's rate, where it is known, is `video_milli`). No
look-ahead on HDMI without input lag: the reaction is the capture of the frame after the cut (at most one pace) plus
`dble_ms` plus the laser's own response, that is a frame or two at best; the first bright frame can still clip, the slow
climb after it no longer does. ClipGuard switches DBLE only; it never changes the picture.

## Multichannel PCM from HDMI (hdmi_audio, level 3)

For the module Multichannel audio from HDMI (`mcpcm`): a Nintendo Switch 2, or a media player with a 7.1
FLAC, sends multichannel PCM only to a sink whose EDID says so. Every stock input EDID of every XGIMI family says LPCM 2
channels + speakers FL/FR, and the vendor's own rewrite of the inputs' audio block (xcker CalculateEdidBySadInfo, fed
with the eARC capabilities or the soundbar's CEC answer) never touches LPCM or the speaker allocation.

- `hdmi_audio.pcm channels=6|8`: Core (lumen-core HdmiAudioCap) makes every EDID file of every HDMI input a copy of the
  unit's own stock file with the LPCM descriptor's channel count and the speaker allocation changed (EdidAudio: four
  bytes and the CTA checksum, nothing moved; the gate `onlyAudioChanged` runs on every copy), the image's root bridge
  `lumen_edid` (vendors/xgimi/image/lumen_edid.rc / .sh) binds the copies read-only from a tmpfs over
  `/mnt/vendor/xgimiconfig/<model>/tv/<name>_<port>.bin`, and the input on screen reads its EDID again by the relink's
  flip and write back (HdmiRelink.reloadShown: two HPD pulses, the user's EDID version kept). The vendor HAL reads that
  file whenever it writes the input's EDID index (seen on the X50's stock firmware), so the other inputs read
  the copy the first time they are on screen (`ports` lists the inputs that did).
- Safety in Core: refused (`refused`, `reason` = no_earc) unless the sound output is HDMI eARC with the link up (plain
  ARC carries two PCM channels); taken back the moment eARC goes; one holder (`busy`); `back`, the session's death, its
  close or the package's removal give the stock files back (each input reloaded when on screen); binds an earlier run
  of the projector app left are taken away at its start; what the bridge does not do is asked again; a reboot drops them. While the bridge binds or unbinds (seconds),
  a second `pcm` answers `refused`/`busy` at once instead of waiting, and Core's other callers (info, the kill switch)
  never wait for the bridge.
- `route` (limits and info) names the path the received PCM takes: `dsp` = the vendor's own sound path. The chip's HDMI
  RX to eARC hardware bypass (mik.ko MI_AOUT attr 0x120D: an AOUT handle of the ARC/eARC path, one byte on/off, then
  MApi_AUDIO_SetCommAudioInfo 0x814c) and the vendor's "customer SAD" EDID mode (MI_EXTIN attr 24: a length byte and
  the SADs, sticky) exist, but mik.ko's user copy (MI_DEV_UserCopyDoSetAttr) sizes every parameter by a table first
  and has no row for either (TITAN / X50 1.3.38: AOUT 0x1207..0x120E and EXTIN 0x18 answer "Unknown eParamType"): no
  user space process, stock or Lumen, root or not, can set them; only kernel code can (both are exported symbols).
  Not measured yet: whether the vendor's own path passes 6 / 8 PCM channels to the receiver.
- Families: MT9681 (X50 Ultra, Ultra Max, TITAN, RS30, MIRA, AURA: the X50 and RS30 recipes ship the bridge, X50 App
  installs `EarcPcm`, core feature `earc-pcm`). Z9X and Z9X HB have the same files and the same relink
  (GmpfRelinkHost), but their images do not ship the bridge. Play 6: no ARC/eARC output, nothing to carry it.

## Kernel modules (kmod, level 7)

A root loader service in the image, asked only by Lumen Core; Store modules bring their built kernel modules. Every
check is done offline or in Core, before anything is loaded. Every family (MT9681, MT5877, MT9660, MT5889) has the
loader; a kernel without a profile row loads nothing.

- A module declares its kernel modules in `assets/lumen_kmod/kmod.rows` (lumen-core `KmodRows`, fail-closed): `ko NAME
  PROFILE ASSET SHA256 [api=N] [params=KEY,..] [stage=STAGE:PRIORITY,..]`, the built `.ko` files next to it, one per
  kernel profile.
- The image carries `/system/etc/lumen/kprofiles.tsv` (the vendor layer's table, `KernelProfiles`): per profile the arch,
  sizeof(struct module) and the module_layout CRC, per stock kernel build its exact `/proc/version`, per profile the Lumen
  port hub (file, sha256, API major) once it ships. One built `.ko` per profile loads on every kernel of that profile.
- `kmod.load`: Core refuses before root is asked unless the caller is a trusted module, the kernel's banner is a row,
  `kernel.modules_disabled` is 0, the module has a row for that profile and each file passes `KernelModules.check`:
  sha256, ELF class and machine of the profile, `.gnu.linkonce.this_module` = the profile's struct module size,
  module_layout CRC = the profile's, vermagic after the release = that of a stock vendor module of this unit with the
  same module_layout (`/vendor/lib/modules`), `.modinfo` name = the row's, a GPL-compatible licence, `depends=` nothing
  but the hub, `import_ns` nothing but `LUMEN_PORT`, every `lumen_port_*` import of the row's API major and a hub of
  that API in the image (checked the same way). The full CRC check of every import against each stock kernel of the
  profile is offline, before a build is published.
- The root half `platform/image/lumen_kmod.rc` / `.sh` (`u:r:su:s0` oneshot on `sys.lumen.kmod.req`, only after
  `sys.boot_completed`): the request is read only from the data folder of the Lumen Core package
  (`org.lumen.projector` or `org.lumen.<line>.projector`, platform-signed, its uid owns the file), so no other app can
  drive it. It checks the profile again, `modules_disabled`, the sha256 of the copy it stages in `/dev/lumen_kmod`, then
  runs ONE transaction: the hub first, then the module's kernel modules, `pending` in the journal
  (`/data/lumen/kmod/journal`, brought to the disk first) before each insmod and `ok` after a clean kernel log window; a refused insmod or an Oops
  / BUG / Unknown symbol / disagrees about version / CFI line (also after a 1 s settle) takes everything of the request
  out in reverse order. Loop guard: a `pending` an earlier boot left, or a crash trace in pstore naming a module, blocks
  that build for the automatic load until the module is updated; crashes in two boots keep every module out until
  Core is updated (a newer Core lifts it).
- Core loads a module's kernel modules again after every boot (once the boot completed, `mode auto`) while it wants
  them (it asked `load`, not `unload`), sets its declared parameters again (`kmod.param`: only a key its row declares,
  only `/sys/module/NAME/parameters/KEY`; with `keys` and `values`, level 15, several in one request to the loader),
  loads the new build after an update, unloads them when the module asks or is removed (the hub too when no other
  client needs it). A module's process dying changes nothing.
- No request is lost. Init ignores the start of a oneshot that still runs, so a request that came while the loader was
  just ending was lost (so in the images whose own Core is below level 15). Every request leaves the mark
  `sys.lumen.kmod.more`, and init starts the loader once more when it has ended and the mark is there; a request that
  has its answer is not served again. Core also sets a request without an answer again every 500 ms, the same with the
  same token (a Core from the Store on an older image), for 20 s at most. It asks for the loader's state only after
  its own start and after a request without an answer: every answer lists what is loaded, and nobody else asks the
  loader. Test: `KernelModulesTest`. The other root helpers that answer requests (`lumen_nodes`,
  `lumen_edid`, `lumen_hdmirx`, `lumen_report`) have the same mark, and `./gradlew :image-plan:modelRules` asks the init files
  of every image for it.
- SELinux: the images run permissive and the loader runs in `u:r:su:s0` like every Lumen root helper; it has no
  domain of its own yet.

## HDMI-CEC and EDID for tools (cec, edid, level 8)

For the CEC tools and EDID info modules (`cec-tools`, `edid-info`, from Avalones'
HDMI-CEC Inspector and HDMI Edid Center). Core never opens the vendor CEC HAL: system_server is its one client.

- `cec` (`CecCap`, Android side `CecCaps`): `info` = `on` (HDMI-CEC switched on), `physical` (the projector's own
  address), `options` (the opcodes `send` takes); `devices` = parallel arrays `logical`, `physicals`, `ports`, `types`,
  `vendors`, `powers`, `names` of the framework's device list; `history` = the framework's own message history (the
  `hdmi_control` dump, lumen-hdmi `CecDump` + `CecLog`, DUMP, handed to Core by the projector app's `HdmiCoreCaps`
  where the app has it; elsewhere `no_history`): `dirs` (R received, S sent, H a 5 V change) and
  `frames` ("80:9D:10:00", for H "port=1 connected=true"), oldest first, and `times` (parallel: when the framework
  logged each one, epoch ms as text in the projector's own time zone, "" when a line has none; a Core before times
  gives no `times`), read at most once a second (a second ask gets the last read with `limited`).
- `cec.send` with `frame` (int[] 1..16 bytes, header first) sends only what a TV's framework sends itself: `<Vendor
  Command>` 0x89 (`HdmiTvClient.sendVendorCommand`), `<Standby>` 0x36 or UI command Power Off to a known device
  (`powerOffRemoteDevice`), `<Set Stream Path>` 0x86 to a known device (`deviceSelect`: the framework wakes it first),
  a UI command key to the active source (`sendKeyEvent`, the framework's key table: navigation, numbers, media);
  `<User Control Released>` needs nothing. Everything else is refused before the framework is asked: `frame`,
  `cec_off`, `unsupported` (polls, queries, Power / Power On, which a TV's framework only does by selecting),
  `broadcast`, `no_device`, `not_active_source`, `limited` (one send per 200 ms), `failed` (the framework said no).
  A raw transmit of any frame would need the HAL's second client or a framework change: not done.
- `edid` (`EdidCap`, Android side the projector app's `HdmiCoreCaps`, feature `hdmi-core-caps`): `info` = `names`
  (`edid<version>_<input>.bin`), `ports`, `sizes`; `read` adds `data` (lower-case hex). The bridge's read verb only
  (`EdidBridge.stock`, the stock files the vendor HAL offers), kept and read again at most every 10 s. No verb writes:
  Lumen's only EDID writes stay the bound copies of `hdmi_audio` and `hdmi_dv` (a few audio bytes and one Dolby byte,
  taken back with their holders). EdidCapTest holds the Android side of both capabilities to the read (no bind, no
  unbind, no request property).
- Families: `cec` wherever the framework has a TV device (every Lumen image, checked at Core start), its history where
  the projector app has `HdmiCoreCaps` (MT9681, Z9X, Z9X HB, RS 20; not the Play 6); `edid` where `EdidBridge.present()`
  (MT9681). A module asks `caps` and hides what the unit lacks.

## Level 9: analysis feed, overlay host, picture HUD fields

The wire names are in CoreProtocol (CoreProtocolTest pins them); the MT9681 `FrameHub` serves `frames.feed`, Core
registers `overlay` and `hud` on every family (`OverlayCaps`) and `CoreOverlay` draws them in the windows of the projector app; the
line of the HUD is the module Picture HUD's (section 3). Why generic: the picture HUD, the Waveform, the Vectorscope
and the Brightness meter (luminance histogram in nits with the DBLE clip point, max frame brightness, current laser /
DBLE level) must never start four captures or four windows. ONE capture, ONE analysis feed, ONE overlay
host, all in Core; the drawing logic of an OSD lives in its module (the algorithm in the module, hardware and windows in
Core, as for every module).

### 1. One analysis feed (`frames.feed`)

- Source: Core's ONE frame capture (MT9681 `FrameHub`, thread `LumenFrames`, the capture that Dynamic laser, Turn off
  light on black frames and ClipGuard already share). The feed never opens a capture of its own: while only feed
  clients hold a lease the hub captures at the feed pace (`feed_ms`), with any 40 ms client it reuses those frames.
- Pace: one feed frame every `feed_ms` (250 ms = 4 a second) at most, reduced ONCE for all subscribers; a call waits at
  most `wait_ms` (default 300, max 600) for a feed frame newer than `after` (its own last `seq`), so a module loops
  `frames.feed` without polling, exactly like `frames.stats`. Lease: a subscriber silent for 3 s is dropped; the last one
  gone stops the feed (and the capture when no other frames client is left). `frames.close` ends the lease at once.
- Families: MT9681 ONLY, where `caps` lists `frames` with `feed` among its verbs (X50 Ultra, Ultra Max, TITAN, RS30,
  MIRA, AURA). The other families have no frame capture path in our code (the only one is
  the MT9681 VSS client, `vendors/xgimi/hal/mt9681-aidl`): no feed there; the overlay host and the HUD still work,
  frame-based fields are hidden.
- Capture point: the feed's frames are taken at VSS point 8, the video BEFORE the OSD blend (stock `vendor/bin/Cap` of
  the TITAN / X50 1.3.38: MI 7 VOP2 without OSD; the VSS service maps 9 VIDEO_WITH_UI to MI 7 + OSD and 8 to MI 7
  alone), so a waveform never measures its own card or a menu; Turn off light on black frames, Dynamic laser and
  ClipGuard keep point 9 (the picture as shown). A unit that refuses 8 while 9 answers gives the feed at 9. Every feed
  answer says which: `point` int, `osd` bool (true = Lumen's UI is in the frames); `frames.info` limits `feed_point`.
  Not live-checked yet: the first `capture probe (point 8)` log line of a unit proves it.
- Request (Bundle): `want` String[] of `stats` (always cheap), `luma`, `chroma`; `after` long; `wait_ms` int.
- Answer (every call): `seq` long, `age_ms` int (since the capture), `capture_ms` int, `feed_ms` int,
  `transfer` String (`sdr` | `pq` | `hlg` | `` unknown, from the signal reader), `point`, `osd`, and with `stats`:
  - `hist` int[256]: Y' code histogram of the whole captured frame (Y' = BT.709 weights on the captured 8-bit R,G,B,
    full range 0..255; letterbox bars included);
  - `max` int: the highest Y' code; `peak` int: the brightest channel of the brightest 0.05 % (what DBLE sees, as
    `frames.stats`); `apl` int: mean Y' in per mille of 255 (0..1000); `p995` int: the Y' code below which 99.5 % of
    the pixels lie; `pixels` int;
  - `dble_level` String (`high` | `low` | ``) as in `frames.info`.
  - `luma` byte[] `fw` x `fh` (160 x 90, row-major, Y' codes) when asked;
  - `chroma`: `cb`, `cr` byte[] (`fw`/2 x `fh`/2 = 80 x 45, offset binary 128 = neutral, BT.709) when asked.

  The hub keeps the latest feed frame beside the latest frame: with a 40 ms client five of six frames carry no feed, and
  a client that looks without waiting still finds it. A call that found no newer frame in its wait answers the module's
  own last `seq` and no numbers; `refused` comes only when the capture gives none.

  No full-resolution frame ever leaves Core. A waveform and a vectorscope need this thumbnail, and only Lumen-signed
  modules get it; 160 x 90 at 4 a second is no copy of the film. Protected (secure) video: when the capture refuses or
  returns no frame, `seq` does not move and the answer says `refused` = `secure` | `no_video`.
- Nits: the feed gives codes, not nits. Points 8 and 9 are both at the END of the display path (after the scaler, the
  picture processing and the HDR tone mapping): the codes are display-referred, light on screen ~ peak x (code/255)^2.2,
  not ST 2084 of the code. `transfer` names the SOURCE signal only. A nits view labels its scale as an estimate.
- Cost: one extra pass over the capture per feed frame (the same single-pass scan as FrameStats.scan, plus a 4 x 4 box
  downscale); about 0.5 ms per 640 x 360 frame on a build host, at 4 a second well under 1 % of one core.
- Limits (`frames.info`, `caps`): `feed_ms`, `feed_w`, `feed_h`.

### 2. One overlay host (`overlay`)

Windows over playback are Core's (UI over video = an overlay window of OverlayHost, never an activity, never blur, never
a wide-colour window). A module never adds a window; it hands Core a declarative card and Core
draws it.

- Window: one passive (never focusable, never touchable) `TYPE_APPLICATION_OVERLAY` window of the projector app,
  trusted overlay where the app holds INTERNAL_SYSTEM_WINDOW (`lumen-ui Overlays.passive`), translucent, on the UI
  plane only (video keeps its plane, `./gradlew :kt:guardVideoPlane`).
- Slots: `line` = the HUD line at the top edge (the module Picture HUD's, with fields of the others: section 3);
  `panel` = ONE module card, top right by default, as large as its text and its chart are (max 480 x 270 dp of a screen of 960 x 540 dp; Core scales a larger image down, never up).
  A Core below level 19 gives it half of that each way: there a line is cut after about 30 characters, and a title with six lines does not fit.
- One card at a time: the newest `overlay.show` of a module whose own row is on takes the panel; the module that held
  it gets `refused` `replaced` on every show until the panel is free again (the new holder hides, dies or is turned
  off) or it calls `overlay.hide` itself; then its next show takes the panel. The HUD line and one card may show together.
  A sleep ends all modules, and after it they start in any order: the one that was pushed out before it does not push the other one out.
- A card on the screen gets wider at once, but narrower only by more than its side margin (48 px), and all digits are of one width: so its text does not jump with its numbers.
- Hidden, never queued, while any Lumen panel, the quick menu, All settings, a tool screen (focus, keystone, zoom), a
  notice card, the power menu, the screensaver or screen off is up (`OverlayHost.covered()`, `Notify`, the screen and
  dream broadcasts: `CoreOverlay`), and back by itself when they go. So no menu screenshot or menu test render ever
  shows an overlay.
- Kill switch: the module's session dying, closing, its package removed or its row turned off removes its card at once.
- Verbs: `overlay.info` -> `slots`, `shown` (bool), `hidden_by` (`menu` | `screen` | ``), `max_w`, `max_h`,
  `rate_ms` (250); `overlay.show` (Bundle below) -> `shown` | `hidden` (accepted, drawn when the menu goes) |
  `refused` + `reason` (`size`, `rate`, `row_off`, `no_session`); `overlay.hide` -> ok.
- Card spec (all optional, Bundle typed values only):
  - `title` String (<= 32 chars), `text` String[] (<= 6 lines, <= 48 chars each, theme caption text);
  - `img` byte[] alpha8, `img_w` x `img_h` <= 256 x 256, tinted with `img_ink` (a theme role: `accent` | `on_surface`
    | `warning` | `muted`), drawn in the card under the text: a waveform or a vectorscope plotted by the module;
  - `bars` int[] (<= 256) with `bars_max` int: a histogram as bars; `marks` int[] (bar index or image x) with
    `mark_labels` String[] (<= 4): vertical marker lines (DBLE clip point, max frame brightness);
  - `curve` int[] x0,y0,x1,y1,... (<= 512 points, image coordinates): a polyline;
  - `grid` String: `none` | `ire` (0/50/100 lines) | `vector` (vectorscope targets);
  - `place` String: `tr` (default) | `tl` | `br` | `bl` | `bottom` (a full-width strip at the bottom edge); an unknown
    value is `tr`, never a refusal.
  Without `img`, `bars` and `curve` are drawn in a chart of 256 x 128 (the curve's coordinates in that box); with `img`
  the chart is the image (bars and marks spread over its width).
  Payload <= 64 KB, one `show` per `rate_ms` (sooner: `refused` `rate`, nothing drawn). Core draws on its main thread
  into one cached bitmap per card, colours and sizes from theme tokens (`tools/theme/tokens.json`), Inter.
- Families: every family (the window is shared core UI); a card that needs the feed is useful only where the feed is.

### 3. The line of the HUD and its fields (`hud`)

- One thin line at the top of the picture:
  `HDR10 | APL 2.5% P99.5 81% | Laser 553/1000 (L=0.55) | LUT 1.81x | FFTB ARM`. The Store module Picture HUD
  (`picture-hud` in lumen-modules) reads and words it, Core owns the window, the pace and the hiding. Without the module there
  is no line. Until level 13 Core made the line itself for a row of the menu; Core hands that row's switch over to the
  module once (`HudHandover`).
- `hud.line` with `text` (level 13; one row, <= 96 chars, "" = only the others' fields): the calling module gives the
  line. It calls again at least every 5 s, also under a menu and with the same text, or the line goes. One module at a
  time (`refused` `replaced`), and only while its own row is on (`row_off`). The line goes at once with the module's
  session.
- The answer of `hud.line` and of `hud.info`: `on` (there is a line), `shown` and `hidden_by` (`menu` | `screen` |
  ``), and where Core has the light `light` of `light_full`, what is on screen now (a module's dim too; a vendor READ
  at most every 2 s, never a write). A module reads nothing while the line is hidden and lets the feed go.
- What the module says: the signal type (`SDR`, `HDR10`, `HDR10+`, `HLG`, `DV`, `Vivid` from `signal.info`), `APL x%` and
  `P99.5 y%` (feed `apl`, `p995`/255) and `Laser L/F (L=l)`. A field that the family cannot read is left out: outside of
  MT9681 (no capture, no light) the line is the signal type alone.
- Fields of any other module: `hud.put` with `fields` String[] of `KEY=TEXT` (<= 4 per module, KEY `[a-z][a-z0-9_]{0,15}`,
  TEXT <= 24 chars), shown behind the line in module package order, dropped 2 s after the module's last put (TTL), on its
  death or removal. A module that runs gives them with `ModuleService.hud(...)` in its `begin` (lumen-module-api
  `HudFields`: looked at twice a second only while the HUD is on, put again when changed and within the TTL). In place:
  Turn off light on black frames `fftb` (`FFTB IDLE` | `FFTB ARM` | `FFTB DARK`), Dynamic laser `dl` (`DL 420/1000` |
  `DL USER` | `DL PAUSE`). Not yet: Lumen HDR `lut` (`LUT 1.81x`): its live gain is a
  value of its kernel module, so it needs a read through Core's `kmod` first.
- A module computes its fields only while the HUD is on: `on` of `hud.info`, and the event `hud` = `on` | `off` with every
  change (events.poll).
- Pace: the line is redrawn at most every 250 ms and only when its text changed; the HUD never writes a picture, light
  or DBLE setting (no DLP write, ever) and hides by the overlay host's rule.

### Signal fields for the dashboards (level 9)

`signal.info` also carries what the HDMI receiver itself reports (lumen-signal `HdmiRxInfo` through the image's
`lumen_hdmirx` bridge, the signal panel's source; images of the Z9X, HB and the MT9681 family): `format` (`rgb` |
`yuv444` | `yuv422` | `yuv420`), `depth`, `colorimetry`, `quant`, `eotf`, `master_max`, `master_min`, `max_cll`,
`max_fall`, each only when the report has it. One report serves the panel and every module: it is asked for each new
signal in the background, and an open one is checked again every minute (not on the HB, whose read stalls the picture about
0.4 s), so the fields come with a later answer of the same signal. They go with the signal they describe.

### 4. Wire names (CoreProtocol, level 9)

| name | value |
|---|---|
| `CAP_OVERLAY`, `CAP_HUD` | `overlay`, `hud` |
| `FRAMES_FEED` | `feed` (verb of `frames`) |
| `OVERLAY_SHOW`, `OVERLAY_HIDE`, `OVERLAY_INFO` | `show`, `hide`, `info` |
| `HUD_PUT`, `HUD_INFO`, `HUD_LINE` | `put`, `info`, `line` (level 13) |
| `EV_HUD` | `hud` |
| feed keys | `want`, `stats`, `luma`, `chroma`, `hist`, `max`, `apl`, `p995`, `fw`, `fh`, `cb`, `cr`, `feed_ms`, `transfer` |
| card keys | `id`, `slot`, `title`, `text`, `img`, `img_w`, `img_h`, `img_ink`, `bars`, `bars_max`, `marks`, `mark_labels`, `curve`, `grid`, `place` |
| `KEY_PLACE`, `PLACE_*` | `place`: `tr`, `tl`, `br`, `bl`, `bottom` |
| `KEY_POINT`, `KEY_OSD` | `point`, `osd` (feed answers) |
| signal.info (level 9 additions) | `format`, `depth`, `colorimetry`, `quant`, `eotf`, `master_max`, `master_min`, `max_cll`, `max_fall` |
| hud keys | `fields`, `on`, and at level 13 `text`, `light`, `light_full` |
| reasons | `replaced`, `hidden`, `secure`, `no_video`, `size`, `rate`, `row_off`, `no_session` |
| `HIDDEN_MENU`, `HIDDEN_SCREEN` | `menu`, `screen` (values of `hidden_by`) |

The typed Bundle schema of the door grows by one type at level 9: `byte[]` (<= 64 KB per value), for `img`, `luma`,
`cb`, `cr`. A Core below 9 answers `frames.feed`, `overlay.*`, `hud.*` with `unknown`: check `info` `api` >= 9 first.

### 5. How the picture scopes use it

The modules `waveform`, `vectorscope` and `picture-brightness` with the shared code in `apps/core/lumen-scopes`:

- Waveform: `frames.feed want=luma` at 4 Hz; per column of the 160 x 90 thumbnail a Y' distribution -> an alpha8
  image 160 x 128 -> `overlay.show img=... grid=ire`.
- Vectorscope: `want=chroma`; plot (cb, cr) pairs into a 128 x 128 alpha8 image -> `overlay.show img=... grid=vector`.
- Brightness meter: `want=stats`; `hist` mapped to nits by `transfer` into `bars`, `marks` = DBLE clip point and max
  frame, `text` = max nits, APL, laser and DBLE level (`light.state`, `frames.info dble_level`).

## Dolby Vision off per input (hdmi_dv, level 10)

On the families whose input EDIDs offer Dolby Vision, the vendor's DV path maps to a display Tmin of 0.1 nit (every
MT9681 `dolby_factory_0N.cfg`), so films whose L2 trims lift black look grey and dark detail is crushed; the user's way
out is HDR10 on that input. A Store module (`dv-input`) asks Core; Core owns the files.

- One copy set per unit, two layers (lumen-core `HdmiAudioCap`): `hdmi_audio`'s PCM and `hdmi_dv`'s Dolby Vision off.
  Every copy is composed from the unit's own stock file with both layers (`EdidDolby.compose`: the Dolby VSVDB's OUI
  first byte 46 -> 00 and the CTA checksum; with PCM 7.1 four bytes in all) and passes `EdidDolby.allowed` (only the
  audio bytes, that OUI byte to 0x00 and the checksum, at most the bridge's `MAX_DIFF` 5, the audio part still passing
  `EdidAudio.onlyAudioChanged`) before the bridge binds it. Proven on the 237 stock files with the block of the TITAN
  1.3.44, RS30 1.1.42, RS30 Pro Flagship 1.2.11 and AURA 6.18.26 trees (`EdidDolbyTest.realStockTreesWhenGiven`):
  two bytes alone, four with PCM. A layer that goes leaves the other bound
  (a rebind), both gone = unbind; per input Core keeps what the input read last, so only inputs whose files changed
  reload (the input on screen at once by the relink's stock HPD path, the others when they come on screen).
- `hdmi_dv.set off=[N...]`: the whole list of inputs whose Dolby Vision is off (empty = all on); refused `busy` (another
  module holds the layer, a bind runs), `no_dv` (an input whose stock files carry no Dolby block), `ports`, `edid`,
  `bridge` (the bridge failed: everything unbound, both layers gone). `info`: `ports` (inputs with the block; empty
  until Core read the stock files, which it does once at start on the bridge thread), `off`, `port` (the input on
  screen), `held`, `busy`. `back` and the holder's stop, death or removal give the stock block back on Core's worker.
- Families: the capability is installed with `hdmi_audio` (`EarcPcm`, MT9681 recipes with the bridge); after the start
  read it lists no verb where no input carries the block (MIRA G0109/G0110: no DV in any input EDID). The other
  families have no input EDID with Dolby Vision, and most have no bridge: no capability, no module.
- The module runs while installed and Android is awake (its row's tokens are never off), so a sleep gives the stock
  block back and the wake sets the kept list again (one bind; the input on screen reloads once).

## Dolby Vision black level (dv_black, level 11)

The per-input switch above is the way around; this one changes the cause, the display target's black floor. On every
MT9681 model with Dolby Vision the vendor's DV parser (libdvpqcfg in the gmpf HAL) builds the DM target from
`dolby_factory_0N.cfg` overridden by a user file it writes itself (`HDR_BIN/dolby_user_0N.txt`, one per light-mode set,
from HDR.ini `[dolby_level] *dolby_user`); both say Tmin 0.1 nit. The bin the HAL pushes to the driver
(`/data/dolby.bin`) is generated from those two text files at the HAL start, on a light or lens mode change and on every
DV screen size or gain set (HAL call 73); `dolby_0N.bin` is never read (static: libdvpqcfg MAdp_DvPqCfg_Control; live,
RS30 Pro Flagship: `/data/dolby.bin` differs from every `dolby_0N.bin`). No signature or checksum on either file, the
parser clamps ranges (Tmin 0.00001..2, default 0.005).

- Corrected floor 0.005 nit (`DvTarget.CORRECTED`): Dolby's own parser default and what these laser projectors reach
  in dark scenes with their dynamic black (Tmax 270..500 nit at rated 100,000:1 = 0.003..0.005 nit); the stock 0.1 is
  their static native black (about 3,000:1). With 0.1 an L2 power trim below 2048 lifts black by up to 22 of 1023
  codes (above the dynamic black's threshold 0x13, so the laser never dims); with 0.005 at most 9 (`DvModelTest`).
- One RAM layer, never a vendor write: the image's EDID bridge (`lumen_edid.sh`, verbs `dvstock`, `dvopen`, `dvsnap`,
  `dvseal`, `dvstate`) mounts one tmpfs and binds a copy over each existing user file. Core (`DvBlackCap`): open the
  layer writable, have the vendor rebuild with its current size and gain (it writes its table into RAM), read that,
  set only the Tmin lines (`DvTarget.withTmin`, same width, every other byte the vendor's, gate `DvTarget.allowed`,
  the bridge checks again), seal the layer read-only (the vendor's next write fails), rebuild again (the vendor reads
  the sealed files). Stock = the stock Tmin values sealed into the layer. The layer is never taken away before a
  restart: the vendor's table may hold the layer's values and would write them to the real file. A DV screen size or
  gain change from the menu re-applies (`ColorSequences.afterDvSet`); a size that only the layer holds is remembered
  and written by the vendor's own call at the next start.
- EDID: the inputs' Dolby VSVDB v2 Target Min PQ (5 bits, PQ = 20 x code) from 12 (PQ 240 = 0.0865 nit) to 3 (PQ 60 =
  0.0047 nit), one byte and the checksum in `hdmi_audio`'s copy set (`HdmiAudioCap.floor`, `EdidDolby.compose(...,
  floor)`), so a player that tone maps itself (low latency DV) aims at the same black. Dolby Vision off wins.
- `dv_black.set value=corrected|stock`; refused `busy`, `value`, `no_files` (the unit holds no user file: DV never
  played), `bridge`, `file` (a user file of another shape), `hal` (sealed, the vendor did not rebuild: its next rebuild
  reads it; the holder is kept so the kill switch finds it). `info`: `value`, `tmin`, `files`, `held`, `busy`. `back`
  and the holder's stop, death or removal seal the stock floor back on Core's worker. When the bridge, the vendor or
  the EDID copies do not take it, Core asks again after 5 s, then after twice as long each time, at most 5 minutes. A
  corrected floor that a restart of the projector app finds goes back too, unless the module asks for it within a minute.
- Families: installed by the MT9681 family (`org.lumen.projector.modules.DvBlackFamily`, wired by its App with the DV
  screen size call) where the menu has the DV screen page and the bridge answers
  `dvstate`; no capability elsewhere. The row is in `dv-input` (beta, Stock by default).

## Colour space of the HDMI input (colorspace, level 12 and 19)

For the Auto colour space module (`auto-colorspace`, its README.md). Core owns the
vendor path, the module only decides. No new vendor call: the reads are the signal state's
(`SignalItem.HDR` = getHdrType, `COLOR_SPACE` = getHdmiColorSpaceInfo, the input's size, the game flag), the write is
the menu's colour space row `picture.gamut` through the menu engine, so every stock refusal and the read-back hold.

- Offered only where the reader has the colour space item (the firmware has the label call) and the row has BT.2020
  and BT.709: X50 Ultra, Ultra Max on v1.3.38, every TITAN and the RS30 Flagship line (G0155, G0169, G0171: the stock
  xhplayer reads the same call). On the Z9X and the Z9X HB (no label call) the family hands Core its own
  colour space control (`LumenCore.colorSpace`, `ColorSpaceCap.Path`: GMPF 111 / 112 of the row with its stock refusals,
  but also in the AI picture modes of the Z9X, where the stock closes the page of the row) and the label is the receiver's AVI report (`HdmiRxInfo.colorSpaceLabel`, of the signal state's
  receiver report for the input and the picture size on screen now; no answer = no label). Elsewhere `caps`
  lists no `colorspace`, and neither on the G0113, whose stock has no such setting (`model_features.tsv` COLOR_SPACE).
- `colorspace.info` (`on` = true also reads the row's value and the picture mode): `port` (the HDMI input on screen,
  0 = the internal player or the home screen, never read), `present`, `hdr_type`, `label` (1 BT.2020, 2 DCI-P3, 3
  BT.709, -1 none or not mapped), `game`, `options` (the row's stock tokens), `value`, `mode`, and with the value
  `switchable` (false while the vendor does not switch the colour space in the lens mode on, the 5-segment Boost mode,
  dispcomm.ini `LensDispSupportColorSpace {1, 0}`; absent when the unit does not tell). Since level 19 also `in_game`: true where the
  game menu of the stock has the colour space (`game_menu.items` of the model's menu profile has `cs`: the MT9681 models), so a write
  has its place in a game too. It is never false: a module writes in a game only where it hears the word. One fresh read at most
  every `min_ms` (400); a faster ask gets the last read with `limited`; a read with the value is never answered with
  one without it; a write makes the last read stale.
- `colorspace.label` (level 19): `port` and `label` alone. The vendor sends no event when an SDR source changes only its colour
  space, so a module that follows the label has to look now and then, and `info` is six calls of the vendor. This is one, none while the
  signal state keeps the label fresh for an open signal panel or another module, and none over the apps. `min_ms` holds for it too. Only where the firmware has the label
  call: a report of the receiver (Z9X, Z9X HB) takes 0.3 to 1.7 s, so there `caps` does not list it.
- `colorspace.set value=<token>`: only a token of `options`, answered with the read-back; refused `value` (not a token),
  `busy` (another module steers, see `colorspace.auto`) or the menu's / the family's own reason (`rules_not_boost`, `rules_ai_mode`, `rules_office`, ...), `vendor`. Nothing
  is held: the vendor stores a colour space per input, picture mode and HDR type, a write is the user's own kind of
  change, the module remembers the value it replaced and gives it back.
- `colorspace.auto value=<token>` (empty or none = clear): the module says which colour space Auto stands for now; the
  signal panel names its Color space row "BT.2020 (Auto)" (and the source's own value in the note when it differs).
  Core keeps it until the module clears it, calls again or goes away (`clientGone`), shows it only while it is a token
  of `options`; a token that is not one is refused `value`. As long as it stands, no other module can write the colour space. No vendor call.
- Event `signal` (`EV_SIGNAL`): the vendor's `GmTvManager` events 0 (signal) and 13 (HDR type) as `TYPE:TEXT`,
  through `SignalPanel.addEventListener` (the callback the app already holds). Event 13 is a trigger only: its
  `Hdrtype` number can be wrong (0 during low latency Dolby Vision).

## How busy the projector is (system, SystemCap, level 19)

`system.load` has the processor (`cpu`, and its busiest `core`), its temperature (`temp_soc`), the memory and the swap in MB, what stood still for want of memory
(`mem_wait`) or for the storage (`disk_wait`), whether the memory is short (`mem_low`), and the network (`net_down`, `net_up`). `system.apps` has who takes the most of
the processor and of the memory, three of each, by the name that Lumen Home shows. `""` in the list of the processor is Android and the vendor together. The list of the memory has only
apps: Android lists what it has started itself, and not the services that run beside it, so a number for the system would be far too small. A number that this projector does not tell is not in the
answer. A share is one of the time since the look before, so the first look after a pause of 15 s has none.

`mem_low` is true when Android itself says so, or when something waits for memory as long as lmkd lets it before it begins to close apps. That limit is the one of the projector:
`ro.lmk.psi_partial_stall_ms`, or without it the default of lmkd, 70 ms of a second and 200 ms on a projector with `ro.config.low_ram`.

There is one look for all who ask, the sensor card too (`SystemLoad` of lumen-sensors), at most one a second, and none while nobody asks. It costs six short files of the kernel and
one question to Android. `system.apps` takes one more file at most every 5 s, for which the kernel adds up the time of all threads, and every 30 s the list of processes,
earlier when a page of a browser has started: only that list knows whose page it is. When Android does not answer in time, the sizes of the last list stay.

| what | where | needs |
|---|---|---|
| processor | `/proc/stat` | readable for everybody. The policy of Android 14 gives `proc_stat` to no app |
| memory, swap | `/proc/meminfo` | the policy gives `proc_meminfo` to every app |
| waiting for memory and storage | `/proc/pressure/memory`, `/proc/pressure/io` | a kernel with `CONFIG_PSI`: those of the Z9X, the Z9X HB, the Play 6 and the MT9681 models have it. Readable for everybody. The policy gives them to no app |
| temperature | `/sys/class/thermal/thermal_zone0/temp` | readable for everybody. The policy gives `sysfs_thermal` to no app |
| network | `/proc/net/dev` | readable for everybody. The policy gives it to `platform_app`, the domain of most projector apps, and not to `system_app`, that of the MT9681 models |
| memory is short | `ActivityManager.getMemoryInfo`, `ro.lmk.psi_partial_stall_ms`, `isLowRamDevice` | nothing. The policy lets every domain of Android's own apps read the property |
| processor of each app | `/proc/uid_cputime/show_uid_stat` | a kernel with `CONFIG_UID_SYS_STATS`: the same ones have it. Readable for everybody. The policy gives it to no app |
| memory of each app | `dumpsys activity oom` (`ServiceDump` of lumen-system) | `DUMP` and `PACKAGE_USAGE_STATS`, which the projector app of every family has |

Where the policy gives a file to no app, Core reads it only because every projector boots permissive (`androidboot.selinux=permissive` of its boot loader), as the sensor card does. On
an enforcing boot the memory and the memory of the apps stay, and the network outside of the MT9681 models. The rest is absent.

Two things are left out on purpose. The processes of other apps in `/proc` are hidden from every app (`hidepid`), also on a permissive boot. And `getProcessMemoryInfo` would measure an app anew, which goes through all of its memory and holds it up meanwhile, and that app can be the
player: `mem_sizes` are the sizes that Android has measured for itself, of the app in front about once a minute, of the others every ten to twenty minutes.

## Modules that run (ModuleRuns, ModuleService)

A module declares its own rows in `assets/lumen_module/rows.tsv` (`ModuleRows` of lumen-module-api has the grammar).
Where a row stands is the module's `assets/lumen_module/places.tsv` (`beside ID ANCHOR...`): Core reads it with the rows
(ModuleScan, ModuleRows.parse(rows, places)) and registers each group of rows at its place (ModuleMenuPlan.byPlace,
MenuController.addExtension with the anchors); no protocol level, an older Core never opens the file. A drawable `row_ID`
of the module is the icon of the row ID on the quick menu; without one, and on an older Core, it is that of the row's section. A module with a
`run` row and a service for `org.lumen.module.action.RUN` guarded by `org.lumen.permission.MODULE_HOST` is bound by Core
(`ModuleRuns`, every family) while that row is on and Android is awake: the module's process lives exactly that long, at
the projector app's priority, without a notification. Core keeps the row's value; the family only hands over its light
(`LumenCore.light`, `LumenCore.lightThread` for the sleep, wake and app start restore on its HAL thread) and its source
switch (`LumenCore.sourceChange`). `ModuleService` (lumen-module-api) opens the session and calls the one method that a module has to write,
`begin`. There it makes its rule and says what is to become of it: `work` (a loop on a thread of its own), `onEvent` (what hears Core's events),
`hud` (its fields on the Picture HUD) and `onEnd` (what cleans up). Everything ends with the unbind. `ModuleLink` is the module's line to Core:
nothing goes to Core after the session has ended, and it runs the same against Core itself in host tests. `CorePort` has what every module asks for
itself (`row`, `note`, `setting`) and reads an answer by its types (`ok`, `done`, `i`, `b`, `s`, `texts`, `numbers`, `has`, `limit`); Core reads the
arguments of a call with the same. `RowNote` is the line under a row that is said again until Core has taken it, and never after the end. A screen of a module asks
Core with `CoreClient.ask` beside the main thread, and `ModuleScreen` is a plain one in the look of the device.

| module | algorithm in the module | from Core |
|---|---|---|
| `black-frame` (Turn off light on black frames) | BlackFrame + BlackFrameRun + Choice (its rows for sensitivity and speed) | frames.info/lit/close, light.off/on, light.state/user/dim/back (the fade), rows.value, events feature/source/light_back, hud.info/put |
| `dynamic-light` (Dynamic laser) | DynamicLight + DynamicLightRun + Status (why it does nothing now) | frames.info/stats/close, light.user/dim/back/state, rows.value, dble.off owner=1/back (held only while the rule acts, renewed every second), caps, signal.info and stereo.info (what a pause is), settings.put/remove (the line under its row), events feature/source, hud.info/put |
| `clipguard` (ClipGuard, GPL-3.0, FenceMan) | his DBLE model (High/Low by dble_level, the near-white light), his HTPC scene rules (gate, hold at cuts) | session, frames.level/stats (after, seq, peak, white, area), dble.off/back (dble_ms, dble_level, busy), signal.info every second |
| `modes3d` (3D, a projector whose stock menu hides 3D) | Modes3d + Lumen3dService | rows.value/set, stereo.info/set/back, events feature/stereo |
| `auto3d` (Auto 3D, every model with 3D) | Auto3d + Driver + CoreReads | signal.info, stereo.info/set/back/receiver, caps |
| `dv-input` (Dolby Vision on this input) | DvInputs + DvBlackRow | hdmi_dv.info/set, dv_black.info/set, rows.value/set, settings, events feature/source |
| `auto-colorspace` (Auto colour space) | AutoColorSpace + Driver + Memory (the user's value of each slot) | colorspace.info/set/auto/label, rows.value/set, settings.get/put (the memory), settings.put/remove (the line under its row), events signal/source/picture_mode/feature |
| `lumen-hdr` (Lumen HDR) | KmodLoader (the curve is a kernel module) + HgigPause (it stands aside for HGiG) | kmod.info/load/param/unload, signal.info want=`hgig` every four seconds while HDR10 plays or the pause lasts, rows.value, settings.put/remove (the line under its row) |
| `picture-hud` (Picture HUD) | HudLine + HudLoop | hud.line, signal.info every second, frames.feed (stats) where the family has it |
| `soundinfo` (Sound info) | Analyzer (MKV, TrueHD, E-AC-3, DTS, PCM, OAMD) + SoundInfo + Card | overlay.show/hide (one card: title, lines, room image, bars) |
| `system-monitor` (System monitor, every model) | Monitor (the pace, and nothing while nobody sees the card) + Shortage (what is short) + Past (the last five minutes) + MonitorCard | system.load at the pace of its row, system.apps every five seconds for the full look, overlay.show, rows.value, events feature |

Parity: the tests of `black-frame` and `dynamic-light` drive the rule on one scripted scene twice (the projector
app's old wiring and the module on Core) and require equal family light calls after every step (golden traces).

## What future add-ons get without a system update

A gap in the last column is a Store update of Core plus the module, no
image, unless it needs one of the image parts listed under "Transport, trust, versions".

| candidate | covered by | gap (needs a Core update first) |
|---|---|---|
| Same contrast and DBLE everywhere | `read`/`set` of the picture rows, `events` feature + picture_mode, `dble` | vendor-made mode changes are not events (only menu writes) |
| 3D options (DBLE, rainbow, original fps off in 3D) | `set` of the rows, `signal.info`, `dble` | no 3D on/off event yet |
| One picture setting on all inputs, copy, undo | `read`/`set`, events source + feature | |
| Lower brightness at F5.5/F7 | `light` with the floor | the per-aperture laser cap (UnitLaserTables) is not a Core limit yet |
| Free picture mode / original fps in game | `set`, `signal.info` game/ALLM | |
| Signal panel, pin, refresh | `signal.info` | the panel UI itself stays in the image |
| Sensors, diagnostics | `sensors.read`, `info` | |
| Remote keys, voice key | | no key hook capability yet (the hook stays in the image) |
| Network API | `info`/`features`/`read`/`set`/`run`/`open` (the network API's own engine) | |
| Dynamic laser, Turn off light on black frames, ClipGuard | done (modules above, their own rows) | |
