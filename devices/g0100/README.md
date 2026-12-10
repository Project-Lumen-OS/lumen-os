# XGIMI X50 Ultra Max (g0100)

Model G0100 (`ro.boot.xgimi.modelname`), product Product_dianamax, stock restore file `XGIMI_HORSEPOPULAR_XR03E.bin`.
The same XGIMI firmware build as the X50 Ultra (devices/g0111): the stock zip and `.bin` of XR03E and XR04E are the
same files at 1.2.54 and 1.2.64, so the partition layout, kernel, vendor and the blobs allow-list are the X50 Ultra's.
What differs is only the per-model config of the light path (laser current tables, DLP controller image, FPGA image,
temperature tables) and calibration files: gsi-research/X50_ULTRA_MAX_RU.md.

- Image: the X50 recipe `devices/g0111/image/compose_x50.sh` with `X50_CODENAME=g0100` (identity `ro.lumen.device=g0100`,
  `ro.lumen.model=G0100`, the stock G0100 model properties), every APK and the platform set signed with the g0100 keys
  on the Mac (`~/.lumen-keys/g0100`, public certificates in `certs/`).
- Trial only (owner, 2026-11-11, kept for beta4 on 2026-11-13): the trial starts, the install from the trial gets the
  check and the dry run only (apps/live-installer `Revisions.G0100_LIVE = false`) until a dump of a real Ultra Max
  has been checked. The engine path is the X50 Ultra one (gsi-research/X50_INSTALL_OPEN.md). The computer installer
  has no profile for it.
- Light level (DisplayManager 6 / 7 / 152), iris (GmTvManager 199 / 200) and DLP dynamic black (172 / 174) as the
  stock tree has them (apps/LumenProjector `StockLight`, `Gmpf.stockGuard`, evidence in
  devices/g0111/research/LIGHT_ROWS_STOCK.md). No ambient light getter, no laser current call.
- `app/*.layers`: the same recipes as devices/g0111/app.
- Published (2026-11-11, pre-release, public repo Project-Lumen-OS/lumen-os): `x50max-1.0.10-beta1`, image
  `lumen-os-x50max-1.0.10-beta1-nogms-system.img` sha256 4374b14ae2a0ef203bae0ed7e3114eed5f743ab11486a4cc2b16a852d90e39ec
  (build lumen-x50max-1.0.10-beta1-202611111759), channel manifest `x50/update-x50max-beta.json` (+ .sig, OTA key of g0100).
- Stock v1.2.54 (2026-11-11, most Ultra Max owners have it; gsi-research/X50_FW_1254_RU.md, official FULL OTAs of both
  versions compared file by file): same kernel and config, boot ramdisk, gsid, vendor init, SELinux and fstab as v1.2.64.
  Differences the image handles: the gmpf hash ecadd76e (v1.2.64's table without DisplayManager 217..223; every call of
  ours is in it), accepted only on v1.2.54 (`org.lumen.hal.HashRule`), and the eye-protection pair nativeui + gmpf ndk,
  allowed by its own sha256 only on v1.2.54 (`alt=` lines of `devices/g0111/image/x50_blobs_allow.txt`). Since
  `x50max-1.0.10-beta2`; registry vendor_firmware v1.2.64 v1.2.54.
