# XGIMI TITAN Noir (h0061)

Model H0061 (`ro.boot.xgimi.modelname`), product Product_dianahy, stock update file `XGIMI_HORSEPOPULAR_XR06EOS.bin` (overseas, `xgimiconfig/H0061/system.ini`, `DeviceShowName = "TITAN Noir"`).
The smallest model of the overseas TITAN Noir line (XGIMI: TITAN Noir 4800 ISO lumens with 30 laser chips, Noir Pro 6000 with 40,
Noir Max 7000 with 50) on the very XGIMI build of the TITAN Noir Pro (devices/h0062) and Max (devices/h0063): the official
overseas FULL OTAs XR03EOS V1.2.54 and V1.2.99 carry `xgimiconfig/H0061` and `xgimimodelname/H0061` next to H0062 and H0063,
and the download server gives the XR06EOS file of V1.2.99 with the same size and ETag as XR03EOS and XR04EOS. Evidence and the
config folder comparison: the design notes.

- No unit was ever read. Own keys `{keys}/h0061`, public certificates in `certs/` (platform, OTA, APEX `certs/apex`).
- Which stock versions Lumen OS Live starts on and where it may be installed for good is in `[release]` of `model.toml`. The image has the
  shared updater as the X50 does: wire id `titannoir`, channel `update-titannoir-test.json` on the tag x50.
- Image: the X50 family recipe (`image-plan/layer/recipes/x50.tsv`) with this model's identity
  (`vendors/xgimi/lines/x50/image/x50_prop.txt`, one text for the whole line, and `image/h0061_model_prop.txt` = the stock H0061 file by the rule of `tools/devices/model_props.py`; the stock file
  is the H0062 one with product dianahy).
- Same as the Pro: feature.xml, keypad.ini, the eye detection file `xlab/HumanDetect.ini` (only its own path differs:
  detection process hd_server2), the HDMI port map, the newsettings tree (`settings_tree_product_dianahy` is res/FP.json, the
  same bytes as dianahypro and dianahymax).
- Own: the light engine tables (`dlp/dlp.ini`, `dlp01.ini`, `dispcomm.ini`), no `dlp/FlashImage.img` and no `dlp/cali`
  per colour space calibration LUTs, calibration files, EDID files, temperature control tables, and the stock default light
  level 3 (`env/CustomerEnvTbl.xml` prepare_env_lumen_level, the Pro 2). None of these is a Lumen setting.
- Every other image is refused on it by the install for good (`vendors/xgimi/apps/live-installer`), whose table is made of `[release]`.
- HAL: the X50 apps and allow lists unchanged, `gmpf_hash = 'titan'` (`GmpfHash.TITAN_RULE`) (one build with
  the Pro). Blobs: set `x50-v1264-c` (the v1.2.99 eye-protection pair).
- Menu: `menu.json` = the Pro's rows (the same stock tree and feature.xml), picture modes `vendors/xgimi/lines/titan/hal/picture_modes.tsv`.
