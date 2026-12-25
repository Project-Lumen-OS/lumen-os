# XGIMI RS30 Pro 旗舰版 (G0171): Lumen codename g0171

Status (2026-12-04): trial images only (`rs30proflagship-tN-net`, released as `rs30proflagship-<version>`, Lumen OS Live), trial
only. Nothing has been written to any RS30 unit and no image has run on a G0171 yet.

## Identity
`ro.boot.xgimi.modelname` G0171, `ro.product.name` Product_athena35profs (xgimiconfig `system.ini` DeviceShowName
"RS30 Pro 旗舰版": RS30 Pro Flagship), `ro.product.device` horse_popular, board mt5877 / mt9681, 32-bit userspace
(armeabi-v7a only), VNDK 34, slot `_b`, dynamic partitions. First stock read: a Lumen Installer report of a unit on
stock v1.2.11 (a user report, built 2026-11-16 16:14:58 CST, branch MT9681_YND3.5_4K120HZ_MP_Release_20260903, remote
B872C, `apps/installer/test/fixtures/stock/G0171`). The image says `ro.lumen.device=g0171`,
`ro.lumen.model=G0171`; its own keys live in `{keys}/g0171`.

## Stock: the official v1.2.11 FULL OTA
`firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.2.11_20261116-155115/` on the XGIMI CDN (found by a
1-byte probe scan, 23.7 min before the build): `XGIMI_HORSEPOPULAR_XR05C.bin` 2441351936 B (md5 = ETag
63b9ece7e05776f63d1f5e813581780e) and `XGIMI_HORSEPOPULAR_XR05C_FULL_V1.2.11.zip` 1818586010 B (md5 = ETag
bc51d09645ec211e590552d9934c896d). XR06C (G0157, G0169) and XR08C (G0155) in that folder are the same objects: one
build, the model chosen at boot. The zip's metadata post-timestamp is the unit's `ro.build.date.utc`. The
recipe takes the stock kernel (Linux
5.15.192-android14-11, arm64 kernel under the 32-bit userspace) from its boot.img (`build.conf` var.DUMP, var.KBOOT). Facts: `research/stock_v1211.tsv`, held against the data by
`tools/devices/test/stock_facts_gmpf.py`.

## What it shares with the G0155
The G0155's data with its own identity, through the Flagship line file `vendors/xgimi/lines/rs30-flagship` (on the RS30
family): the same arm32 LineageOS base (`devices/g0155/image/BASE.md`), the same recipe (`image-plan/layer/recipes/rs30.tsv`,
this model's files and identity as `build.conf` vars), the same X50 family apps. Read from v1.2.11:
- settings tree `settings_tree_product_athena35profs` = `athena35ultramax` node for node (383 nodes, same order);
- gmpf interface hash 3a8aa5e6 = GmpfHash.RS30, the code table row for row the G0155 v1.1.42 one
  (`devices/g0155/research/aidl_codes.tsv`);
- feature.xml = the G0155 one of the same build (only a comment differs); against the G0155 v1.1.42 file that its
  profile follows, `support_vrr_only_at_top_speed` is false (VRR at any game speed, `menu.json` game_menu);
- every stock file the blobs reader takes has the sha256 of the G0155 v1.1.42 set (`image/g0171_blobs_allow.txt`, its
  own set name g0171-v1211-a);
- framework-res (CEC defaults), vcontrol v2.5.5.2, the power HAL (resume key), the HDMI map and the hardware config
  (iris, ToF, camera, pan-tilt head, lens shift, zoom) are the G0155 ones.
Its own: the model props (`image/g0171_model_prop.txt`, the G0155 lines with its product name), the hotspot name, the
wall colour conf (model line), the keys and the catalog row.

## Stock v1.1.66 (a test unit)
The maintainer's G0171 runs stock v1.1.66 (built 2026-10-21 03:26:58 CST, branch MT9681_YDN3.5_4K120_ALL_TAG_Temp_20261020,
slot `_a`), the official build of folder `MTK9681_DOHKO_1.1.66_20261021-022104` (XR05C.bin 2360939264 B, ETag
13f9c2c74b626ce4dbc090eb8db6bdc4, one object with XR06C and XR08C). Lumen OS Live runs on the unit's own stock vendor and kernel, so v1.1.66 was held
against v1.2.11 input by input (`research/stock_v1166.tsv`, read on the unit over adb and from the OTA): the gmpf
interface hash and its 1228 codes, the gmpf libraries, the blobs set, the vendor sepolicy and VINTF, the kernel config
(one kernel build), the model files, the hardware ini files and the settings tree are the same. The differences are vendor
internals that run as the unit's own vendor in stock and in Lumen OS Live alike. So the one image serves both firmwares:
`vendor_firmware` lists v1.2.11 (recommended) and v1.1.66, the catalog row offers the trial on both, and each goes back
with its own official file.

## Stock v1.1.78 (XGIMI's update of the v1.1.66 branch)
Units on v1.1.66 got v1.1.78 from XGIMI's updater (a Lumen Installer stock dump, a user report, 2026-12-12: built
2026-11-04 15:58:11 CST, branch MT9681_YDN3.5_4K120_ALL_TAG_Temp_20261020, slot `_a`, bootloader 01.01.261104). The
official build sits in folder `MTK9681_DOHKO_1.1.78_20261104-153435` (23.6 min before the build; XR05C.bin 2360873728 B,
ETag 9c641376ef8aea51c918299ed90d77b2, one object with XR06C and XR08C; FULL zip 1734301468 B, md5 = ETag
98d4ccac75f1d277aadab7e3997b1865, its post-timestamp is the unit's `ro.build.date.utc`).
Against v1.1.66 every input of the trial image is the same again
(`research/stock_v1178.tsv`): gmpf hash and its 1228 codes, gmpf libraries and service, blobs set, vendor init, policy and
VINTF, the kernel build, the model files, xgimipq.db and the settings app (the v1.1.66 APK). What changed are vendor
internals: libxgimi.so (a projection mode refresh before the light comes on at boot, the support of a second LED driver
board, two more colour coordinates in its white balance sample record), the PMU firmware, the first stage, mboot, optee, owl, the Mali, Wi-Fi,
MDLA and local dimming modules, and in xgimiconfig G0171 `dlp/dispcomm.ini` (the second driver board), `whitebalance.ini`
(the duv window) and a new empty `dlp2` folder. `vendor_firmware` lists it next to the other two, and it goes back with
its own file (the bootloader images changed: a USB flash back to v1.1.66 was never proven).

## Stock v1.2.28 (XGIMI's update of the v1.2.11 branch)
A test unit got v1.2.28 from XGIMI's updater (2026-12-25: built 2026-12-17 14:24:31 CST, branch
MT9681_YND3.5_4K120HZ_OTA1_Release_20261117, slot `_a`, bootloader 01.01.261217). The official build sits in folder
`MTK9681_DOHKO_1.2.28_20261217-140855` (15.6 min before the build; XR05C.bin 2442924800 B, ETag
0285b02ac05255b83efb135f122bdd54; FULL zip 1818875052 B, md5 = ETag c13e5639dd469e596b9a31d23eb246f7, its post-timestamp
is the unit's `ro.build.date.utc`). XR05C, XR06C and XR08C are one object each again, so it is the build of the G0155 and
the G0169 too. Every file of it was held against v1.2.11 (`research/stock_v1228.tsv`), and the files read on the unit are
those of the OTA. Every input of the trial image is the same: gmpf libraries and service, blobs set, vendor init, policy,
VINTF and fstab, the kernel build, the partition list, the super group and its compression, the model files, xgimipq.db,
framework-res and the settings tree. The vendor image is 921600 B larger, so the size budget of the system image is that
much smaller. What changed are vendor internals: libxgimi.so, the factory service, the Mali, Wi-Fi, MDLA and local dimming
modules, the PMU firmware, the first stage, mboot, optee, owl, some XGIMI apps, and in xgimiconfig G0171 nine colour
tables and the images of the two DLP controllers (11.6.27 and 11.8.9).

Decision of 2026-12-25: v1.2.28 is supported on every model that it was made for, as v1.2.11 is, and is the recommended
one. Lumen OS Live starts on it (the test unit, the same day). An install for good on it was not tried yet. It goes back
with its own official file (whether the stick takes an older one was never proven, and v1.2.11 has older DLP controller
images).

Needs a live check on a unit (not provable from the OTA): the remote B872C (its HID ids), eye protection with the
vendor's multi-point ToF detection, the iris, zoom, shift and pan-tilt rows, HDMI 3 without CEC, the wall colour camera.
A LumenDump of a test unit (stock v1.1.66) would confirm its partitions against the OTA.

## Trial only
As the G0155: no computer installer profile, no install for good, no OTA, no release channel; the in-trial installer
refuses the RS30 codes (`LumenDsuInstall` Profile.refusal). Lumen Installer starts the published trial from the catalog
(`catalog.conf`).
