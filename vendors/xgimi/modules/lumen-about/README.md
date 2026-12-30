# lumen-about: the XGIMI side in Settings > About

Users find their XGIMI model code, the XGIMI firmware the projector came with and the way back to the XGIMI system
in the system Settings About page (Settings > System > About). No model code: what a
model has is data (its own config on the projector, its rows in Lumen Installer's catalog).

## Rows of the About page

TvSettings' About page (`AboutFragment` with the patch `lineage/patches/settings-fixes/0002`, which every base has) asks the provider
`content://org.lumen.about` (method `rows`, `AboutProvider`) and adds the rows it gets right after Model, as plain
stock rows. Without the provider (an image without this module) the page stays as it was.

| row (in this order) | value | source |
|---|---|---|
| Model code | G0082, G0130, H0062 ... | `ro.boot.xgimi.modelname` (set by the boot loader), else `ro.xgimi.modelname` |
| XGIMI firmware | V6.15.62 from 2026-03-25 | `ro.vendor.build.version.incremental` (the XGIMI vendor Lumen OS runs on, the version the unit came from) and the date of `ro.vendor.build.date`; on the XGIMI system itself `ro.build.version.incremental` and `ro.build.date` stand in when the vendor ones are hidden |
| Startup firmware | 01.01.260325 | `ro.bootloader` (the MediaTek boot loader's version), only in the form NN.NN.NNNNNN: HB's 123456789 and Play 6's 20170621 are placeholders |
| XGIMI interface | GMUI 6.17.200.03 | `ro.xgimi.gmui.version` of the vendor (Titan's `overseas_` prefix dropped), what the stock settings show as GMUI |
| MediaTek platform | t-apollo-mp-2101-cnu-mt9681-55-001-112 | `export VERSION :=` of `/vendor/etc/version.txt` |
| DLP controller | TI DLPC8455, firmware 9.4.128 (else Texas Instruments, firmware 11.4.16) | the part from the model's `dlp_controller` in the registry (the table `assets/lumen_about/dlp_parts.tsv` on Lumen OS, the catalog row in Lumen OS Live, below), only where a published fact names it; else the maker, when `DlpType` of `/mnt/vendor/xgimiconfig/<model>/dlp/dlp.ini` is a TI value of the enum in that file's own comments; and `DlpFlashImageVersion` of `dlp/DlpFlashImageInfo.ini` (the controller image the XGIMI firmware carries) |
| FPGA | 160T, firmware 1.3.5.8 | `extFPGAType` of the same dlp.ini, named by its comments (`E_FPGA_DEV_TYPE_*`), none for type NONE; the firmware from the projector HAL (below) |
| Remote | B940D, firmware 1.0.3 | `persist.xgimi.rc.version` (XGIMI's Bluetooth service stores the remote paired last: model, then `_V` and its firmware) |
| Wi-Fi | MT7920, firmware 20260205002547 | `vendor.wlan.firmware.version` (the MediaTek Wi-Fi firmware: chip and build stamp) |
| Google services | On or Off | `sys.lumen.gapps`, what the reader of the add-on has set at the start. The row is there only on an installed system with `ro.lumen.gapps.place=data` (the Play 6), whose user adds and removes them there: it opens the page of the image's installer app (`GoogleServicesActivity`) |
| Back to the XGIMI system | the stick file name, else "With the XGIMI recovery USB stick" | opens the screen below |

The same rows (`AboutRows.versions`, model data none, all in `FirmwareParts` and `LightEngine`) make the card Firmware
versions of Lumen Installer on the XGIMI system, plus Android with its security update (`ro.build.version.release`,
`ro.build.version.security_patch`) and the kernel (uname release, version part only), which the About page lists on
its own. Lumen Installer takes the plain classes and the texts through a list of the files (no
copy) and looks a text up by its name (`lumen_about_<rowtext>`). On the XGIMI system an ordinary app reads all of it:
every dumped stock firmware boots with SELinux permissive and the config files are o+r (`test/models/stock_app.tsv`
also lists what each image's policy would hide if one ever boots enforcing: those rows then simply stay away). No
version of the MCU, keystone or focus motor, picture engine (PQ) or audio processor is readable without a factory
call: the stock firmware names none in a property or a readable file, so no row. Per-model rows from the dumps:
`test/models/` and `AboutTest.everyModelFromTheFilesOfItsStock`.

A unit without a model code gets no rows. The firmware row is left out when the vendor names no version. The DLP
controller and FPGA rows (`LightEngine`) are left out when the model's config does not name them.

The DLP controller's part number is never read from the unit (a TITAN Noir Max user, 2026-11-30: About and Lumen
Installer said TI DLPC8445 on a DLPC8455). `DlpType` is the vendor's driver, one value for several chips: every
MT9681 and MT5877 model says 13 (`EN_DLP_TI8445`), the X50 Ultra and TITAN lines on the DLPC8455 and the AURA 3 on
two DLPC8555 alike; the panel files of the same folder even say `DLPC6540`; the DLP image names TI's `DLPC84xx`
application (`dlpc8430_app`), and no stock file, property or vendor library names DLPC8455 or a DMD. Nor does the
chip get asked: TI's controllers answer `Read Controller ID` (40h) and `Read DMD ID` (41h), but the stock vendor
library of every family (X50/TITAN, RS30, MIRA, Z9X, HB) never sends them; its only ID read is the DLPC343x `D4h` that
picks DLPC3439 or DLPC3440 for older DlpType values, there is no DLP kernel driver, property or node, and the only way
to send an arbitrary command is the vendor's debug command (`dlpDebug`), which Lumen never calls
(the working notes, call sites of every stock `libxgimi.so`). So the part comes, as the
LAST fallback, from a published fact of the model, the key `dlp_controller` of its table `[device]` (`devices/<c>/model.toml` or the
file of its family, the evidence in its comment, `2 x` for two chips). It reaches the code only as data, the code names no
model: the task `modelTables` makes the module's table `assets/lumen_about/dlp_parts.tsv` of the keys
(a line per model code, code TAB part), which the About page reads through `DlpParts`; Lumen OS Live on the XGIMI system does not take the table, the same key reaches it in its
model's row of the signed catalog (`dlp_controller`, written by `CatalogueMaker.kt` in `release`, read from 1.0.14
on). Every other model shows the maker, Texas Instruments, which the enum names. What the chip does report is its firmware: the controller firmware comes from the chip (below), the
image info file is only the fallback.

| model | controller shown | evidence |
|---|---|---|
| X50 Ultra G0111, Ultra Max G0100 | TI DLPC8455 | XGIMI launch 2026-04-29: TI's 0.47 inch SST DMD DLP473TE; TI DLP473TE datasheet: only with the DLPC8455 (or two DLPC8555); the unit's image is the single DLPC84xx app |
| TITAN Noir H0061, Noir Pro H0062, Noir Max H0063 | TI DLPC8455 | XGIMI spec: 0.47 inch DMD (SST), the overseas X50 Ultra line, the same images (9.4.x, 9.3.x); XGIMI's TITAN Noir Max review names the DLPC8455 |
| AURA 3 Max G0104 | 2 x TI DLPC8555 | XGIMI's AURA 3 product sheet: 0.47 inch SST DMD, dual DLPC 8555 |
| MIRA 4K G0109, 4K Pro G0110 | Texas Instruments | XGIMI spec: 0.39 inch DMD, TI pairs its DLP391TP with the DLPC8445 or DLPC8445V: not one part |
| RS30 line, Z9X, Z9X HB, RS 20 line, Play 6 | Texas Instruments | no published DMD or controller |

From the firmware dumps (2026-11-18): controller firmware Z9X HB G0148 6.12.12 (G0130 6.9.4), X50 Ultra G0111
9.4.128, Ultra Max G0100 9.3.128 to 9.3.130, TITAN H0062 9.4.4 to 9.4.7 and H0063 9.3.51 to 9.3.63, RS30 Ultra Max
G0155 11.4.16 (Z9X G0082 and TITAN H0061: no flash image file); FPGA 160T on the X50 and TITAN lines, PH1A400 on the
RS30 Ultra Max; Play 6 G0058 `DlpType = 9` (`EN_DLP_TI3436`, the driver again). Not read live yet: whether each image's SELinux policy lets the app read `dlp/` (like `system.ini`, the
rows simply stay hidden when it does not). The stock settings app shows none of this: its system info screen has no
DLP or FPGA row, and the only getter of a device version is a factory call, which Lumen never makes.

FPGA firmware: the projector HAL's display service answers `getDlpImageVersion`
(DisplayManager code 37, `DM_GET_DLP_IMAGE_VERSION` of `vendors/xgimi/hal/mt9681-aidl/calls.tsv`, the same code in every AIDL
model's table) with the light engine line, `CRISubType:255,ext-fpga version:1.3.5.8 flash version:9.4.128` on the
X50 Ultra G0111 v1.3.38 (read 2026-11-21 as uid shell). It is the line the stock factory app takes its FPGA version
from (the text after `fpga version:`); the stock settings show it nowhere. The installer asks it once per start, only
when the model's dlp.ini names a TI controller or an FPGA, as an ordinary app (every stock firmware runs SELinux permissive), and waits
at most 1.5 s; `LightEngine.withChipVersions` takes only a version that follows the words `fpga version:`, else the
row keeps the type alone. The same line carries the controller's own firmware: the vendor's `Dlp8445Chip::GetDlpVersion`
asks the chip (TI `Read Flash Version`, 48h) and writes its answer after `flash version:`. It replaces the version of
`DlpFlashImageInfo.ini`, which is only the image the vendor would flash: on the Z9X HB G0130 the file says 6.9.4 while
the chip runs 6.13.7 (`CRISubType:-1,ext-fpga version:NULL flash version:6.13.7`, read 2026-11-30). So the line is
asked for every model whose config names a TI controller or an FPGA (DisplayManager 37 is `getDlpImageVersion` in every
AIDL table: X50, RS30, MIRA, HB); the Z9X has no AIDL display service and keeps the file's version. The About page of Lumen OS shows it too: the projector app that carries this module answers
`AboutHost.dlpImageLine` from its own HAL transport (`Gmpf.dlpImageVersion`, allowed in
`vendors/xgimi/hal/mt9681-aidl/calls.tsv`), the provider waits at most 1.5 s, and an app whose `AboutHost` has no such line (the gmpf adapters) keeps the FPGA type alone and the file's controller firmware. Models whose config names an FPGA: X50 Ultra G0111, Ultra Max G0100, G0112, TITAN
H0061 to H0063 (160T), RS30 Ultra Max G0155 (PH1A400). The firmware is read live on G0111 and (the controller only) on the Z9X HB G0130.

## Back to the XGIMI system

`XgimiSystemActivity`: model code, XGIMI firmware, the exact file name the stick needs and, when the catalog knows
it, the official XGIMI file for this model and firmware (version and size in bytes). The QR code is always the restore page of
lumen-os.net at this model (Russian for ru, uk, be, kk), which has the file and every step, the empty `factory.txt` too. It only shows facts, nothing on the
projector changes: the way back stays the XGIMI recovery USB stick, Lumen OS itself never switches back.

- File name: `UpdateBinName` of `/mnt/vendor/xgimiconfig/<model>/system.ini` (what the stock boot loader looks for),
  else the catalog's `restore.file` of the model (an image whose SELinux policy keeps the app off that file).
- Official file: Lumen Installer's signed catalog (`catalog-v2.json` + `.sig` on the release `index` of
  Project-Lumen-OS/lumen-installer, verified with the list certificate `assets/lumen_about/index.x509.pem`, the same
  file as in the app itself). Each model entry may carry
  `"restore": {"file": NAME, "files": [{"stock": "v6.15.58", "version": "v6.15.62", "size": N, "url": URL}]}`, made
  by `WayBack.kt` in `release` from the keys `restore_files`, `restore_names` and `restore_stock` in the table `[catalog]` of `devices/<codename>/model.toml`. A row is used
  only when its address is on XGIMI's firmware server and ends in the stick name, when that name is the one the
  unit's own config names and when its version is not older than the unit's firmware: the stick may refuse a file
  older than the projector's firmware (XGIMI's anti-rollback). The generator keeps the same rule: each stock goes back
  with its own version, with a newer official one only when its own has no file, never with an older one. The last verified copy is kept in the app's files (offline), a newer one is read when the
  screen opens; an older one never replaces it. The read (`CatalogHttp`) goes over the one request of
  `apps/core/lumen-download` (`HttpRequest.request`): GitHub's redirect is followed by hand, and the switch "No
  contact with Lumen servers" is asked before every connection, the first address and each hop.

| model | stock -> official file (`[catalog]` of the model) |
|---|---|
| G0082 Z9X | V6.15.19 -> V6.15.19, V6.15.58 and V6.15.62 -> V6.15.62 (`XGIMI_HORSEPOPULAR_XR03D.bin`, V6.15.58 is only in XGIMI's debug tree) |
| G0130 HB | V6.16.24 -> V6.16.24, V6.17.12 -> V6.17.12 (`XGIMI_GOATELEGANT_XR03D.bin`) |
| G0148 HB, G0118 | V6.17.12 -> V6.17.12 |
| G0058 Play 6 | V1.7.116 -> V1.7.116, V1.8.127 -> V1.8.127 (`XGIMI_DRAGONHEALTHY_XN03C.bin`) |
| G0066 Play 6e | V1.7.116 -> V1.7.116 (`XGIMI_DRAGONHEALTHY_XN03D.bin`) |
| G0080 Play 6 Speed | V1.1.10 -> V1.1.10 (`XGIMI_DRAGONHEALTHY_XN03C01.bin`) |
| G0111 X50 Ultra | V1.2.54 -> V1.2.54, V1.2.64 -> V1.2.64 (`XGIMI_HORSEPOPULAR_XR04E.bin`) |
| G0100 X50 Ultra Max | V1.2.54 -> V1.2.54, V1.2.64 -> V1.2.64 (`XGIMI_HORSEPOPULAR_XR03E.bin`) |
| G0155, H0062, H0063 | none known yet: the stick name from the unit, the guide's QR code |

V6.17.18 of the HB has no row: the address of its official file is not known, and an older file is never offered. The screen shows
the stick name and the guide there.

The published catalog carries these rows once it is built and signed again (until then the screen shows the stick
name and the guide).

## Wiring

Every projector app of XGIMI has it (`vendors/xgimi/app/LumenProjector.common`). It brings the provider (authority
`org.lumen.about`, exported, read only), the address of the last row (exported: TvSettings opens it) and the page of the menu, and the start of
each adapter installs them (step About). Texts: `res/values*/lumen_strings_about.xml`, 18 files.

## Tests

`./gradlew :lumen-about:check`: XgimiFacts (properties,
firmware forms, system.ini forms), the rows, the catalog (signature, frame, size cap, official addresses, version
mapping, which copy is kept, the published catalog with the real certificate in `test/live/`), WayBack. The catalog side: `WayBackTest` in `release`.
