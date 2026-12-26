# XGIMI TITAN Noir Max (h0063)

Model H0063 (`ro.boot.xgimi.modelname`), product Product_dianahymax, stock update file `XGIMI_HORSEPOPULAR_XR03EOS.bin` (overseas, `xgimiconfig/H0063/system.ini`).
The overseas X50 Ultra Max (g0100) on the X50 firmware line: one XGIMI build carries every model of the line
(`xgimiconfig/<model>` and `xgimimodelname/<model>` chosen at boot), the official overseas FULL OTAs XR03EOS V1.2.54 and
V1.2.99 have the X50 kernel, kernel config, boot ramdisk, fstab, boot HAL, super group and partition list
(the design notes). Its `HumanDetect.ini` is the G0100 file (detection process hd_server2).

- No unit was ever read. Own keys `{keys}/h0063`, public certificates in `certs/` (platform, OTA, APEX `certs/apex`).
- Which stock versions Lumen OS Live starts on and where it may be installed for good is in `[release]` of `model.toml`. The image has the
  shared updater as the X50 does: wire id `titanmax`, channel `update-titanmax-test.json` on the tag x50.
- Image: the X50 family recipe (`image-plan/layer/recipes/x50.tsv`) with this model's identity
  (`vendors/xgimi/lines/x50/image/x50_prop.txt`, one text for the whole line, and `image/h0063_model_prop.txt` = the stock H0063 file by the rule of `tools/devices/model_props.py`). No tool names
  this model.
- Every other image is refused on it by the install for good (`vendors/xgimi/apps/live-installer`), whose table is made of `[release]`.
- HAL: the X50 apps and allow lists unchanged, `org.lumen.hal.GmpfModel` row with `GmpfHash.TITAN_RULE` (the X50 rule plus
  the v1.2.99 hash ad74d059 on exactly v1.2.99). The v1.2.99 table `devices/h0062/research/aidl_codes_v1299.tsv` is the
  v1.2.64 table plus 20 appended methods, none of them ours. Blobs: set `x50-v1264-c` (the v1.2.99 eye-protection pair).
- Menu: `menu.json` follows the stock tree (product dianahypro, the Max tree dianahymax is the same bytes): the X50 Ultra Max's rows with the light level, the iris and the DLP dynamic black (`StockLight`, the stock tree has them), picture
  modes standard / movie / sport / Filmmaker / ISF day / ISF night / performance (`vendors/xgimi/lines/titan/hal/picture_modes.tsv`).
