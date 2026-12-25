# X50 family on the arm64 base of this tree: parity proof (stage 10)

> A record of 2026-12: what one test build of that day differed in from the published one. The tools and files that it names are those of that day.
> How two images are compared today is in [BUILD.md](../../../../docs/BUILD.md).

Since 2026-12-25 the recorded base `arm64` (source key ab9d44c1) has the whole list of patches of `lineage/bases/sets.toml`, so the fixes of
Settings, "Open with" and the install dialog are built into its packages and no step of the image puts them there any more.

The X50 recipe (`image-plan/layer/recipes/x50.tsv`) serves X50 Ultra (G0111), X50 Ultra Max (G0100), TITAN Noir, Noir Pro and
Noir Max (H0061-H0063) and, without its XGIMI capability, JMGO KD11CN. Against
the current published X50 beta: `x50-1.0.10-beta29` (G0111, public image with updates). Method as RS 20:
`tools/build/manifest.py` over both images mounted
read-only, then every differing row explained here as intended or fixed.

The new image: G0111 `x50-1.0.10-beta30` (public kind with updates; a TEST build, never published) built 2026-12-07 on
the base 355de161 (`lineage/bases/arm64`, source key 5dc2908b), image sha256
d9e7a3fa6376d05d, 6448 entries; `verify.py` OK on the staged tree and on the image (own APKs: 16 this tree's build,
1 prebuilt, 0 kept base copies; platform set g0111, 50 signed files, 0 on the Z9X platform key; the two HAL apps with
their exact calls).

## The result in one table (beta29 -> the new image)

| rows | count | verdict |
|---|---|---|
| same (path, type, mode, owner, label, sha256) | 5587 | - |
| changed content, same path/mode/owner/label | 860 | intended, below |
| changed mode, owner or SELinux label | 0 | - |
| added | 1 | `lost+found` of the ext4 base |
| removed | 33 | intended, below |

Changed content: the LineageOS build of 2026-12-07 instead of 2026-10-03 (640 .so, 38 APKs incl. the platform set,
odex/vdex/art, 19 APEX + 16 CAPEX, SELinux and vintf files), this tree's builds of the Lumen apps (the APKs of beta29 came
from the tree of 2026-12-06), and the Lumen files of the XGIMI arm64 layer (`image-plan/layer/parts/arm64_layer.tsv`, the
same files and verdicts as on the RS 20): `xgimi_compat.rc`, `z9x_{adb_net,bootinfo,diag,speed,trapezoid,gapps}.rc`,
`z9x_bootinfo.sh`, `gapps_allow.txt` (+ the SPDX line only), `z9x_diag.sh` (the tree file + SPDX, then the X50 edit:
`x50_diag` check OK), `z9x_uires.sh` (the Z9X 1.1.0 script, lane off), `privapp-permissions-z9xhome.xml` (the list Home
really holds; no effect, Home is platform-signed), `z9x-home.xml` (comment), `z9x_base.rc` (`vendors/xgimi/image/always_on.rc`:
+ SPDX and the AVRCP absolute volume default `persist.bluetooth.disableabsvol=true`, the value the X50 prop file
already sets, plus the user switch `persist.lumen.bt_absvol`), `z9x.xml` (`platform/image/etc/sysconfig-nogms.xml`:
+ the screen mirroring sink started from the first boot, which `lumen-cast.xml` already did).

The 9 X50 remote layouts the power-key edit touches (`Vendor_000d_Product_38{38,40,41,42,43}.kl`,
`Vendor_1d5a_Product_c081.kl`, `Vendor_26e3_Product_af02.kl`, `Vendor_3697_Product_000{1,2}.kl`) are now the tree's
`vendors/xgimi/image/keylayout` files with the X50 edit (x50_power_keys check against the staged inputs: OK) instead of
the 1.0.9 copies with that edit. Differences = the tree's newer layouts, the ones the RS 20 and Z9X 1.1.0 images ship:
the BT remotes' second power key (scancode 185) as the remote power key (as 113), the RS30 remote's two custom keys
(135, 136: `MACRO_1/2`, the Remote buttons setting), the af02 remote's MENU as the gear held (was `ALL_APPS`), and
comment text. Intended (one remote layout set for every XGIMI image); not tried on a unit.

## Removed (33)

- `LumenBridge{AirPlay,Home,Setup,TvInput}` with their oat folders (24 rows): the 1.0.8 data bridges, read by nothing
  (the Z9X 1.1.0 drops them; `lumen_checks.py` refuses them), `Z9xDeviceConfigOverlay.apk` and `Z9xFrameworkKeysOverlay.apk`
  (main's remove.txt already took them out after beta29: an earlier change; their values are framework defaults /
  X50PowerOverlay), `system/etc/empty_dir` (a 1.0.9 tar leftover), the LineageOS setup wizard's and updater's privapp
  lists (their apps were gone in beta29; `platform/image/debloat.tsv` removes list and app together).
- `z9x_audio.rc` + `etc/xgimi/audio_policy_engine_stream_volumes.xml`: the 1.0.9 click-volume copy, a copy of the Z9X
  vendor's stream volumes (equal to the X50 vendor's file except the two "system" refs on MM) bind-mounted over the
  vendor file. The tree dropped this copy for every model (ChipVolumeTest "no copy left", the Z9X 1.1.0 recipe removes
  it): the X50 now uses its stock vendor curve for UI clicks. Intended; the one user-visible change of this list
  (key clicks at low volume may sound louder than on beta29), not tried on a unit.
- `z9x_power_cec.rc` + `etc/xgimi/z9x_power_wake.sh`: the Z9X CEC wake reason helper; only the Z9X projector app's
  `cec/CecPolicy` reads it and X50Projector has none (`tools/devices/test/wake_helper_test.py`), so on the X50 it never
  ran. It moved to `image-plan/layer/recipes/z9x.tsv` with the other Z9X HIDL line files the X50 family must not
  have (the ACK-only native UI fifo reader, the Z9X OTA gate, the Z9X blobs list, the Z9X projector permissions). The
  plan of a model says that it has none of them, and `verify.tsv` asks for the fifo reader once more, because the eye
  protection rests on it. Since 2026-12-11 no image has the wake helper (the vendor's own `setCecWakeUp` and
  `getWakeUpSource` do its work, as on stock).

## build.prop (every key of the three files)

Equal but for the identity stamps of the new base and build (`ro.build.date*`, `*.version.incremental` =
eng.root.20261207.100552.x50.<v>.<bid>, fingerprints, description, host, `ro.lineage.*`, `ro.modversion`, the version
rows of beta30, `ro.lumen.base_build_id=lineage-21-gsi_tv_arm64-5dc2908bbf83`) and the same three system_ext lines as on
RS 20: `ro.adb.secure=0` / `persist.sys.usb.config=adb` stay the GSI's there while the product file (read last) keeps
`1` / `none` as before; `ro.setupwizard.mode=DISABLED` (no reader: the setup wizard is removed); `ro.product.system_ext.model`
keeps the GSI name (Build.MODEL comes from the product file). Every Lumen row the 1.0.9 image carried (`ro.z9x.*`,
memory killer, dex2oat threads, Bluetooth class and absolute volume, UI resolution cap, TV characteristics) is a row of
the one prop file of the line now (`vendors/xgimi/lines/x50/image/x50_prop.txt`).
The image check's ART rule (no ART property may differ from the base) lets the four dex2oat thread rows through and
holds each to its value instead: they only set how many cores compile apps.

## Swaps that are base patch sets now, signing

- services.jar (stock eARC link) and the Wi-Fi APEX with its odex/vdex: beta29 swapped copies in
  (`framework = 'z9x'`, `built=`); the base builds the patch sets `hdmi` and `wifi` itself.
- Platform set: re-signed on the model's key by `tools/devices/sign_device.py` (one `lineage/bases/arm64/image/sign.conf`
  for every family on this base) instead of `sign_x50_base.py`; the platform APKs the debloat then removes are allowed
  to be gone (`gone-ok`). The four APEXes with a platform APK keep the base build's module keys (as RS 20, RS30, HB,
  Play 6); beta29's containers were on the model's APEX certificates, so the `apex-certs` rule of `verify.tsv` went.
- The boot animation is the shared zip over LineageOS's (beta29: over the 1.0.9 member; the frame check against the base
  no longer applies, the suite `brand-brand` proves the zip itself).

## TITAN and the other models

Same recipe and layer; their prop files got the same rows (props.py apply OK on the base build.props for every one).
TITAN Noir Pro (H0062) `titanpro-1.0.10-beta22` (TEST build, never published) built 2026-12-07 from the
same tree on the same base, image sha256 9784ea83598357b9, 6448 entries, `verify.py` OK on the staged tree and on the
image. Against the published `titanpro-1.0.10-beta21`: 5587 same, 860 changed content, 0 changed mode, owner, label or
type, 1 added and 33 removed, the added and removed rows the same list as X50's above, and
the build.prop keys that differ are the X50 rows one for one (the identity stamps of the new base and build). Between
the two new images (G0111 and H0062) 55 rows differ, all of them the model's own signing (the platform set, the Lumen
apps, `otacerts.zip`, `plat_mac_permissions.xml`) and the model rows of the two build.prop files, as between beta29 and
beta21 (61 rows). Nothing was tested on a unit (rule): the first OTA from beta29 or beta21 to an image on this
base replaces many files (the LineageOS part is a new build).

## The base with the bt, settings and adb sets (2026-12-08)

`lineage/bases/arm64` also takes `lineage/patches/bt` (the every-model Bluetooth fixes), `settings` and `adb`; the base
was built again: image 7a3c9af3, source key d4580686, build stamp eng.root.20261208.165621 (the prop
files and `BASE_BUILD_ID` follow it). Against the base of 2026-12-07 (355de161, content manifests of both images):
6529 entries each, 0 added, 0 removed, 0 mode, owner or label changes. The build.prop rows differ only in the build
stamps and in system_ext (`ro.adb.secure=1`, no `persist.sys.usb.config=adb`, the values the product file already
set). The changed files are the Bluetooth APEX and TvSettings of the sets, the APEXes, jars and apps that carry the
build stamps, and native files whose bytes differ only in the GNU build ID or in the `__FILE__` path of generated
sources (the out folder is `../out` in this build and `/out` in the one before; a sample of 89 of the 710 changed ELF
files: 76 build ID only, 13 that path). The TvSettings dex is 3628c20b and the IntentResolver dex 800091eb: the
`tools/base_patch/patches.tsv` chains apply unchanged.
