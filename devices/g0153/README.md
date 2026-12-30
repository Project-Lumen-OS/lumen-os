# Dangbei S9 Ultra Max (G0153): Lumen codename g0153

LUMEN OS LIVE ONLY, with an image on the RS30 recipe ("The image" below). Its first beta 1.0.10-beta1 started on a projector on 27 December 2026 and
kept the picture off ("The first start"). Like the JMGO KD11CN it is never installed for good: there is no official restore file for it (neither on XGIMI's firmware server nor on Dangbei's
page), so no install, no OTA and no way-back row; Lumen OS Live runs from memory and a restart gives Dangbei back.

## Identity
`ro.boot.xgimi.modelname` and `ro.xgimi.modelname` G0153, `ro.product.name` / `ro.vendor.xgimi.product.name`
Product_optimusprime, `ro.product.device` horse_popular, board mt9681, 32-bit userspace (armeabi-v7a only), virtual
A/B (slot _a on the unit read), `persist.vendor.brand.simple=10` (Dangbei brand on an XGIMI build). Stock v6.9.26
(built 2026-10-26, user/test-keys, security patch 2026-06-05), branch `MT9681_OptimusPrime_MP_20261009`. Read from a full dump of a unit: `stock/v6.9.26.tsv`,
which `modelRules` holds against the files of this folder. Root through the stock debugserver (`vendors/xgimi/live.conf`, root=service). Its own keys:
`{keys}/g0153`, certificates in `certs/`.

## The first start
The beta said "Human detection is not running: the projector did not answer" and nobody could get past it. The vendor service gmpf of this firmware answers
`getInterfaceHash` with 65c79e5e, and the image expected the 3a8aa5e6 of the RS30 Flagships. So lumen-hal refused every call, the detection of the vendor waited in vain
for its signals (`setBootAnimState(2)`, `setSystemUIState(1)`), and LumenEyeGuard covered the picture, as it has to. Images since 26 December name the firmware on the
cover in place of "did not answer".

Now the model has the calls of its own firmware (`hal_firmwares`, `vendors/xgimi/hal-tables/gmpf-aidl`, column dangbei-v6.9.26): the 1180 calls of the
Flagships with the same numbers, and five for the lens and the door behind them. Every other firmware of this projector is still told nothing.

The detection itself is that of the RS30: the multi-point ToF inside of `xgimi_middle` (HumanDetect.ini SOURCE_MODE 4), and no program of its own. It is on from the
factory. The stock keeps the switch outside of `/data` (`HumanDetect_OnOff`), and Lumen reads the same one: who has turned it off in either system has it off in both, and
turns it on again in Lumen under All settings, Eye protection, without the stock.

## What it shares with the RS30 Pro Flagship G0171
An XGIMI build of the RS30 3.5 Flagship platform: the G0171 kernel build, its modules, VINTF, init and the AIDL gmpf
manifest. Its xgimiconfig `G0153/feature/feature.xml` is the G0171 file but seven keys: `support_imax`,
`support_hdr_vivid`, `support_amd_free_sync_premium` and `support_factory_burninfifth` false, no `karaoke_policy`,
`support_smartscreen` or `support_hdmi_cec_sub_device`. So the registry entry extends
`vendors/xgimi/lines/rs30-flagship` and keeps only what differs.

Kernel profile: its banner `5.15.192-android14-11-ge5fdb87d7fa5-dirty` is the k192 row of
`vendors/xgimi/image/kprofiles.tsv` (RS30 G0155 v1.1.42, G0169 / G0171) byte for byte (both reports). Lumen HDR
(`vendors/xgimi/modules/lumen-hdr-mt9681`, support.rows) loads only on driver builds proven live: none for this model.

The interface of its vendor service is not the one of the Flagships ("The first start").

## Menu (`menu.json`, its own stock tree `settings_tree_product_optimusprime`)
The Flagship line layer with the stock order of its own Keystone and Picture pages. Its `_db` nodes (newsettings
6.04.01.38_db, res raw node definitions) call the same stock actions as the athena35 nodes: `auto_keystone_ak3_db`,
`manual_keystone_db`, `keystone_non_inductive_real_time_db`, `projection_area_self_adapt_db`,
`curtain_projection_self_adapt_db`, `smart_auto_focus_db`, `image_ai_contrast_db`, `picture_super_resolution_switch_db`,
`image_mode_movice_v3_db` (id 1), `image_mode_brights_db` (the athena3 bright mode, id 40),
`image_mode_custom_base_dapao`, `image_mode_4_color_temp_db_optimusprime`. Picture modes in stock order: AI 10, movie 1,
sport 9, colour accuracy 29, bright 40, performance 5, Dolby Vision bright and dark; no IMAX Enhanced (feature off,
`apps/core/lumen-menu/test/stock/picture_modes.json`), no HDR Vivid; Dangbei's picture master 37 has no Lumen row. The
iris has no dynamic step (f/2.0 to f/7.0). Rainbow reduction: node and feature on (`vendors/xgimi/stock-settings/anti_rbe.tsv`). VRR at any game speed, as the G0171.

Its settings app is a build of XGIMI's own: compared class by class with the app of the G0171,
the keystone, the four corners, the zoom, the shift of the lens and of the picture, the light level, the iris, the dynamic black, the projection mode
and the motion compensation send the same vendor calls with the same values. So Lumen has these rows here, and `hal/stock_rows.tsv` names them `proven`
(`ModelMenu.MOVES`). What the full dump added:
- The fit to the screen. Its SystemUI (3.03.12.07_dangbei) is a build of XGIMI's with the same offer, hint window and calls.
- The light at f/5.5 and f/7, by its own picture database and the laser tables of the unit.
- Same contrast and DBLE everywhere: its picture database keeps these values for each input and picture mode, as those of the Flagships.
- The stop of the vendor's parts before a power off and a restart (`halt_stop`): its services.jar sends the calls of the X50.

Four things differ from the G0171:
- The original frame always comes with the timing step (`original_timing`): this app does not know the feature `real_cinema_mode`.
- The projection settings open an app of Dangbei (`com.dangbei.lerad.etna`). The settings app has the put modes of the family beside it, and Lumen uses those.
- The lens shift has a row of its own (`optics_move`, its TiltShiftOnlyView), beside the shift of the picture in the panel (`digital_move`) and the zoom
  (`optics_zoom_and_zoom`). Its reset is 88 (13, 0f) alone. In beta 6 the lens shift was only the second page of the zoom, behind a held OK. A tester pressed a
  short OK there, as in the stock, got the test chart, and then took "Screen shift" for the lens (report LR-1KKG47): with the whole panel in use nothing moves there.
- Nothing in its stock sends the flag of the shift page (`getUitiltShiftSwithStatus`). Its page of the lens sends 104 (`setTiltShiftKstAlgInfo`) at each opening instead, and Lumen does the
  same when the page turns: the vendor lays the compensation of the lens on the corners that it read then.

Its stand is moved by hand: `support_pantilt_type` 1, and the stock calls 2 and 3 electric. `support_kst_translation` 0 says the same: its own app sends nothing to a head. Beta 6 sent the turns of a head with motors all the same and said that the
projector turns. The vendor took 38 of them, and the angle stayed where it was.

Off with the reason in `menu.json`: the lens memory, the level angles, the remote focus picture, the automatic mode switch and the style filter (not in its
stock). The signal panel has no line for the colour space, IMAX, FreeSync and Filmmaker Mode (`signal.model.tsv`).

## Remote
Dangbei remote, HID 1d5a:c081 (the xgimi_rc_ai ids, `Vendor_1d5a_Product_c081.kl` in /vendor), advertised "Dangbei";
its remote firmware string (`persist.xgimi.rc.version` of both reports) matches no focus picture rule of `vendors/xgimi/remotes/focus_guide.tsv` (`vendors/xgimi/remotes/`). IR receiver and keypad as every XGIMI.

## The image
The RS30 recipe (`image-plan/layer/recipes/rs30.tsv`) with this model's identity (`[image]` in its `model.toml`), without
its rows for updates and for an installation, as MIRA and AURA have it. What it takes and where each piece is proven:
- Model props: `image/g0153_model_prop.txt`, the stock `vendor/etc/xgimimodelname/G0153/build.prop`.
- Kernel (uffd GC, 32-bit compat, the k192 port hub): the kernel build of the G0171 v1.2.11, by its banner.
- Stock files: `image/g0153_blobs_allow.txt`. The codec libraries, the VNDK library and the audio policy source are those of the G0171, nativeui and the gmpf NDK
  library are its own.
- HDMI-CEC defaults: its own framework-res has the values of the G0171 (`vendors/xgimi/stock-settings/cec.tsv`).

Lumen OS Live writes only to `/data/gsi` and `/metadata/gsi` through the stock gsid. A restart goes back to Dangbei.

Facts about an installation for good, which this model does not have: super is 4617928704 bytes with two groups of 4613734400, of which the stock takes 2392817664 in one
slot. The boot loader says orange, SELinux is permissive, and vbmeta is signed with its checks on (flags 0). Its system.ini names a restore file
(`DANGBEI_HORSEPOPULAR_DH13A.bin`) that nobody offers. Without a way back nothing is written to the stock.

What an installation without that file would need, thought through and not built: the stock stays whole in its own half until the first update of Lumen writes there
([DESIGN.md](../../vendors/xgimi/apps/live-installer/DESIGN.md), section 5), and the image (627052544 bytes in beta 4) fits beside it.
1. **No updates**, so nobody ever writes into the half of the stock, and the installer leaves its vbmeta as it is (step 10a is there for updates alone).
2. **A way back that a person can ask for.** Today only a first start that never completes goes back (`lumen_ota.sh escape`). A Lumen that starts and is of no use has no entry for it, and the user's data goes with it either way.
3. **Proof on a unit that can be lost.** Only the partitions of half a were in the dump, so nobody knows whether those of half b that the installer never writes are the same. The boot image, the vendor partition and the boot loader serve both halves: if one
   of them is damaged, neither system starts, and no file can repair it.
Until 2 is there and 3 has been done, this model stays with Lumen OS Live.

Not known until somebody starts it again: whether a person near the lens is seen under Lumen, and whether the picture, the motors and the sound do what the tables say. The
Lumen HDR module stays off, because its driver build was never tried here. A wireless speaker has a volume key of its own in the stock (`xgimi_wlspk_volume`), which Lumen does not send.
