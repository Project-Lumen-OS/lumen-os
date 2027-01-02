# XGIMI Z6X Pro Flagship (G0147): Lumen OS Live only, a model of the HB line

Stock `xgimiconfig/G0147/system.ini` BluetoothDeviceName "Z6X Pro" + tri-colour laser + the word for flagship,
product `Product_mengqinpro`, `ro.product.device` goat_elegant, MT9660 (`ro.board.platform` mt5873), 32-bit userspace,
Android 13 vendor, stock v3.2.1. It is a beta that runs as Lumen OS Live from the stock system
only (back to stock at the next restart); no install for good, no updater, no channel.

## Sources
- The official FULL package `MTK9660_AOSP/mengqin-hl/MTK9660_AOSP_GEMINI_3.2.1_20260827-180426/
  XGIMI_GOATELEGANT_XP05A3_FULL_V3.2.1.zip` (1586889682 B, md5 507844baa442b9c612f365fe5bf4c37e, sha256
  f3b278ec486599a602c4ce8d88f99216f1d94cd1797b9539e902d95526c06c99).
- a user report (a G0147 unit on stock v3.2.1): getprop (slot _a, verifiedbootstate orange,
  `persist.xgimi.rc.version` B940D_CY06_CY_V1.0.3), `/proc/meminfo` MemTotal 1406936 kB, MemAvailable 492868 kB on
  stock.
- The facts of both, one line each with the file that it was read from: `stock.tsv` (the hardware) and `stock/v3.2.1.tsv`
  (this firmware). `./gradlew :image-plan:modelRules` holds the menu and the profile against them.

The label XP05A says nothing about what is inside. A Z6X Pro with the code G0107 has it too, and another chip (platform
huanglong, Android 12, one slot). This image is not for it, and Lumen OS Live, which goes by the model code, offers it nothing.

## Not as the HB G0130
| what | G0147 v3.2.1 | what Lumen does |
|---|---|---|
| panel | 1920 x 1080 at 60 Hz (`panel/xgimi_1080p_lvds.ini`) | the image and the app draw 1920 x 1080 on both |
| keystone | the vendor works out the corners, and SurfaceFlinger bends the picture (`KstAdjustDeviceType` 0) as on the Play 6. On the G0130 (type 10) a chip does, and SurfaceFlinger only while the correction or the lens moves | the patch `sf` of the Android base, see [Keystone](#keystone). The four corners count in 1920 x 1080 and not in 3840 x 2160 (`KEYSTONE_4K` off): with the numbers of the G0130 the whole picture would have been a corner far outside |
| zoom | no motor (`ZOOMMotorType` 2, `support_optical_zoom` false) | the row `zoom.digital`: the digital steps alone, in the same session of the vendor, and no call for the lens |
| speed of a game | no `support_hfr`: the stock sends 0 and 3 | the same two. 1 and 2, which ask for a high frame rate, never go out (`GAME_HFR` off) |
| game menu | no VRR, no high frame rate, no frame counter (xhplayer `Product_mengqinpro`) | the same items without them, and no VRR and FreeSync in the signal panel |
| colour space | no Adobe RGB (`picture_gamut_diana`) | the four that its stock has |

## Keystone
The way of a corner, from the files of v3.2.1 (the same as on the Play 6):

1. A move of a corner, the automatic correction, the rotation and the digital zoom all end in the keystone module of the vendor (`libxgimi.so`), which works out four corners.
2. `trapezoidServer` writes them into `vendor.mstar.pos_lt_offset`, `_rt_`, `_rb_` and `_lb_`, as pixels of 1920 x 1080 from each corner to the inside, and counts
   `vendor.mstar.trapezoid.trigger.osd.offset` up. It bends the video plane itself, by the same corners.
3. The HWC sees the counter and asks for a new picture. It bends nothing and leaves every layer of the interface to SurfaceFlinger (`vendor.mstar.trapezoid.enable` is 1).
4. The SurfaceFlinger of the stock system reads the corners and bends what it draws, the interface. Lumen OS replaces it, and `lineage/patches/sf` does the same in ours.
   A video on its own plane is not in that picture, so it is bent once, in step 2.

The patch bends for the type 1 (`vendor.mstar.trapezoidCorrect.type`, four corners), the default of `trapezoidServer` by the text of its log. A G0147 on its stock v3.2.1 says 1, with
`vendor.mstar.trapezoid.enable` 1, no `vendor.mstar.hwc.glcomposite`, and corners in the four offsets (`getprop` in a user report). The vendor also asks for the drawing engine `threaded`
(`debug.renderengine.backend` in its `build.prop`). Android 14 has none of this name and takes Skia, which is where the patch is.
In a log of a unit that works stands `Lumen keystone on: lt ... rt ... rb ... lb ...`.

**The interface moves with the base `arm32` of 29.12.2026, and no projector has tried it yet.** The base before had no patch, so step 4 was missing. The first owner saw both sides of it on 1.0.10-beta1: the interface stayed as it was,
and a picture that is cast (Miracast) was bent. The log of his unit has the steps 1 to 3, in 1920 x 1080: `ManualKst point=120,162,1919,0,0,1079,1919,1079`, `setTrapezoidAllPoints`, `refreshTrapezoidOsd set 127`, and
`Trapezoid Correct trigger to refresh osd offset!` of the HWC. The vendor stores every corner (`kst_data`).

- What is in the store counts from the first start on, also what was set in the XGIMI system or on 1.0.10-beta1. `keystone.restore` puts the full frame into it, in the XGIMI system too.
- `keystone.realtime` and `keystone.on_power` are switches of the vendor, which corrects by itself while they are on and opens its correction screen for it.
- `./gradlew :image-plan:modelRules` holds the rows to the base: on one without the patch they would have to go.

Not proven: the video of HDMI, which was black on his unit; whether the two switches are on there; whether the reset also puts the counted step of the digital zoom back to 0. By the files it stores the full frame.

## Same as the HB G0130 v6.16.24 (why it is a model of the HB line)
| what | G0147 v3.2.1 | consequence |
|---|---|---|
| gmpf AIDL HAL | `xgimi.hardware.gmpf-V1-ndk.so` the same bytes (2d391908...), interface hash 908de964 | the HB code tables, calls and interface hash check apply as they are |
| kernel | 5.15.189-android13-8-g3ee37286e47d, the banner of the k189 row of `vendors/xgimi/image/kprofiles.tsv` byte for byte | the Lumen port hub `lumen_port_k189.ko` loads by its profile |
| vintf, fstab.mt9660, dtb | equal | the Lumen OS Live prerequisites (gsid, /metadata, GSI AVB keys) are the HB ones |
| super and groups | super 3464495104, group_oem_a/b 3460300800; system_a 692813824 | the line budget 2021269504 fits (limit 2035781632) |
| keylayouts (`vendor/usr/keylayout`) | every file equal | the remotes.tsv rows of G0130 name G0147 |
| audio policy, VNDK libstagefright_foundation | d4783b3e (= G0130 v6.16.24), b029d806 | the blob set hb-v61624-a serves the trial run as it is |

## Its own data (devices/g0147)
- `model.toml`: identity, keys (`{keys}/g0147`, generated only where the keys are), `install_flow` live, `ota_engine`
  none (Lumen OS Live only), the Lumen OS Live catalog row; `[image]` = the line
  recipe without the flags ota and install, and with `liveonly`: no
  LumenUpdater, gate, bootctl, OTA props, no LumenDsuInstall and no `ro.lumen.dsu_install`, and the base's
  otacerts.zip (the AOSP test key) removed; `vendors/xgimi/lines/hb/image/verify.tsv` refuses an image without the flag ota that has any
  of them or any ro.lumen.ota.* property, and `./gradlew :image-plan:modelRules` a plan that places one.
- `image/z6xpro_prop.txt`, `image/z6xpro_lumen_prop.txt`: the line's prop blocks with this model's identity
  (`ro.lumen.models=G0147`: the blobs reader of a trial run reads the stock slot only on the codes of the image).
- `image/lumen_model_prop_mengqinpro.txt` + `lumen_model_props.tsv` / `.rc`: the stock model properties of
  `vendor/etc/xgimimodelname/G0147/build.prop` (sha256 97f71f24...). RAM: it sets `ro.xgimi.mem.policy=1P5G`, so the
  vendor's `init.fusion.rc` writes the memory watermark of a 1.5 GB unit (`watermark_scale_factor` 250; the G0130 file
  says 2G, 210). The vendor's lmk and dalvik properties are the G0130 ones byte for byte (vendor/build.prop).
- `hal/picture_modes.tsv`: the mengqinpro picture modes (ai 10, sport 9, dynamics 28 as `bright`, movie v3 1 as
  `movie`, HDR Vivid 26, performance 5), user mode bases (9, 28, 1) and colour temperatures (Movie 16, Balance 17):
  value 1 is Movie here and Standard on the G0130 tree, so the G0130 rows are never sent to this vendor.
- `hal/model_features.tsv`: G0147 hides BOOST (feature.xml `support_brightness_boost=0`), ANTI_RBE and DYNAMIC_BLACK (no node), and says what its hardware is
  not: KEYSTONE_4K, OPTICAL_ZOOM, GAME_HFR, GAME_VRR, GAME_FPS.
- `signal.model.tsv`: two rows of the signal panel less.
- `menu.json` on `vendors/xgimi/lines/hb/hb-z6x.menu.json`, which has what the G0113 shows the same way and stands on the layer of the line, `hb.menu.json`: the mengqinpro tree's rows.

## Shared rows that name G0147
- Its `[capabilities]` are those of the line, and two shared scripts of the image ask for them:
  - the NUI fifo stub (`vendors/xgimi/image/nui_fifo.sh`): eye protection as on the G0130 (the Projector app draws the
    mask on focusEvent 500). Evidence: xgimiconfig G0147 feature.xml has the G0130 eye-protection keys and values
    (support_eye_protect_brightness_mode true, support_human_detect_mode true, type 1, source type 4,
    support_tof_calibration true), its xlab/HumanDetect.ini is SOURCE_MODE 4 (the G0130 file but for its own ToF path
    and CURRENT_LEVEL 5), the stock `/system/bin/nativeui` is the G0130 file (sha256 0d393f55...), the gmpf library
    the same bytes; the unit is a tri-colour laser (system.ini);
  - the HDMI receiver info reader (`apps/core/lumen-signal/image/lumen_hdmirx.sh`): the node /proc/utopia_mdb/HDMIRX
    comes from the vendor modules, `mdrv-system.ko` is the G0130 file (690d429c), `utpa2k.ko` a newer build with the
    same HDMIRX node and the same info lines the reader keeps.
- Phone remote: `phone_remote` in `model.toml`, 20500501 v2.5.5.1 (the stock `vcontrol_release838.apk`,
  sha256 8107cd71..., its AndroidManifest).
- CEC defaults: the stock framework-res.apk is the G0130 v6.16.24 file (375fae00).
- Remotes (`remotes.tsv`, `focus_guide.tsv`), stats model map, cast table, the resume key of the HB family (the stock
  power HAL `mediatek.hardware.power-service` is the G0130 file, c24ca389).

## Off, and why (the function stays inactive until proven)
- Stock rows the mengqinpro tree lacks: fit to the projection area, AK on move, obstacle avoidance, curtain fit, wall
  colour (feature.xml `support_Adaptived_AK=0`, `support_wall_color_adjust=false`), senior colour, rainbow reduction,
  Boost.
- The stock row that Lumen has no row for: curtain alignment by the camera (`camera_curtain_alignment`).
- `goToSleep` before a power off and a restart, which its services.jar sends as the Play 6: nobody has tried it on a unit of this line.
- An install for good. The official package has everything that a way back needs but the address of a recovery file
  (`XGIMI_GOATELEGANT_XP05A3.bin`), and the free space of super on a unit was never read.

## Started by its first owner, and what is not proven
Its first owner runs it since 29.12.2026, on 1.0.10-beta1. So the image of the line starts in 1.34 GiB RAM, and a picture that is cast comes. His HDMI was black.

- How smooth the menu is with that memory. The stock has the same limits for 1.5 and 2 GB
  (32 cached processes, the lmkd and dalvik lines), so Lumen has none of its own for it.
- The remote pairing, the picture mode values, the digital zoom (what 97 and 98 answer without a motor) and the corners on the vendor.

**What a start on a new base asks, in this order:** does a picture come within ten minutes; does the fan turn; does the picture go dark when somebody
walks in front of the lens; does the remote connect, also after a restart into Lumen OS Live; four corners: the frame lies on the edge of the picture, and the menu moves with it; auto keystone, rotation;
zoom, each way; picture modes Bright and Movie, colour temperature Balanced; a game mode over HDMI at top speed; sleep and wake.

**Why it is safe to try:** Lumen OS Live writes into the user data and into no partition of the stock system, and it starts once. One store it shares with the stock, as on every
model: the vendor's own settings (xgimidatabase, xgimicri). Corners, zoom and eye protection stay as they were set, and the keystone reset in the XGIMI settings puts the picture back. A start that does not
complete ends itself after 15 minutes or 8 crashes of the system (`lumen_escape`), and pulling the plug does the same at any
moment: the next start is the XGIMI system. The vendor's own programs drive the fan, the lasers and the temperature as under the stock.
