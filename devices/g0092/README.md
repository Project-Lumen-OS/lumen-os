# Dangbei D7X Pro (G0092): Lumen codename g0092

Registry data and a menu, LUMEN OS LIVE ONLY. It gets its image as soon as the questions
of "What the image needs" have an answer, and until then `image-plan/registry.toml` leaves it out. No image yet
(`image = 'none'`), no release, no catalog build: nothing is offered to a unit, nothing has run on one. Like the JMGO KD11CN it is never
installed for good: there is no official restore file for it (neither on XGIMI's firmware server nor on Dangbei's
page), so no install, no OTA and no way-back row; Lumen OS Live runs from memory and a restart gives Dangbei back.

## Identity
`ro.boot.xgimi.modelname` and `ro.xgimi.modelname` G0092, `ro.product.name` / `ro.vendor.xgimi.product.name`
Product_mudanpro, `ro.product.device` horse_popular, board mt9952 (MT9681 family chip, platform mt5877), arm64
userspace, VNDK 34, virtual A/B (slot _b on the unit read), `persist.vendor.brand.simple=10` (Dangbei brand on an
XGIMI build). Stock v6.9.25 (built 2025-12-22, user/test-keys, security patch 2025-07-05), branch
`MTK9681_Dapeng_PVT_20250930`. First read: two Lumen Installer reports of one unit (1.0.13), root
through the stock debugserver (`vendors/xgimi/live.conf`, root=service). Its own keys: `{keys}/g0092`, certificates in `certs/`.

## What it shares with the Z9X G0082
An XGIMI build of the Z9X platform: the same kernel build (`/proc/version` byte-equal to the Z9X v6.15.58 one), its 145
kernel modules (names and sizes), VINTF and init, the HIDL gmpf HAL, and xgimiconfig `G0092/feature/feature.xml` = the
G0082 file byte for byte. So the registry entry extends `vendors/xgimi/lines/z9x` and keeps only what differs (model,
name, stock version, Live-only keys, own keys).

Kernel profile: its banner `5.15.167-android14-11-g6af14f615a75-dirty` is the k167 kernel row of
`vendors/xgimi/image/kprofiles.tsv` (Z9X v6.15.19 / .58 / .62) byte for byte (both reports), so the Lumen port hub
`lumen_port_k167.ko` loads on it with no new row. Lumen HDR's kernel client exists for k192 (MT9681) only.

## Menu (`menu.json`, its own stock tree `settings_tree_product_mudanpro`)
The Z9X menu layer (`vendors/xgimi/lines/z9x/z9x.menu.json`) with the stock order of its own Keystone page. Its tree
names Dangbei nodes with the suffix `_db`; each was read in the unit's own newsettings 6.02.05.68_db (res raw node
definitions) and calls the same stock action as the Z9X node: `manual_keystone_db`, `keystone_non_inductive_real_time_db`,
`projection_area_self_adapt_db`, `curtain_projection_self_adapt_db`, `smart_auto_focus_db`, `image_ai_contrast_db`,
`picture_super_resolution_switch_db`, `auto_keystone_ak3_db` and `image_mode_3_color_temp_mdpro` (the dapeng colour
temperature map). Picture modes: own id table `research/picture_modes.tsv`, the rows the app reads are
`hal/picture_modes.tsv`; AI 10, sport 9, HDR Vivid 26, colour accuracy 29, office 25 and performance 5 equal the Z9X ids
and show (the HIDL line layer's list); its Standard is the teleplay id 7 (Z9X: 1), and with Movie 1, Gorgeous 0 and
Dangbei's picture master 37 it stays out until a unit has shown what they do: read, they are "Other". The projection settings of the stock open an app of
Dangbei (`com.dangbei.lerad.etna`). Its settings app has the put modes of the Z9X beside it, and Lumen uses those. The automatic mode switch is in its tree
(`image_set_mode_auto_switch`), the style filter is not.

## Remote
Dangbei remote, HID 1d5a:c081 (the xgimi_rc_ai ids, `Vendor_1d5a_Product_c081.kl` in /vendor), advertised "Dangbei";
its remote firmware string (`persist.xgimi.rc.version` of both reports) matches no focus picture rule of `vendors/xgimi/remotes/focus_guide.tsv` (`vendors/xgimi/remotes/`). IR receiver and keypad as every XGIMI. The other
layout files of its /vendor are not in a report (see below).

## What the image needs
The Lumen Installer report has no file hashes: the blobs list (`release/ota/image/blobs_allow.txt`, set z9x-v61558-b), the
HIDL gmpf libraries the HAL check reads, the key layout files and framework-res (CEC table) need the sha256 of the
unit's own files. One read-only sha256 list of the stock partitions (or one full LumenDump) settles them: equal to the
Z9X files = the Z9X recipe as it is; any other file = that file from a full dump.

Why nothing is built on the likeness alone:
- **The numbers of the vendor calls.** A HIDL call is a number, the place of its method in `xgimi.hardware.gmpf@1.0.so`, and
  the interface has one name on every firmware. IGmpf2 has 312 methods on the RS 20 v1.6.52, 330 on v1.6.55, 333 on the
  Z9X v6.15.62 and 352 on the T10 (`vendors/xgimi/hal-tables/gmpf-hidl`), so the same number is another call there. VINTF
  names the interface and not this table. The app of the HIDL family sends nothing to a library that belongs to
  another table of ours (`StockLibrary`), but it goes on with one that nobody has read, as this one. So on another table it would
  send light, focus and keystone calls to wrong places. At every start it sends the two calls that tell the vendor how far the boot
  is, so an image without the app is no way round it.
- **The model properties.** The stock `vendor/etc/xgimimodelname/G0092/build.prop` of v6.9.25 differs from the copy in the Z9X
  firmware. Two Lumen Installer reports have the whole file (LR-YPA6TM and LR-7A94V4, `root/build_props.txt`), so it is no question any
  more: it is taken from there once the first point is answered.
- **The recipe.** The rows of `image-plan/layer/recipes/z9x.tsv` name the files of the G0082, its properties, its check list
  and its update files among them. A second model needs words in their place.

The first point needs one line from the projector, which only reads:
`sha256sum /vendor/lib/xgimi.hardware.gmpf@1.0.so /vendor/lib64/xgimi.hardware.gmpf@1.0.so`. If the second one is
`8171dc93c01ba176e9b31eea6e93fb6dd34cc454ca330333efce93f78692b571`, the table is the one of the Z9X v6.15.62.
