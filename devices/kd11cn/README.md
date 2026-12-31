# JMGO KD11CN (N5S Ultra Max)

The first projector of another vendor: vendor `vendors/jmgo`, line `vendors/jmgo/lines/n5s`, which it shares with the
[KD21CN](../kd21cn/README.md), and what only this model has as data here. LUMEN OS LIVE ONLY: betas for a start from memory (`decision` in its `model.toml` is `LIVE_ONLY`), no install, no OTA, no
update channel. Restarting the projector goes back to JMGO.

## Stock facts (dump of a unit on 1.1.52.6, Android 14 userdebug, slot a)

- MT9681 (`ro.jmgo.platform`), `ro.board.platform` mt5877, `ro.boot.hardware` mt9952, VNDK 34, arm64 + arm32
  (zygote64_32), kernel 5.15, `ro.dalvik.vm.enable_uffd_gc=false`, SELinux permissive (bootloader command line).
- Dynamic partitions with virtual A/B (compression, userspace snapshots); super holds system_a, vendor_a,
  product_a, system_ext_a (erofs) and the -cow leftovers of a merged update. /data f2fs with file and metadata
  encryption, checkpoint=fs. The fstab's system line: `avb=vbmeta_system,avb_keys=/avb/q-gsi...`; the ramdisk has no
  /avb keys, so a Lumen OS Live image needs an unlocked bootloader (orange): the tester's unit is unlocked.
- Vendor HALs: 49 of the 50 HALs of the XGIMI X50 Ultra (G0111) vendor are the same; JMGO has no XGIMI gmpf and adds
  `vendor.hardware.jmgohwmanager@1.0` (HIDL), the MediaTek TV API (mtktvapi, mtktvapicustom), networkproxy, cmpb and
  sensors.
- The projector features of stock (autofocus, keystone, light, eye protection, HDMI input MtkTvInput, the
  jmgomiddle system API) live in system_ext apps, which a Lumen OS Live start does not mount (the base's
  skip_mount.cfg): this image has only what Lumen drives itself, see [the menu](#the-menu).

## What the image is

The shared MT9681 recipe (`image-plan/layer/recipes/x50.tsv`) without the flags `xgimi` and `ota`: the base `arm64` with its platform set on this model's key and its own apps, the shared image parts
(boot animation, first start settings, the blobs reader)
and the rows of its line (`image-plan/layer/parts/jmgo_n5s.tsv`, `vendors/jmgo/lines/n5s/image/verify.tsv`): the codec and audio files read
read-only from the stock slot (`vendors/jmgo/lines/n5s/image/n5s_blobs_allow.txt`), the stock key layouts without JMGO's own key
labels (`vendors/jmgo/lines/n5s/image/keylayout`, made by `tools/kt/kt key-layouts`) and the settings of its Bluetooth
remotes (`vendors/jmgo/lines/n5s/image/idc`: only the power key wakes the projector). The layouts of XGIMI's remotes are not in this image.

## Display (Lumen OS Live beta 2 boot loop, fixed in beta 3)

- The stock `/vendor/bin/hw/mtkhwcomposer` (composer3, user system, as on the XGIMI MT9681) links its own
  `/vendor/lib64/android.hardware.graphics.composer3-V3-ndk.so`, interface hash 081ac8b3...: the V3 of Android 14 QPR1,
  without getDisplayConfigurations. The XGIMI MT9681 firmware on the same UQ1A base links composer3-V2. The Lumen
  SurfaceFlinger (AP2A) asks a version 3 HAL for its modes with getDisplayConfigurations while vrr_config is on:
  NOT_ENOUGH_DATA, an empty mode list, 'Missing HWC primary display', a restart loop with the vendor's purple GOP
  fill on screen. The model takes `platform/image/composer3_prefreeze_prop.txt` (`word.VPROPF`):
  `debug.sf.enable_vrr_config=false`, the legacy getDisplayConfigs path of the stock SurfaceFlinger.
- Not the cause (the stock boot logs them too): the EACCES of `/vendor/project_id/project_id.ini` (0640 root, read by
  HALs running as system) and the `_bDispInited` loop; the vendor services that start on `sys.boot_completed`
  (mtkimgdisp, mtkimghwdec, jmgo_cgroup, skylark) were missing only because the boot never completed.
- Laser dark in beta 3 (Home drawn, SurfaceFlinger 1920x1080@60): the stock vendor build.prop sets
  `vendor.display-size=3840x2160` (:196, the HWC builds its one mode from it, HWComposerOSD::init; stock relation:
  display-size = the OSD region of the panel ini) and `ro.surface_flinger.max_graphics_*` 1920x1080 (:194-195); the
  UI size rc of every 64 bit image (`platform/image/ui_size.rc`, 'on fs') sets 1920x1080 and the base
  product build.prop 3840x2160. Confirmed on the tester's unit (2026-12-07): in beta 3 `setprop vendor.display-size
  3840x2160` and a restart of vendor.hwcomposer-3 and the framework turned the light on with a picture. Since then the
  model takes `platform/image/vendor_display_size.rc` (the vendor's own
  display-size back at 'post-fs', before the vendor starts its display services) and the stock graphics cap in its
  prop files. The tester's node reads (2026-12-07): every `/sys/class/jmgo_dlp` value equal on stock (light on) and
  Lumen beta 3 except enable and lsr_enable (stock 0, Lumen 1) and vendor.display-size. The stock middleware app
  (com.jmgo.hippo, absent in Lumen) writes neither at boot: its display policy starts with the DLP counted as on
  (BaseDisplayPolicy enableRefCount = 1) and writes enable (HAL id 205) and lsr_enable (215) only on sleep, wake,
  picture off and mode changes; the HAL module writes the value as given (libjmgohw_m_generic write_node). So
  the fix writes no DLP node either.

## Features of stock (1.1.52.6) and the JMGO layer

Read from the stock dump (hippo, services.jar and the system_ext apps). The Lumen side is
`vendors/jmgo/modules/jmgo-shark` (the HAL bridge and the stock sequences) with the data of
`vendors/jmgo/hal-tables/shark`; no XGIMI code and no XGIMI feature (XGIMI menu rows and the like) is used for JMGO.

- The brain of every projector feature is the system app hippo (`com.jmgo.hippo`, system_ext, uid system, 32 bit):
  its policies (light, focus, keystone, fan, 3D, ToF, eye protection, sleep) call the vendor HAL
  `vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager/default` with `putInt(0, id, "", value)` and friends (ids from
  hippo's `SharkClient`: 201 light currents, 202 flip, 204 freeze, 205 DLP light, 208 actuator, 214 DLP sleep, 215 laser, 220 focus motor, 210 keystone,
  217-219 and 427 warp, 209 3D, 230/231 fan). JMGO's framework (`services.jar` `JmgoPowerManager`, `JmgoKeyManager`,
  `com.jmgo.middleware.jar` on the boot class path) calls hippo for sleep and wake (`set(673, 1/0)`) and special keys;
  the camera apps (autofocus `com.jmgo.tofautofocus`, keystone and screen fit `com.jmgo.autokeystone`, alignment,
  eye protection, gimbal `com.jmgo.ptz`) call hippo too. None of them can run on a Lumen system: they are
  `android.uid.system` apps on JMGO's platform key and need JMGO's framework.
- The model's stock settings: hippo `assets/KD11CN/hippo_configs.xml` (TYPE_DLP84XX, KEYSTONE_COMPATIBLE_ID 520,
  FOCUS_MANUAL_STEP 16, PROTECT_EYE_SWITCH_PROJECTOR false) and the menu lists of `image/kd11cn_model_prop.txt`
  (`jmgo.option.dashboard`, `jmgo.option.projection`, `jmgo.option.projectionS`, `jmgo.range.keystone`,
  `vendor.jmgo.motor_ptz=1`, `vendor.jmgo.optical_zoom=true`).
- Sleep and wake: the DLP light goes off BEFORE Android sleeps (light 205 = 0 checked, actuator 208 = 0) and comes back
  1000 ms after the wake (208 = 1, 205 = 1); nothing is written at boot (`jmgo-shark` `DlpPower`). Lumen's wake has a 205 = 0 before
  them, because the driver lights the lasers at every resume of the kernel and starts the light engine only inside the next write of 205:
  [the light and a sleep](../kd21cn/README.md#the-light-and-a-sleep), measured on the sister. The driver of this model's stock 1.1.31.25 has the same code and its
  board the same `init_flags`, and nobody has looked at a sleep on a unit of it. Until 1.0.10-beta5
  Lumen sent the actuator as 470, which is the number of an LCoS unit (`DisplayClient`, displayDevice 1; the log of the
  tester's unit says 0). No sleep of this stock becomes a power off: its `PowerManagerService` has neither the setup check
  nor the count of sleeps of XGIMI's, so Lumen's `SleepRule` counts nothing here.
- Remote: JMGO's remotes send labels of JMGO's framework, which Android refuses. `vendors/jmgo/keylayout_map.tsv` puts
  the keys whose stock action Lumen has under a label Lumen knows (`vendors/jmgo/keylayout_map.tsv`): the power key of a
  remote `JMGO_STATUS` is STB_POWER, which opens Lumen's power menu as the stock opens its own, the power key of the
  projector `JMGO_POWER` stays Android's POWER (sleep), the quick menu key `FAST_MENU` is SETTINGS (the quick menu of
  Lumen on a short press, Android's settings when held, as the stock), and the microphone key `MIC_KEY` is SEARCH, which every
  Lumen remote has for the voice. Dropped: the focus keys `FOUCS_POSITIVE` /
  `FOUCS_REVERSE` (no manual focus yet, below), `CUSTOM_KEY`, `LUNA_SLEEP`, `NEW_LUNA`, `ONEKEY_THREED`,
  `PTZ`, `HOT_KEY_*` (JMGO's own apps).
- Pairing the remote: hippo (`RemoteControlRepo`, `RemoteControlService`) scans for the names of `jmgo.value.btRemoteName`, "RemoteControl" and "JMGO Controller",
  and asks for no flag and no appearance. Whoever has exactly this name is bonded, and if there is an old bond of it whose HID link is neither up nor coming up, that goes
  first. So a remote that was paired with the stock between two starts of Lumen pairs again. The user holds **Settings and Menu** for it (`JmGOGuide`
  `initEighteenBluetoothView` for `persist.sys.focustype=10`), not Back and Home as on a remote of XGIMI: `ro.lumen.remote.pair` in `n5s_prop.txt` says it
  to the first setup and to the reminder.
- Where the stock pairs in another way than Lumen: it drops an advertisement whose path loss (the power it names, or 0, less the RSSI) is over `jmgo.remotecontrol.rssi`, 80 on both models,
  and over 50 for a new remote while another one is bonded. Lumen has no such limit, so it also pairs one from the next room. The scan of the stock also lets the service
  `ed7d9a2d-c741-473c-bdfc-d53ce0ed5ae3` through, and takes the name that Android remembers for it; Lumen does not look for it. And Lumen takes an old bond away only after 6 seconds,
  because nobody has recorded what a JMGO remote advertises, neither with its keys held nor when it only wakes.
- Keys in standby (`JmgoKeyManager` in the `services.jar` of the KD21CN 1.1.31.18, power states 2 and 3): Home, the volume, the power keys (26, 704, 707) and 402 to 408 pass, in state 2 also
  400, 401 and 609, and Back while `jmgo.dlp.enable` is 1. The rest is dropped. It wakes the projector itself for 26 and 707 alone. What Android then does with Home and the volume nobody
  has read or tried. Under Lumen only the power key wakes.
- The microphone of the remote: the vendor has an audio module for it, `jmgo` in its `audio_policy_configuration.xml`
  (`audio.jmgo.default.so`), with one input, `ble_audio`, the back microphone at 16 kHz. It reads the reports of the remote from
  hidraw and tells the remote to start and to stop. In the stock hippo (`RemoteControlService`) says to Android that this input
  is there while a remote is connected, with the maker of the remote in the address (`vendor=cy`), and its assistant records with
  the source for speech. Lumen does the same (`JmgoRemoteMic` of `vendors/jmgo/hal/jmgo-hidl`) and tells Android to prefer this
  input for speech. The four microphones of the projector itself are an ALSA card that the stock reads past Android; Lumen
  does not listen to them. Untried on a unit.
- The picture settings are no calls of that HAL. hippo keeps them in the TV service of the chip,
  `vendor.mediatek.api.mtktvapi` `IMtkTvApi/default` (AIDL, version 1, vendor service as the system user, in the public
  libraries of the vendor), by a name and a number for each: `libtv_setting_api_impl.so` sends them through
  `vendor.mediatek.api.mtktvapi-aidl-client.so`. The picture mode is one of these settings on this chip, too. The service
  asks nobody who calls, and the policy of the vendor lets the apps of the platform find it. It runs under Lumen as well:
  the log of the beta 4 says `dtv_svc rpc server confirmed ready`. The Lumen side is `vendors/jmgo/modules/jmgo-tv`
  with the data of `vendors/jmgo/hal-tables/tvapi`. The settings of the unit of the dump agree with it: hippo has picture mode 13
  there, the service 9, contrast 50, sharpness 8.
- Sound: the modes are curves of the amplifier (call 262 of the vendor's HAL) with a file for DTS Virtual:X that goes over a
  third service, `vendor.mediatek.tv.mtktvfactory`. The way to ARC is a function of JMGO's own Android
  (`setForceUseForMedia`), which Lumen does not have.
- Fan and temperature: hippo drives the fans and lowers the light when the lasers get hot. Lumen has [a guard of its own](#the-guard-over-the-heat) for it.
- What the fan does without hippo: the kernel's own driver `jmgo,fan_soc` starts both fans at `def-duty` of the device tree
  as soon as it is there (its probe sets the pulse of every channel to that part of the period, 30 % if the tree says none). The board of both models says 50 and 50
  (entry 182 of the `dtbo` of the KD11CN 1.1.52.6, entry 94 of that of the KD21CN 1.1.31.18, each in `ro.boot.dtbo_idx` of its unit). So they turn all the time, and faster than the stock's rule
  lets them in the normal light modes, where they go from 20 / 25 to 35 / 40 (`FAN_PID_CONTROL_CONFIG`, `FAN_CURVE`). A stock at 42 degrees had 20 / 25 (log of 1.1.52.6). Seen on a KD21CN on 31.12.2026:
  about 1450 turns a minute each under Lumen, also after a sleep, and 604 and 777 in its stock at the same light.
- The one projector app on this model: `vendors/jmgo/lines/n5s/app/LumenProjector.layers` (what the app of every maker has,
  `apps/LumenProjector` with ten of its parts, the JMGO HIDL family `vendors/jmgo/hal/jmgo-hidl`, `jmgo-shark`, `jmgo-tv`; manifest
  `LumenProjector.manifest.diff` beside it: sharedUserId system as stock's hippo). It has the menu, the keys, the power menu with
  the sleep timer, the screensaver, the pairing of the remote, the voice and the DLP light of sleep and wake (`DlpLight`: light off at screen off under
  a wake lock, the lasers kept off while the display is off, the light engine started 1000 ms after screen on and lit when it is there; a wake whose
  kernel flag reads 0 goes back to sleep, as by the stock's `JmgoPowerManager`; an alarm that ends a real sleep has a 1, and the projector comes on).
  The image carries it in `/system/priv-app/LumenProjector` (`apps` in `n5s.toml`).

## The guard over the heat

hippo is the guard in the stock, and it does not run under Lumen. `HeatGuard` of `jmgo-shark` does its work for both models, in the projector app, as long as the display is on. The numbers are data with their
source: `vendors/jmgo/lines/n5s/hal/heat_guard.tsv` for the line, `hal/dmd.tsv` for the DMD, `hal/heat.tsv` for the thermistors.

What the stock does, read in hippo of 1.1.31.16, 1.1.31.18 and 1.1.52.6. The numbers are the same for KD11CN and KD21CN in all three, but where it says so:

| | the stock | Lumen |
| --- | --- | --- |
| how often | the fans every 2 seconds (`BaseFanPolicy.TemperaturePIDControl`), the limits every 10, and every 5 while something is wrong (`JmGOSystemCheckThread`) | the same. The fans every 2 seconds only from 54.5 degrees on, before that with the limits |
| the hottest of the four lasers, up to 54.5 degrees | a PID keeps it at 48 (KD21CN 43) and gives the fans 20 / 25 to 35 / 40 % | both fans at 50 %, as the kernel starts them. Never slower |
| from 54.5, 55.5, 56.5, 57.5 degrees | 45 / 50, 55 / 60, 70 / 75, 95 / 100 % (`FAN_CONFIG`, `FAN_CURVE`), one step slower when it is about a degree cooler. Sent every 2 seconds, changed or not | the same, but not under 50 |
| 58 degrees | the light goes down by 30 of 100 at each look, and that becomes the setting of the user. Nothing at 30 and less. It never comes back by itself | down by three of the ten levels at each look, to level 1 at the lowest. The wish of the user stays what it was. The higher levels are open again below 54.5 degrees, and the light goes up when he chooses it |
| 58.5 degrees | three looks in a row, nine in the first three minutes: a warning that counts 12 seconds, then the projector turns off. The next start says why, but not for a fan (`AlarmUIController`). Only a look that has read every temperature and found none too high takes the warning or the count back | the same, after one more look. The light goes off first, and stays off whatever it reads (`DlpPower.end`). The window, the power off and the word at the next start are those of every projector (`HeatEnd`): BACK does not close the window, and the next start says it for a fan too |
| the DMD | the end at 55 degrees by its thermistor. On a KD11CN whose light engine is 6.0.0 or later the light engine says it itself, less light at 73 and the end at 75 (71 and no step before it in 1.1.31.18, nothing of it in 1.1.31.16) | the same |
| the lens | is only shown | the same |
| a fan that stands still while it should turn, or fans that do not say whether they turn | as 58.5 degrees, with a warning and a count of its own (`FAN_ERROR`) | the same. After three looks the light goes back to the one of the start, too |
| fans that do not take their speed | is not looked at | no level above the one of the start, and after three looks the light goes back there. They turn, so it does not end |
| a thermistor that says less than -10 degrees | as 58.5 degrees (`NTC_ERROR`) | no level above the one of the start from that look on. After three looks the light itself goes back there, **and without a temperature it stays there**: with a stock that stood at level 10 that is level 10. Where the light cannot be read or does not go down it ends, as in the stock |
| no laser with a temperature at all | the fans go to 20 / 25 %, the slowest of the PID, until it ends | the fans at 70 / 75 %, the middle of their table. That is a choice of Lumen, no number of the stock |
| a vendor service that does not answer | every thermistor reads -273 and the fans say nothing, so it ends | the same |
| the iris at f/5.99 or narrower | the light no higher than 44 of 100 (`aperture_birghtness_limit`) | no higher than level 5, which is 44, until the iris is known to be open, see below |
| the level "auto" | the light sensor chooses the level (`AutoAdjustBrightnessPolicy`). At 58 degrees it is left for a fixed one | not offered |
| the performance mode | more current (mode 16), both fans at 95 / 100 %, an hour at the most (`FAN_PID_CONTROL_CONFIG`, third row; `DlpDisplayPolicy`, message 112). The stock keeps it for the next start | not offered. A light that has more than level 10 for a laser, because the stock was left in this mode, goes down to level 10 at the first look |
| "Turn off screen" | the fans stop, and turn at 20 / 25 % when the processor has 80 degrees (`FAN_CONFIG_SLEEP`). The limits go on | nothing changes: 50 % and more by the lasers, and the same limits |
| a sleep | the fans to 35 / 40 % right before it, and no more looks | the fans to 50 %, and no more looks. What the kernel does with them then is its own business |
| after a start | the stored level at once, the first look 10 seconds later | the first look at once. Then the level that the user chose in Lumen, once for each start: one that is no brighter than the light of the start right away, a brighter one when every sensor answers and nothing is hot |
| when the app hangs | the looks and the fans have threads of their own, the warning and the end need the main thread | the looks, the fans, the light and its end run on the thread of the light engine, the window on the main thread. Android's power off too, and after 10 seconds without it on a thread of its own |

The brighter sisters (hardware 4 and 5) begin half a degree later in their stock. Lumen has the lower numbers for them, too.

The levels above the light of the start are open only behind a look at which all four lasers and the DMD said a temperature, the fans took their speed and both turned. Without that everything is as it was before there was
a guard: the light of the start is the most.

**The iris.** The stock keeps its position in its own settings (`motor_position_aperture_dual_motor`), which Lumen cannot see, and nothing of Lumen moves it. It is two motors that go together (`MOTOR_CURVE_CONFIG`). The second
one has an optocoupler at its open end, GPIO 1023, which hippo expects at 1 for f/2.0 (`SingleOptMotorDevice`); the next stop is 28 steps away, and the optocoupler ends at 8. The device tree exports the pin
(`jmgo_gpio_export gpios = 25 19 1023`, KD21CN 1.1.31.18). So 1 is an open iris, and 0 or no answer may be a closed one. **Nobody has read the pin on a projector yet.**

What the user hears is in `strings_heat.xml`, and the warning with its seconds in `strings_heat_end.xml` of the part `heat-end`: a note when the light goes down, and the reason on the page of the brightness and behind a press past the end of its slider, with heat, temperature,
fans and iris each by its name. The log has the tags `LumenJmgoGuard` (what was wrong, and how many looks in a row for each fault: `HOT`, `UNREAD`, `FAN`), `LumenJmgoLevel` (each level that was written) and `LumenJmgoShark` (each speed that the fans got).

## The menu

`vendors/jmgo/lines/n5s/n5s.menu.json` has every row of Lumen's menu: those that work here, and for each other one the reason, with the class or the
property of the stock that says it. What goes to the hardware, all of it untried on a unit:

| row | stock | Lumen |
|---|---|---|
| Brightness | `LightCfg70`, ten levels, hippo `set(512)` -> `BaseDisplayPolicy.setBrightness`: the currents of the lasers as one text, call 201, in steps of 20 % | `DlpBrightness` with the table `hal/light.tsv`. All ten levels behind [the guard over the heat](#the-guard-over-the-heat), fewer with the reason while it holds them |
| Projection, Rear projection | `ProjectionModelCfg`, hippo `set(108)` -> `DlpDevicePolicy.setProjectionModelImpl`: freeze 204, flip 202, loudspeakers 261, freeze off | `DlpFlip`. The choice Auto follows the position sensor in the stock and is not offered |
| Picture mode | hippo `set(14)` -> `JmGOTvSettingService.setPictureMode`: the mode, the text of a computer in Office, 100 ms later the motion compensation, which is one for all modes in the stock | `TvPicture.mode` with the table `hal/picture_modes.tsv` of the line. Without performance and vivid-bright, which come with more current for the lasers. While Dolby Vision plays only its bright and its dark mode, as the stock |
| Brightness, contrast, saturation, sharpness, colour temperature, motion compensation, colour space, the seven colours, gamma, HDR, local, dynamic and AI contrast, noise reduction, super resolution | one setting of the TV service each (`vendors/jmgo/hal-tables/tvapi/keys.tsv`), which it keeps for every picture mode by itself | `TvPicture.set`, read back. Office has no sharpness, noise reduction, local and dynamic contrast and motion compensation, as the stock. Super resolution is a switch: the stock hides two of its strengths (`AisrCfg`) |
| Reset of the picture mode | hippo `set(1283)`: the settings of this mode, the screen of Dolby Vision, then the mode once more | `TvPicture.reset`, asked before |
| Dolby Vision settings | `ScreenSizeCfg`, `ScreenGainCfg`: size and gain of the screen, always both | `TvPicture.screen`, there while Dolby Vision plays |
| Turn off screen | the stock's power menu, `shut_light` -> hippo `set(120, 1)` -> `DlpDevicePolicy.setDlpPowerImpl`: light 205, actuator 208 | `DlpPower.dark` and `relight` |
| Volume | MediaTek's policy manager `libaudiopolicymanagercustom.so` sends the index of the music to the audio HAL (`spk_volume`, `headphone_volume`, `bluetooth_volume`, `usb_volume`) and leaves Android at 0 dB. In the log of the beta 4 the stock of the same unit does it at its start, `mi_device_set: set volume: device speaker, volume index 16`, and Lumen in none of 98 starts of its audio server: the HAL stayed at full | `StockVolume` of [lumen-chip-volume](../../apps/core/lumen-chip-volume/README.md) with the table `audio/chip_volume.tsv` of the line |
| Equalizer of the speaker | none for the user. The vendor has Android's own effect for it, `dynamics_processing` in its `audio_effects.xml` | `JmgoPeq`: the shared equalizer over that effect, on the mix of all apps, lowered first by what the curve lifts, so nothing is louder than without it. Away while the sound goes to Bluetooth, and with a flat curve. No row on a unit whose sound service does not list the effect |
| Sensor card, Diagnostics | `TemperaturePolicy`: the voltages of the thermistors at the lasers, at the lens and at the DMD, call 530 | `DlpHeat` with the table `hal/heat.tsv` of the line: the hottest laser on the card, all of them in the diagnostics, with the fans, the light engine and the pin of the iris |

Off for want of a proven limit or call, in short:

- Focus, zoom, lens shift, the motorised stand, the iris: motors whose end stops are magnet sensors (TMR) and the unit's
  factory calibration in JMGO's private storage. A move without them can drive the lens into its end.
- Keystone: the warp tables of the calls 217 to 219 and 427 come out of the closed `libkeystone_impl`.
- White balance: the stock writes the gains that the factory measured for each colour temperature at every start, and
  Lumen writes none. Whether the picture is warmer or colder for it has to be seen on a unit.
- 3D: the stock switches the light off, changes the resolution and the light engine and lights again, with up to five tries. A try that
  fails leaves the projector dark, so nobody starts it before one unit has shown each step.
- HDMI: the picture of an input comes from the stock app MtkTvInput over the same TV service and the TV input HAL, and no app
  of Lumen has that session for this chip.
- Sound modes and ARC: see above, neither is a setting of the TV service.
- Eye protection: hippo `JmGOTofService` lowers the light to level 1 and shows a warning when somebody is nearer than
  900 mm. Lumen has none on this projector and says so in the catalog; the row stays off until its guard is as good.
