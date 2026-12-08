# XGIMI RS30 Ultra 旗舰版 (G0169): Lumen codename g0169

Status (2026-12-07): trial images only (`rs30ultraflagship-tN-net`, released as `rs30ultraflagship-<version>`, Lumen OS
Live), trial only. Nothing has been written to any RS30 unit and no image has run on a G0169 yet.

## Identity
`ro.boot.xgimi.modelname` G0169, `ro.product.name` Product_athena35ultrafs (xgimiconfig `system.ini` UpdateBinName
`XGIMI_HORSEPOPULAR_XR06C.bin`: RS30 Ultra Flagship), `ro.product.device` horse_popular, board mt9681, 32-bit
userspace (armeabi-v7a only), dynamic partitions. First stock read: a Lumen Installer report of a unit on stock v1.1.66
(LR-GTYYD3, built 2026-10-21 03:26:58 CST, kernel 5.15.192, security patch 2026-06-05). Not a revision of the RS30 Ultra
Max Flagship G0155 (athena35ultramax, XR08C): another model of the same build line. The image says
`ro.lumen.device=g0169`, `ro.lumen.model=G0169`; its own keys live in `~/.lumen-keys/g0169` (Mac only).

## Stock: one build for the Flagship models
The athenathirtyfiveultramax project on the XGIMI CDN builds XR05C (G0171), XR06C (G0157, G0169) and XR08C (G0155) as
one object per version (the model chosen at boot):
- v1.1.66, folder `MTK9681_DOHKO_1.1.66_20261021-022104`: `XGIMI_HORSEPOPULAR_XR06C.bin` 2360939264 B (ETag
  13f9c2c74b626ce4dbc090eb8db6bdc4, the XR05C and XR08C object), `XR06C_FULL_V1.1.66.zip` = `XR08C_FULL_V1.1.66.zip`
  (one ETag 8b2f54859b897c283aaf8ddb7f50931a, md5 checked after download), unpacked on xgimi-llm
  `~/devices/g0169_mt9681/fw1166/u`;
- v1.2.11, folder `MTK9681_DOHKO_1.2.11_20261116-155115`: `XGIMI_HORSEPOPULAR_XR06C.bin` 2441351936 B (ETag
  63b9ece7e05776f63d1f5e813581780e, the XR05C object of the G0171 entry). The recipe takes the stock kernel from its
  boot.img (`model.toml` var.DUMP, var.KBOOT; sha256 b71d4bb4...6497, the G0171's).

## What it shares with the G0155 and the G0171
The G0155's data with its own identity, through the Flagship line file `vendors/xgimi/lines/rs30-flagship` (on the RS30
family): the same arm32 LineageOS base (`devices/g0155/image/BASE.md`), the same recipe (`devices/g0155/image/steps.tsv`,
this model's files and identity as `model.toml` vars), the same X50 family apps. Read from v1.1.66:
- settings tree `settings_tree_product_athena35ultrafs` = the `athena35ultramax` file (the line README);
- gmpf code table = `devices/g0155/research/aidl_codes.tsv` (0 rows differ), interface hash of the build GmpfHash.RS30;
- feature.xml = a link to the G0155 file of the same build (xgimiconfig G0169/feature/feature.xml): wall colour type 5
  with the ambient light card, rainbow reduction, the original frame (real_cinema_mode 1); its VRR at any game speed
  (support_vrr_only_at_top_speed false) is not in the profile yet (`menu.json` note: the menu guard's copy rule);
- xgimipq.db = a link to the G0155 database (rows 22 / 23 iris light, 47 / 48 rainbow reduction, row 5 per-key fields);
- camera.ini, panTilt.ini: the same links as the G0155 and G0171 (to the G0089 and G0114 files);
- every resolvable stock file of the blobs reader has the sha256 of the G0155 v1.1.42 set (`image/g0169_blobs_allow.txt`,
  its own set name g0169-v1211-a);
- the model prop file is the G0155 file but its product name (`image/g0169_model_prop.txt`, stock sha256 b7f06f04).
The optics files of its xgimiconfig folder (dlp, focus, HDR, ToF, keystone) differ from the G0155's; the vendor reads
them itself in stock and in Lumen OS Live alike. Its own: the model props, the hotspot name, the keys and the catalog row.

Needs a live check on a unit (not provable from the OTA): the remote, eye protection with the vendor's ToF detection,
the iris, zoom, shift and pan-tilt rows, the wall colour camera.

## Trial only
As the G0155: no computer installer profile, no install for good, no OTA, no release channel; the in-trial installer
refuses the RS30 codes (`LumenDsuInstall` Profile.refusal). Lumen Installer starts the published trial from the catalog
(`model.toml` [catalog]); each stock version goes back with its own official XR06C.bin.
