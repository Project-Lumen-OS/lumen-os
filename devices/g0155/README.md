# XGIMI RS30 Ultra Max Flagship (G0155): Lumen codename g0155

Status (2026-11-12): TEST images only (`rs30-tN-net`), trial only. Nothing has been written to any RS30 unit.

Decisions (2026-11-12): Lumen OS reaches this model only as a trial, like the X50 (no computer installer, no
install for good); features exist in its menu only where its stock has them; the pan-tilt head, 3D and the 29 calls
new against the X50 come later. 3D is in the menu since branch quick-3d-x50 (the X50 calls, its five stock
modes).

## Identity
`ro.boot.xgimi.modelname` G0155, `ro.product.name` Product_athena35ultramax, `ro.product.device` horse_popular (as the
Z9X and the X50), board mt5877 / mt9681, stock v1.1.42 (built 2026-10-07), VNDK 34, slot `_b` live. The pair
(horse_popular, G0155) is its own registry entry with its own keys (`{keys}/g0155`) and image props
`ro.lumen.device=g0155`, `ro.lumen.model=G0155`.

## Image
- Base: `arm32` (`docs/BASE.md`), the one for a 32-bit vendor and a kernel with userfaultfd.
- Recipe: `image-plan/layer/recipes/rs30.tsv`. What the image of this model gets, row by row: `image-plan/layer/plans/g0155.tsv`.
- Signing: the rows of `rs30` in `image-plan/layer/signing.tsv` (`tools/sign/README.md`).

## Apps
LumenEyeGuard, LumenPowerOverlay (gear, its hold, projector keys and power), LumenProjector and LumenTvInput (org.lumen.tvinput,
the HDMI inputs behind the input, HDMI and game rows: the same tv.input AIDL HAL as the X50) under their own recipes
(`app/`), the same code as the X50: every HAL code they send is
proven against this model's stock table (`research/aidl_codes.tsv`); only the interface hash differs
(`org.lumen.hal.GmpfModel`). The menu profile `menu.json` offers only what the stock settings tree has
(the design notes), Performance (id 5) included behind the stock overheating warning (this model has no
Boost).

## Stock firmware: v1.2.28, v1.1.42, v1.1.78, v1.1.66
Its own build is v1.1.42 (the tester's dump = the official FULL OTA of folder `MTK9681_DOHKO_1.1.42_20261007-134216`
file for file, `research/stock_v1142.tsv`). XGIMI's updater then gives it the athenathirtyfiveultramax builds v1.1.66
and v1.1.78, one object for XR08C (this model), XR05C (G0171) and XR06C (G0169) per version (`research/stock_v1166.tsv`,
`research/stock_v1178.tsv`). Against v1.1.42 every input of the trial image is the same on both: the gmpf interface hash
3a8aa5e6 and its 1228 codes, the gmpf libraries and middle jar, the blobs set, vendor init, sepolicy and VINTF, the
kernel build (banner, config and size equal; the Image differs in the per-build module signing certificate),
framework-res, the model props, the remotes and vcontrol. What changed are vendor internals (the gmpf service,
libxgimi.so, the white balance, porting and MediaTek TV libraries, the Mali, Wi-Fi, MDLA and local dimming modules, PMU
firmware), the settings app (a PJLink node the menu does not offer) and fourteen files of xgimiconfig/G0155. One of them
decides a menu rule: feature.xml `support_vrr_only_at_top_speed` is true on v1.1.42 and false from v1.1.66 (VRR at any
game speed; the same xhplayer MutexManager and libxgimi rule read it). The game menu reads that key from the unit's own
file at start (`GameMenu.Io.vrrTopSpeed`, on this family `GameBridge.vrrTopSpeed`), so one image refuses VRR below Turbo on
v1.1.42 and allows it on v1.1.66 and v1.1.78, as each stock does; the profile's true is kept only when the file cannot
be read. The other files (xgimipq.db settings_t_chain rows 41 / 42 / 210, aperture.ini, the DLP dispcomm / disppatch /
dynamicBlack files, the temperature tables, the keypad MCU image, the edid20_non_hrr EDIDs with one extension block less)
are read by the vendor itself; Lumen only picks the EDID set (EdidModes) and reads the audio blocks of the unit's own
files. `vendor_firmware` lists them, each goes back with its own official XR08C.bin. Analysis:
the design notes.

v1.2.28 (built 2026-12-17, folder `MTK9681_DOHKO_1.2.28_20261217-140855`) is the next build of that project and again one
object for XR08C, XR05C and XR06C: XR08C.bin 2442924800 B, ETag 0285b02ac05255b83efb135f122bdd54. The inputs of the trial
image are the same once more, and feature.xml is the v1.1.78 file (`research/stock_v1228.tsv`). In xgimiconfig/G0155 the
files of the light engine, its colour and temperature tables and xgimipq.db are newer; the rows of that database that
Lumen depends on are there. The vendor image is larger, and the size budget of the system image follows it. No G0155 unit
was read on it: a G0171 with this build has the files of the official one. Decision of 2026-12-25: it is supported on every
model that it was made for, and is the recommended one here. v1.2.11 stays closed on this model, no unit was seen on it.
