# Dangbei S9 Ultra Max (G0153): Lumen codename g0153

LUMEN OS LIVE ONLY, with an image on the RS30 recipe ("The image" below). Until the first beta it has run on no
projector. Like the JMGO KD11CN it is never installed for good: there is no official restore file for it (neither on XGIMI's firmware server nor on Dangbei's
page), so no install, no OTA and no way-back row; Lumen OS Live runs from memory and a restart gives Dangbei back.

## Identity
`ro.boot.xgimi.modelname` and `ro.xgimi.modelname` G0153, `ro.product.name` / `ro.vendor.xgimi.product.name`
Product_optimusprime, `ro.product.device` horse_popular, board mt9681, 32-bit userspace (armeabi-v7a only), virtual
A/B (slot _a on the unit read), `persist.vendor.brand.simple=10` (Dangbei brand on an XGIMI build). Stock v6.9.26
(built 2026-10-26, user/test-keys, security patch 2026-06-05), branch `MT9681_OptimusPrime_MP_20261009`. First read:
two Lumen Installer reports of one unit (a user report 1.0.14, a user report), root through the stock debugserver
(`vendors/xgimi/live.conf`, root=service). Its own keys: `{keys}/g0153`, certificates in `certs/`.

## What it shares with the RS30 Pro Flagship G0171
An XGIMI build of the RS30 3.5 Flagship platform: the G0171 kernel build, its modules, VINTF, init and the AIDL gmpf
manifest. Its xgimiconfig `G0153/feature/feature.xml` is the G0171 file but seven keys: `support_imax`,
`support_hdr_vivid`, `support_amd_free_sync_premium` and `support_factory_burninfifth` false, no `karaoke_policy`,
`support_smartscreen` or `support_hdmi_cec_sub_device`. So the registry entry extends
`vendors/xgimi/lines/rs30-flagship` and keeps only what differs.

Kernel profile: its banner `5.15.192-android14-11-ge5fdb87d7fa5-dirty` is the k192 row of
`vendors/xgimi/image/kprofiles.tsv` (RS30 G0155 v1.1.42, G0169 / G0171) byte for byte (both reports). Lumen HDR
(`vendors/xgimi/modules/lumen-hdr-mt9681`, support.rows) loads only on driver builds proven live: none for this model.

GmpfModel row G0153 with the RS30 hash rule: the report has no library hashes, so the interface hash of its
`xgimi.hardware.gmpf` is asked on the projector (lumen-hal) before the first call of each interface.

## Menu (`menu.json`, its own stock tree `settings_tree_product_optimusprime`)
The Flagship line layer with the stock order of its own Keystone and Picture pages. Its `_db` nodes (newsettings
6.04.01.38_db, res raw node definitions) call the same stock actions as the athena35 nodes: `auto_keystone_ak3_db`,
`manual_keystone_db`, `keystone_non_inductive_real_time_db`, `projection_area_self_adapt_db`,
`curtain_projection_self_adapt_db`, `smart_auto_focus_db`, `image_ai_contrast_db`, `picture_super_resolution_switch_db`,
`image_mode_movice_v3_db` (id 1), `image_mode_brights_db` (the athena3 bright mode, id 40),
`image_mode_custom_base_dapao`, `image_mode_4_color_temp_db_optimusprime`. Picture modes in stock order: AI 10, movie 1,
sport 9, colour accuracy 29, bright 40, performance 5, Dolby Vision bright and dark; no IMAX Enhanced (feature off,
`apps/core/lumen-menu/test/stock/picture_modes.json`), no HDR Vivid; Dangbei's picture master 37 has no Lumen row. The
iris has no dynamic step (f/2.0 to f/7.0). Rainbow reduction: node and feature on (`vendors/xgimi/stock-settings/anti_rbe.tsv`).

Its settings app came with the reports of its users. It is a build of XGIMI's own: compared class by class with the app of the G0171,
the keystone, the four corners, the zoom, the shift of the lens and of the picture, the light level, the iris, the dynamic black, the projection mode
and the motion compensation send the same vendor calls with the same values. So Lumen has these rows here, and `hal/stock_rows.tsv` names them `proven`
(`ModelMenu.MOVES`). Three things differ:
- The original frame always comes with the timing step (`original_timing`): this app does not know the feature `real_cinema_mode`.
- The projection settings open an app of Dangbei (`com.dangbei.lerad.etna`). The settings app has the put modes of the family beside it, and Lumen uses those.
- The iris stays at f/2.0 in three picture modes (`iris_f2_modes`), as the vendor has it on the other Flagships. Its own picture database is unread.

Off with the reason in `menu.json`: the lens memory, the level angles, the remote focus picture, the automatic mode switch and the style filter (not in its
stock), the fit to the screen (it goes through a SystemUI of its own), the light at f/5.5 and f/7 and Same contrast (both wait for `G0153/pq/xgimipq.db`).

## Remote
Dangbei remote, HID 1d5a:c081 (the xgimi_rc_ai ids, `Vendor_1d5a_Product_c081.kl` in /vendor), advertised "Dangbei";
its remote firmware string (`persist.xgimi.rc.version` of both reports) matches no focus picture rule of `vendors/xgimi/remotes/focus_guide.tsv` (`vendors/xgimi/remotes/`). IR receiver and keypad as every XGIMI.

## The image
The RS30 recipe (`image-plan/layer/recipes/rs30.tsv`) with this model's identity (`image-plan/layer/models.tsv`), without
its rows for updates and for an installation, as MIRA and AURA have it. What it takes and where each piece is proven:
- Model props: `image/g0153_model_prop.txt`, the stock `vendor/etc/xgimimodelname/G0153/build.prop` byte for byte from the
  reports (a report's copy of the G0171 file equals the official one, so the section is exact).
- Kernel (uffd GC, 32-bit compat, the k192 port hub): the kernel build of the G0171 v1.2.11, by its banner.
- Stock files: `image/g0153_blobs_allow.txt`, the G0171 set. The audio policy source is proven equal from the reports. The
  codec libraries, nativeui and the gmpf NDK library are hashed on the projector by the blobs reader, and a file of another
  hash is refused alone (no partial bind of the eye protection pair): then there is no hardware codec plugin store.
- Vendor calls: the interface hash of the projector decides when the image runs. The G0171 hash opens the G0171 table. Any
  other hash refuses every call, and LumenEyeGuard, whose handshake starts the vendor's human detection, covers the picture.
- HDMI-CEC defaults: those of the MT9681 platform, because its own framework-res is unread (`vendors/xgimi/stock-settings/cec.tsv`).

Lumen OS Live writes only to `/data/gsi` and `/metadata/gsi` through the stock gsid. A restart goes back to Dangbei.

Not known until somebody starts it: whether the picture comes up, and whether the four libraries and the interface have
the G0171 hashes. One read-only sha256 list of the stock partitions, or one full LumenDump, answers the second question.
