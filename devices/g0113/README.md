# XGIMI Z6X 5th Gen Highlight (G0113): Lumen OS Live only, a model of the HB line

The stock calls it "Z6X 第五代 高亮版", Z6X of the 5th generation, the bright version: product `Product_falcon`, `ro.product.device` goat_elegant, MT9660 (`ro.board.platform` mt5873), 32-bit userspace, Android 13
vendor, stock v1.1.1, 1.5 GB RAM. Its nearest sister is the Z6X Pro Flagship ([G0147](../g0147/README.md)).

**Nobody has started Lumen OS on it.** Its image can be made and checked. There is no beta and no list of Lumen OS Live has it, before the owner of the project says so. Together with `starts` and `candidates` in `[release]` come its row in `tools/release/wave.tsv`,
a family of its own and a note for its first beta in `changes/notes.toml`, and the file in `changes`. Before that row they would do harm: the next wave of the other models would put them away as told.

## Sources
One full dump of one unit on v1.1.1, read only: the partitions, whose hashes and hash trees match its vbmeta, `getprop`, `dmesg` and the mounts. The facts stand in `stock.tsv` (the hardware) and `stock/v1.1.1.tsv` (this firmware),
one line each with the file that it was read from. `./gradlew :image-plan:modelRules` holds the menu and the profile against them.

The number of this stock is lower than that of the G0147 (v3.2.1), and its build is the younger one (November against August 2026). Its interface is the one of the HB v6.17.12.

## The interface to the hardware
| what | read | what Lumen does |
|---|---|---|
| answer for the interface | 715affd0, that of the HB v6.17.12. The G0147 gives 908de964 | a row in `vendors/xgimi/hal-tables/gmpf-aidl/firmwares.tsv`, and the pair v1.1.1 in the guard of the app (`GmpfHash.HB_RULE`). Without the pair the app sends nothing at all: no menu of the hardware, no eye protection |
| numbers of the calls | all 190 calls that the app of the line may send have the same number and the same arguments, and the whole interface is that of the X50 v1.2.64. Found by `kt hal-codes`, and once more by the constants in `com.xgimi.middle.jar` | no call has another number here, so `codes.tsv` and `calls.tsv` stay as they are |

The hash was read from the files. No running G0113 was asked.

## Not as the Z6X Pro Flagship
| what | G0113 v1.1.1 | what Lumen does |
|---|---|---|
| light level | no row for it in the stock settings (`brightness_adjustment`). The vendor has the levels 0 to 10 all the same, one for each picture mode | nobody touches it, see [The light](#the-light) |
| light modes | 9 (Soft) and 24 (D65) for the color temperature. The G0147 has 16 and 17, which have no table of currents here | its own numbers in `hal/picture_modes.tsv`, and no others go out |
| picture modes | value 1 is Standard, and Movie on the G0147. No HDR Vivid. The user modes are made of Standard, Sport and Dynamics | its own rows |
| color space | no such row, and none in the game menu. The vendor has the call and keeps a value for each picture mode | nobody reads or sets it (`COLOR_SPACE` in `hal/model_features.tsv`), and Lumen Core offers it to no module. A value that a module left there could not be changed back in the XGIMI menu |
| game menu | the frame counter. No dark enhancement, no crosshair, no color space, no HDR page | the same items: speed, picture, aspect, frame counter |
| guard over the heat | another class, see [The heat](#the-heat) | nothing: it runs in the vendor's service |
| eye protection | the light goes down to level 2 under the card, 5 on the G0147. The second guard, which lowers the light when something is right in front of the lens, is switched off by XGIMI (`LOW_BRIGHTNESS_ENABLE` 0) | nothing: both are in the vendor's service |
| ends of the focus motor | two opto switches, no Hall sensor | nothing: the vendor stops the motor, and the stock app sends the same four words on both |
| Wi-Fi and Bluetooth | AIC8800D80X2, the module of the G0148. The G0147 has a MediaTek MT7663 | the image has `aic_sleep.rc` already. The USB port that it names (3-1) is unread here; on another port it does nothing |
| remotes | the key layouts 000d:3842 and 1d5a:c081 too, as on the G0148 | `remotes.tsv` |
| kernel | a build of its own, g7c47212136de. Its configuration and its export table are those of the profile k189 byte for byte | a row in `kprofiles.tsv`. `lumen_port_k189.ko` is accepted for it, by the same checks as for the other two builds |
| sound | an analog amplifier, no 3.5 mm jack (`support_wired_headphone` false) | no row for the jack, as on the G0147 |

## As on the Z6X Pro Flagship
- The panel (1920 x 1080 at 60 Hz) and the keystone: `kstAdjust.ini` is the same file. The vendor works out the corners and SurfaceFlinger bends the picture, so the patch `sf` of the base `arm32` is needed, and the corners count in 1920 x 1080.
  [How that works](../g0147/README.md#keystone). On the unit that was read `vendor.mstar.trapezoid.enable` and `vendor.mstar.trapezoidCorrect.type` are 1, and there is no `vendor.mstar.hwc.glcomposite`.
- No zoom motor: the zoom is digital alone. A stand that is moved by hand. No camera, no battery.
- The settings app and the player of the HDMI inputs are the same files, with a tree and a list of its own for this model. The pages for keystone and focus, network, inputs, Bluetooth, sound and general are equal node for node. What both menus say the
  same way stands in `vendors/xgimi/lines/hb/hb-z6x.menu.json`.
- The EDID files, `fstab.mt9660`, super and its groups, the phone remote.

The CEC settings of its `framework-res.apk` have the values of the G0130, though it is another file. The audio policy and the codec library are known to the list of the line (`blobs_allow.txt`).

## The light
`hal/model_features.tsv` has the switch `LIGHT_LEVEL`. While it is off, the client refuses to read and to write the level, whoever asks:

- the menu has no brightness row and no row for the light of the screensaver,
- a screensaver and the end of the sleep timer leave the light as it is,
- Lumen Core offers no 3D. The vendor raises the level for 3D and leaves it there, and nobody could give it back. The stock has no 3D either.

The settings app of the stock also sets the level for other apps that ask its service (`IMuteService.setDlpLumensLevel`). Whether one does on this model is unread: SystemUI and the player of the HDMI inputs do not.

What it takes to switch it on: somebody reads in `libxgimi.so`, or sees on a unit, what `setDlpLumensLevel` does to the level of a picture mode, and the owner wants a row that the stock does not have.

Power saving (`lamp.eco`) is a row of the stock, and the vendor has currents of its own for it (`dlp/current.ini`, `ECOMODE`).

What makes the light, LEDs or lasers, no file says. The primaries of the panel file are not those of the three lasers of the G0147.

## The heat
`TempControlType` is 2, `Msrv_Temperature_Control_V4`. Every other model in this firmware has 1, the PID guard. Both are threads of the vendor's service, which runs under Lumen as under the stock: `temp_ctl_v4` is in the kernel log of the unit.

| question | read |
|---|---|
| its limits | `tempCtrlCfg/tempctrl.xml`, warning and shutdown: system and red 65 and 68 degrees, DMD 58 and 61, green 71 and 74. The warning of the DMD is written `58/` there. The file `tempctrl_pid.json` beside it belongs to the other guard |
| how it says that the projector has to turn off | the words that Lumen knows: type 4 `HightPowernDown` and type 4 `TempException`, a fan as type 0 with `1`. `HightAlarm` (type 3) is a warning alone, and turns nothing off in the stock either |
| how long the stock counts | 15, 30 and 15 seconds, the numbers of `vendors/xgimi/heat_events.tsv`, read in its own SystemUI |
| if nobody turns the projector off | it puts the light out itself after more than 100 rounds of one second, the PID guard after more than 500 |

Unread: what it does in a cold room, and what power saving changes in it.

## Off, and why
- Everything that its tree does not have: fit to the projection area, obstacle avoidance, curtain fit, wall color, senior color, rainbow reduction, dynamic black, color space, Boost, the light level. `menu.json` has each reason.
- VRR and FreeSync in the signal panel, the speeds with a high frame rate, the steps of a zoom motor.
- The stock row that Lumen has no row for: the alignment to a screen by a camera (`camera_curtain_alignment`).
- An install for good and updates. No official package and no recovery file (`XGIMI_GOATELEGANT_WK03C.bin`) is known, so there is no way back from one.

## Not tried, and not known
Nothing here was seen on a projector under Lumen. Beside that:

- Whether other units have an unlocked boot loader. The one that was read says orange, and the GSI keys are not in its ramdisk, so a locked one could not start Lumen OS Live.
- How many HDMI sockets and speakers it has. Its stock counts one HDMI input (`u8HdmiCount` 1), and the table of the ports has three rows, as on the G0147.
- Whether 9 and 24 look as they are called.
- With which light mode it comes. Its picture database has 9 for Standard, Sport, Dynamics and the AI scenes, and 15 for Performance. The settings file that it shares with the G0147 has 17 for every mode. Nobody has read which of the two counts at the first start.
  15 and 17 are not in the list, so the row of the color temperature has no value while the vendor is on one of them.
- The USB port of the Wi-Fi module, the free memory of a unit, and how smooth the menu is with 1.5 GB.

**What a first start asks, in this order:** does a picture come within ten minutes; does the fan turn; does the picture go dark when somebody walks in front of the lens; does the remote connect, also after a restart into Lumen OS Live;
**For developers, Diagnostics**: `Heat callback: registered`, and no line about a refused interface; autofocus and manual focus to both ends; four corners: the frame lies on the edge of the picture, and the menu moves with it; auto keystone, rotation;
the zoom, each way; the picture modes and both color temperatures; power saving; a game over HDMI at top speed; a sleep of ten minutes, after which Wi-Fi and the remote come back.

**Why it is safe to try** is the same as [on the G0147](../g0147/README.md#started-by-its-first-owner-and-what-is-not-proven): it writes into no partition of the stock system, starts once, and ends by itself or with the plug. The corners, the zoom and the
eye protection are in the vendor's own store, which the XGIMI system shares.

## Its own data (devices/g0113)
| file | what |
|---|---|
| `model.toml` | identity, the words of a model that is only started live, no `starts` and no `candidates` |
| `stock.tsv` `stock/v1.1.1.tsv` | the evidence |
| `menu.json` on `vendors/xgimi/lines/hb/hb-z6x.menu.json` | the rows of the falcon tree |
| `hal/picture_modes.tsv` `hal/model_features.tsv` `signal.model.tsv` | its numbers, what its stock has not, two rows of the signal panel less |
| `image/z6x5_prop.txt` `image/z6x5_lumen_prop.txt` | the property blocks of the line with its identity |
| `image/lumen_model_prop_falcon.txt` `image/lumen_model_props.tsv` | the properties of its stock. Among them `ro.xgimi.mem.policy=1P5G`, and four exposure times for the external camera with which the factory menu calibrates the keystone, other ones than on the G0147. They are nothing that the automatic keystone of a user works with |
| `certs` | the public certificates of its own keys |
