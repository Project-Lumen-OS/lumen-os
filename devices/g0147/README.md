# XGIMI Z6X Pro Flagship (G0147): Lumen OS Live only, a model of the HB line

Stock `xgimiconfig/G0147/system.ini` BluetoothDeviceName "Z6X Pro" + tri-colour laser + the word for flagship,
product `Product_mengqinpro`, `ro.product.device` goat_elegant, MT9660 (`ro.board.platform` mt5873), 32-bit userspace,
Android 13 vendor, stock v3.2.1. Decision 2026-12-18: a beta that runs as Lumen OS Live from the stock system
only (back to stock at the next restart); no install for good, no updater, no channel.

## Sources
- The official FULL package `MTK9660_AOSP/mengqin-hl/MTK9660_AOSP_GEMINI_3.2.1_20260827-180426/
  XGIMI_GOATELEGANT_XP05A3_FULL_V3.2.1.zip` (1586889682 B, md5 507844baa442b9c612f365fe5bf4c37e, sha256
  f3b278ec486599a602c4ce8d88f99216f1d94cd1797b9539e902d95526c06c99), unpacked on the HB compose host
  `~/devices/g0147_mt9660/fw_v3.2.1/x` (img, fs per partition, lists, meta). The image recipe reads its fs (`var.DUMP`).
- a user report (a G0147 unit on stock v3.2.1): getprop (slot _a, verifiedbootstate orange,
  `persist.xgimi.rc.version` B940D_CY06_CY_V1.0.3), `/proc/meminfo` MemTotal 1406936 kB, MemAvailable 492868 kB on
  stock.

## Same as the HB G0130 v6.16.24 (why it is a model of the HB line)
| what | G0147 v3.2.1 | consequence |
|---|---|---|
| gmpf AIDL HAL | `xgimi.hardware.gmpf-V1-ndk.so` the same bytes (2d391908...), interface hash 908de964 | the HB code tables, calls and interface hash check apply as they are |
| kernel | 5.15.189-android13-8-g3ee37286e47d, the banner of the k189 row of `vendors/xgimi/image/kprofiles.tsv` byte for byte | the Lumen port hub `lumen_port_k189.ko` loads by its profile |
| vintf, fstab.mt9660, dtb | equal | the Lumen OS Live prerequisites (gsid, /metadata, GSI AVB keys) are the HB ones |
| super and groups | super 3464495104, group_oem_a/b 3460300800; system_a 692813824 | the line budget 2028357376 fits (limit 2035781632) |
| keylayouts (`vendor/usr/keylayout`) | every file equal | the remotes.tsv rows of G0130 name G0147 |
| audio policy, VNDK libstagefright_foundation | d4783b3e (= G0130 v6.16.24), b029d806 (= `var.SF_SHA`) | the blob set hb-v61624-a serves the trial run as it is |

## Its own data (devices/g0147)
- `model.toml`: identity, keys (`~/.lumen-keys/g0147`, generated on the Mac only), `install_flow` live, `ota_engine`
  none (release kind trial: `system_dsu.img` + `trial.sh`), the Lumen OS Live catalog row; `[build]` = the line
  recipe without the flags ota and install (`flags_off`, and `liveonly` derived for every plan, t1 included): no
  LumenUpdater, gate, bootctl, OTA props, no LumenDsuInstall and no `ro.lumen.dsu_install`, and the base's
  otacerts.zip (the AOSP test key) removed; verify.tsv refuses an image of such a model, of any kind, that carries any
  of them or any ro.lumen.ota.* property (tools/devices/test/live_only_test.py proves each check red on a made-up image
  that has it, in all 9 plans).
- `image/z6xpro_prop.txt`, `image/z6xpro_lumen_prop.txt`: the line's prop blocks with this model's identity
  (`ro.lumen.models=G0147`: the blobs reader of a trial run reads the stock slot only on the codes of the image).
- `image/lumen_model_prop_mengqinpro.txt` + `lumen_model_props.tsv` / `.rc`: the stock model properties of
  `vendor/etc/xgimimodelname/G0147/build.prop` (sha256 97f71f24...). RAM: it sets `ro.xgimi.mem.policy=1P5G`, so the
  vendor's `init.fusion.rc` writes the memory watermark of a 1.5 GB unit (`watermark_scale_factor` 250; the G0130 file
  says 2G, 210). The vendor's lmk and dalvik properties are the G0130 ones byte for byte (vendor/build.prop).
- `hal/picture_modes.tsv`: the mengqinpro picture modes (ai 10, sport 9, dynamics 28 as `bright`, movie v3 1 as
  `movie`, HDR Vivid 26, performance 5), user mode bases (9, 28, 1) and colour temperatures (Movie 16, Balance 17):
  value 1 is Movie here and Standard on the G0130 tree, so the G0130 rows are never sent to this vendor.
- `hal/model_features.tsv`: G0147 hides BOOST (feature.xml `support_brightness_boost=0`) and ANTI_RBE (no node).
- `menu.json` on the line layer `vendors/xgimi/lines/hb/hb.menu.json`: the mengqinpro tree's rows.

## Shared rows that name G0147
- Its image puts its own code (var.ADD_CODE, derive addcodes) on the model lists of two shared image scripts at
  compose (the sub_file rows of the line recipe; the engine stops the build unless exactly one line changes); the
  scripts in the tree and every other image stay as they are:
  - the NUI fifo stub (`vendors/xgimi/image/nui_fifo.sh`): eye protection as on the G0130 (the Projector app draws the
    mask on focusEvent 500). Evidence: xgimiconfig G0147 feature.xml has the G0130 eye-protection keys and values
    (support_eye_protect_brightness_mode true, support_human_detect_mode true, type 1, source type 4,
    support_tof_calibration true), its xlab/HumanDetect.ini is SOURCE_MODE 4 (the G0130 file but for its own ToF path
    and CURRENT_LEVEL 5), the stock `/system/bin/nativeui` is the G0130 file (sha256 0d393f55...), the gmpf library
    the same bytes; the unit is a tri-colour laser (system.ini);
  - the HDMI receiver info reader (`apps/core/lumen-signal/image/lumen_hdmirx.sh`): the node /proc/utopia_mdb/HDMIRX
    comes from the vendor modules, `mdrv-system.ko` is the G0130 file (690d429c), `utpa2k.ko` a newer build with the
    same HDMIRX node and the same info lines the reader keeps.
- Phone remote: `devices/_control/vcontrol.tsv` G0147 20500501 v2.5.5.1 (the stock `vcontrol_release838.apk`,
  sha256 8107cd71..., its AndroidManifest).
- CEC defaults: the stock framework-res.apk is the G0130 v6.16.24 file (375fae00).
- Remotes (`remotes.tsv`, `focus_guide.tsv`), stats model map, cast table, the resume key of the HB family (the stock
  power HAL `mediatek.hardware.power-service` is the G0130 file, c24ca389).

## Off, and why (the function stays inactive until proven)
- Stock rows the mengqinpro tree lacks: fit to the projection area, AK on move, obstacle avoidance, curtain fit, wall
  colour (feature.xml `support_Adaptived_AK=0`, `support_wall_color_adjust=false`), senior colour, rainbow reduction,
  Boost.
- Stock rows Lumen has no row for: real-time keystone (`keystone_non_inductive_real_time`), curtain alignment by the
  camera (`camera_curtain_alignment`), eco mode (`eco_mode_switch`).
- Not checked against this tree: the gamut list of the professional page (mengqinpro names `picture_gamut_diana`,
  the G0130 tree `picture_gamut_athenaultra`); the line's values are sent as on the G0130.
- Not proven live (no unit): the boot of the line image in 1.34 GiB RAM, the remote pairing, the picture mode values
  on the vendor. A Lumen OS Live start that does not come up falls back to the XGIMI system at the next restart.
