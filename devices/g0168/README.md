# XGIMI RS30 Pro 高亮版 (G0168): Lumen codename g0168

Status (2026-12-15): trial images only (`rs30prohighlight-tN-net`, released as `rs30prohighlight-<version>`, Lumen OS
Live), trial only. Nothing has been written to any RS30 unit and no image has run on a G0168 yet.

## Identity
`ro.boot.xgimi.modelname` G0168, `ro.product.name` Product_athena35pro (xgimiconfig `system.ini` UpdateBinName XR04C2),
`ro.product.device` horse_popular, board mt5877 / mt9681, 32-bit userspace (armeabi-v7a only), VNDK 34. First stock
read: five Lumen Installer reports of two units on stock v1.2.5 (a user report 2026-12-01 to a user report 2026-12-15: built
2026-11-12 17:38:12 CST, branch MT9681_YDN3.5_2-3Q_MP_20260729, kernel 5.15.192 g556dfa37d275, remote
B872C_CY07_CY_V1.0.5). The image says `ro.lumen.device=g0168`, `ro.lumen.model=G0168`; its own keys live in
`~/.lumen-keys/g0168` (Mac only), the certificates in `certs/` and `installer/certs/rs30prohighlight/`.

## The G0170 build
G0168 runs the XGIMI build of the RS30 Ultra 高亮版 G0170, not a build of its own: the same build.date.utc, vendor
fingerprint (xgimi11121735), kernel and interface hash. Its official file XR04C2.bin is the XR07C object of the same
folder (`MTK9681/athenathirtyfivepro/MTK9681_DOHKO_1.2.5_20261112-171555`, one ETag), and its FULL OTA
`XGIMI_HORSEPOPULAR_XR04C2_FULL_V1.2.5.zip` (sha256 1205615706a20144dd05117e3c3f0d83264e1f2b63929a9705f0c32a04dae069,
read on build-host `~/devices/g0168_mt9681/fw_v1.2.5`) has the G0170 images: boot 647af2bd, vendor cd733f4e, the gmpf
library hash 09e5998d with the G0170 code table (`devices/g0170/research/aidl_codes_v125.tsv`, 0 rows differ), the
newsettings APK 6.03.06.03 (497c931f). So this model is the G0170's data with its own identity: the RS30 recipe
(`devices/g0155/image/steps.tsv`), the stock kernel of the G0170 dump (`var.DUMP`), the X50 family apps under its own
recipes, the gmpf hash rule of the G0170 (`GmpfModel.G0168`).

## Its own data
- Settings tree `settings_tree_product_athena35pro`: the G0170 tree `athena35ultrahl` node for node but four nodes:
  the colour temperature `image_mode_4_color_temp_athena35` (the same vendor values 0, 16, 24, 17; 17 named balanced as
  on the G0155, warm on the G0170: `ModelMenu.G0168`, `menu.json`) and the keystone nodes `auto_keystone_ak3`,
  `projection_area_self_adapt`, `curtain_projection_self_adapt` without `_diana` (the same Lumen rows). The single
  iris, motion compensation without the original frame and the rs30 line rows are the G0170 ones.
- Model props (`image/g0168_model_prop.txt`): the G0170 file but its product name and unique id, and no
  `dalvik.vm.usap_pool_enabled` line.
- xgimiconfig `G0168/`: the same hardware kinds as the G0170 (aperture type 4, ToF type 10, camera type 6, pan-tilt 2,
  tilt-shift, zoom control 6, HumanDetect SOURCE_MODE 4, dynamic black type 3) with its own calibration (motor steps,
  laser currents, EDIDs, white balance); feature.xml: every key Lumen reads equals the G0170 one.
- Picture database `G0168/pq/xgimipq.db` (its own file, sha256 ffaa1ff2): the iris rule Lumen reads (row 5: no iris
  but f/2.0 in picture modes 5, 25 and 40) as on the G0170, so the same light rows (`StockLight.RS30_SINGLE_IRIS`).
  It lacks the G0170 row 7 (a picture mode 5, 25 or 40 refused while the iris is not f/2.0), which Lumen reads on no
  model, and its lumens_mode / lens_mode links differ (rows 91, 92, 210, 220, 221): the vendor's own light mode.
  Rainbow reduction, picture hold and iris light rows: `devices/_menu/stock_anti_rbe.tsv`, `stock_pq_hold.tsv`,
  `stock_iris_light.tsv`.

Needs a live check on a unit (not provable from the package): the iris values on the wall, the zoom, shift and
pan-tilt rows with its own motor ranges, the B872C remote, the wall colour camera.

## Trial only
As the G0170: the computer installer's profile writes nothing to it, no OTA, no release channel; the in-trial installer refuses the
RS30 codes (`LumenDsuInstall` Profile.refusal). Lumen Installer starts the published trial from the catalog.
