# Dangbei S9 Ultra Max (G0153): Lumen codename g0153

Status (2026-12-15): registry data and menu profile only, LUMEN OS LIVE ONLY. No image yet (`image = 'none'`), no
release, no catalog build: nothing is offered to a unit, nothing has run on one. Like the JMGO KD11CN it is never
installed for good: there is no official restore file for it (neither on XGIMI's firmware server nor on Dangbei's
page), so no install, no OTA and no way-back row; Lumen OS Live runs from memory and a restart gives Dangbei back.

## Identity
`ro.boot.xgimi.modelname` and `ro.xgimi.modelname` G0153, `ro.product.name` / `ro.vendor.xgimi.product.name`
Product_optimusprime, `ro.product.device` horse_popular, board mt9681, 32-bit userspace (armeabi-v7a only), virtual
A/B (slot _a on the unit read), `persist.vendor.brand.simple=10` (Dangbei brand on an XGIMI build). Stock v6.9.26
(built 2026-10-26, user/test-keys, security patch 2026-06-05), branch `MT9681_OptimusPrime_MP_20261009`. First read:
two Lumen Installer reports of one unit (a user report 1.0.14, a user report), root through the stock debugserver
(`vendors/xgimi/live.conf`, root=service). Its own keys: `~/.lumen-keys/g0153` (Mac only), certificates in `certs/`.

## What it shares with the RS30 Pro Flagship G0171
An XGIMI build of the RS30 3.5 Flagship platform: the G0171 kernel build, its modules, VINTF, init and the AIDL gmpf
manifest. Its xgimiconfig `G0153/feature/feature.xml` is the G0171 file but seven keys: `support_imax`,
`support_hdr_vivid`, `support_amd_free_sync_premium` and `support_factory_burninfifth` false, no `karaoke_policy`,
`support_smartscreen` or `support_hdmi_cec_sub_device`. So the registry entry extends
`vendors/xgimi/lines/rs30-flagship` and keeps only what differs.

Kernel profile: its banner `5.15.192-android14-11-ge5fdb87d7fa5-dirty` is the k192 row of
`vendors/xgimi/image/kprofiles.tsv` (RS30 G0155 v1.1.42, G0169 / G0171) byte for byte (both reports). Lumen HDR
(`vendors/xgimi/modules/lumen-hdr-mt9681`, support.rows) loads only on driver builds proven live: none for this model.

No GmpfModel row yet: the report has no library hashes, so the interface hash of its `xgimi.hardware.gmpf` is unread;
the row (and the Flagship menu's HAL calls) comes with the image, after the sha256 of the unit's gmpf libraries.

## Menu (`menu.json`, its own stock tree `settings_tree_product_optimusprime`)
The Flagship line layer with the stock order of its own Keystone and Picture pages. Its `_db` nodes (newsettings
6.04.01.38_db, res raw node definitions) call the same stock actions as the athena35 nodes: `auto_keystone_ak3_db`,
`manual_keystone_db`, `keystone_non_inductive_real_time_db`, `projection_area_self_adapt_db`,
`curtain_projection_self_adapt_db`, `smart_auto_focus_db`, `image_ai_contrast_db`, `picture_super_resolution_switch_db`,
`image_mode_movice_v3_db` (id 1), `image_mode_brights_db` (the athena3 bright mode, id 40),
`image_mode_custom_base_dapao`, `image_mode_4_color_temp_db_optimusprime`. Picture modes in stock order: AI 10, movie 1,
sport 9, colour accuracy 29, bright 40, performance 5, Dolby Vision bright and dark; no IMAX Enhanced (feature off,
`apps/core/lumen-menu/test/stock/picture_modes.json`), no HDR Vivid; Dangbei's picture master 37 has no Lumen row. The
iris has no dynamic step (f/2.0 to f/7.0). Off with the reason in `menu.json`: zoom and lens shift windows (its tree
opens other SystemUI windows), lens memory, level angles, remote focus picture, projection mode, the automatic mode
switch and the style filter (no node). Rainbow reduction: node and feature on (`devices/_menu/stock_anti_rbe.tsv`).
Iris light: link unread (`devices/_menu/stock_iris_light.tsv`, no xgimipq.db in a report).
Light level, iris and dynamic black: off until a full dump. The projector app offers them only on a model with its
GmpfModel row and its StockLight row (the f/2.0 picture modes of its own `G0153/pq` database); without them it fails
closed, so the profile turns the three rows off and the app's host tests check exactly that
(`apps/LumenProjector/host/activity/test/family_gaps.tsv`, check `adapter`).

## Remote
Dangbei remote, HID 1d5a:c081 (the xgimi_rc_ai ids, `Vendor_1d5a_Product_c081.kl` in /vendor), advertised "Dangbei";
its remote firmware string (`persist.xgimi.rc.version` of both reports) matches no focus picture rule of `vendors/xgimi/remotes/focus_guide.tsv` (`vendors/xgimi/remotes/`). IR receiver and keypad as every XGIMI.

## What the image needs
The Lumen Installer report has no file hashes: the blobs list (the G0169 / G0171 set: two system_ext MTK libraries,
libcodec2_soft_common, the VNDK APEX libstagefright_foundation, the audio policy, nativeui and the gmpf NDK library),
the gmpf interface hash (GmpfModel), the key layout files, framework-res (CEC table) and `xgimipq.db` (iris light) need
the unit's own files or their sha256. One read-only sha256 list of the stock partitions (or one full LumenDump)
settles them: equal to the G0171 files = the RS30 recipe as for the G0169; any other file = that file from a full dump.
Kit: the working notes (Mac).
