# HB line on the g0058 arm base of this tree: parity proof (stage 10)

> A record of 2026-12: what one test build of that day differed in from the published one. The tools and files that it names are those of that day.
> How two images are compared today is in [BUILD.md](../../../../docs/BUILD.md).

Since 2026-12-25 the line stands on the base of the RS30, the one for kernels with userfaultfd (`lineage/bases/arm32.toml`). It differs from
the one below in the collector that the boot classes are compiled for, in `libcodec2_vndk.so` (`lineage/patches/codec2`), and it has none of the
patches for the Play 6. So its Bluetooth library feeds SBC at 44.1 kHz by itself, and the image has no copy of it (`lib/hb_bt`) and no
bind over it any more. What follows is the proof of 2026-12-08.

The HB recipe (`image-plan/layer/recipes/hb.tsv`) builds the one image of the Z9X HB line: G0130, G0148 and G0118
(`vendors/xgimi/lines/hb/hb.toml`). Against the current published HB beta: `hb-1.0.10-beta37` (public image with
updates). Method as RS 20 and X50:
`tools/build/manifest.py` over both images mounted read-only, then every differing row explained here.

The new image: G0130 `hb-1.0.10-beta49-release` (public kind, `--release`; a TEST build, never published, deleted after
this check) composed rootless on 2026-12-08 on the g0058 base c902900c
(`[base]` of `devices/g0058`, built from this tree on 2026-12-08, `eng.root.20261208.050545`), image sha256
d212822dcfab22f6, 5868 entries. The stage: this tree's 17 apps on the HB platform key (`./gradlew apks -Pmodel=g0130
-Plumen.keys=release`) and the base's platform set re-signed by `tools/devices/sign_device.py g0130` (base-import of the
pinned image, the 4 APEXes with a platform APK inside on the base build's module keys, as RS30). `verify.py` OK: own APKs
14 this tree's build, 1 prebuilt, 0 kept base copies; release rows (ro.adb.secure=1, persist.sys.usb.config=none, no
hb_netadb.rc, no boot logger); public rows (no gate props, no hb_vndk33 / hb_media.rc / audio policy, blobs reader and
allow-list in).

## The result in one table (beta37 -> the new image)

| rows | count | verdict |
|---|---|---|
| same (path, type, mode, owner, label, sha256) | 5353 | - |
| changed content, same path/mode/owner/label | 514 | intended, below |
| changed mode, owner or SELinux label | 0 | - |
| added | 1 | `system/etc/init/vendor_fast_connect.rc`: tree change a2199c79d / 7bf285919 of 2026-12-07 (the vendor's USB fast connect once more after boot, AIC8800 combo), after beta37 |
| removed | 0 | - |

## Changed content (514)

- The LineageOS build of 2026-12-08 instead of the 2026-10-24 one: 374 .so, 69 + 9 binaries (`system/bin`,
  `system/product/bin` ssh tools, `system/system_ext/bin`), 17 APEXes (the payloads and the 4 re-signed containers),
  `framework/oat/arm` (22, the boot image of the new framework), NetworkStack, TvSystemUI and its oat, `build-manifest.xml`.
  The base now builds the HDMI framework patches (`lineage/patches/hdmi` 0001-0003) into `services.jar` (+ its .prof /
  .bprof): beta37 swapped in the services.jar that `tools/base_patch/services.py` patched with the same three patches
  (`framework='p6'`, now `framework=''`). The base also carries the Bluetooth fixes of every model (`lineage/patches/bt`
  0003 Hardware Error restart, 0004 bond without a name), which the 2026-10-24 base lacked.
- `com.android.btservices.apex`: the base's own. The HB copy of `libbluetooth_jni.so` (SBC fed at 44.1 kHz, bound over
  the APEX copy by `hb_bt.rc`) is `hb_bt_sbc.py` over this base's file: in 507c25a6 (feeding code at 0x5284ee, moved by
  the bt 0003/0004 code) -> out 019c7b24.
- VNDK v33 `libstagefright_foundation.so` of the base: the pinned GSI copy (`SF_GSI_SHA` 1c11aeff unchanged, c2_vndk.sh
  check green), so the codec2 path is unchanged.
- `TvSettingsTwoPanel` (APK + oat): the base builds `lineage/patches/settings`, so its dex is the one the second chain
  of `tools/base_patch/patches.tsv` is written for (the same five fixes, ported per dex).
- Lumen apps of this tree (HbProjector, Z9xHome, LumenMiracast, LumenUpdater, LumenDsuInstall, Z9xAirPlay,
  HbFrameworkOverlay): the tree of 2026-12-08 instead of 2026-12-06 (versions and the commits since beta37).
- `system/etc/lumen/lumen_hdmirx.sh` (75a0deac5) and `system/etc/xgimi/z9x_nui.sh` (69516dd11): tree changes after beta37.
- build.prop (all three files): only the identity stamps (`ro.build.date*`, `*.version.incremental`, fingerprints,
  description, display id, host, `ro.lineage.*`, `ro.modversion`, the Lumen version and build id rows of the test build).
  beta37's product and system_ext stamps were of 2026-10-11 (parts of older builds in the 2026-10-24 base); every
  partition now carries the one build's stamp. No Lumen prop row differs.

## Not changed on purpose

- The audio policy, blobs reader and allow-list, gapps allow-list, model props, OTA client rows and the update_verifier
  path are the same files as beta37 (same sha256).
- The system_ext adb lines stayed the GSI's (`ro.adb.secure=0`, `persist.sys.usb.config=adb`) up to beta40; the product
  file, read last, said `1` / `none`, so the values
  in force were beta37's all the time. Since beta41 the image says the same in both files, and today the policy of all
  images writes it (`image-plan/policy`). The arm64 base fixes that GSI line in the base (`lineage/patches/adb`).

## Open

- A live check on an HB unit (rule: betas ship without live checks): Bluetooth A2DP sound on headphones
  (the SBC 44.1 kHz copy on the new base), HDMI ARC/eARC volume and standby (services.jar now from the base build).
