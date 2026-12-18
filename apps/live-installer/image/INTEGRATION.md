# Image integration (done for the HB on branch `hb-1.0.10-beta`, HB 1.0.10-beta1; listed for the other images)

What an image needs so that its Setup / Updater can offer the install during a DSU try. None of it acts on a
normal boot: every init trigger needs `ro.gsid.image_running=1`.

| file in the image | from | mode |
|---|---|---|
| /system/priv-app/LumenDsuInstall/LumenDsuInstall.apk | `sh apps/live-installer/build.sh`, re-signed with the image's platform key | 0644 |
| /system/etc/init/lumen_dsu_install.rc | `apps/live-installer/image/lumen_dsu_install.rc` | 0644 |
| /system/etc/lumen/lumen_dsu_install.sh | `apps/live-installer/image/lumen_dsu_install.sh` | 0755 root |
| prop `ro.lumen.dsu_install=1` (optional; `0` is the kill switch) | build props | |
| prop `ro.lumen.fiemap.loop_fallback=1` + gsid with the loop patch (only for DSU from Lumen) | `lineage/patches/dsu/` | |
| first-start escape to the stock slot on the installed system (1.0.10-beta4): `lumen_escape` runs `lumen_ota.sh tostock auto` | `tools/devices/ota/image/lumen_ota.sh` + `lumen_ota_escape.sh` (HB: already staged with the OTA gate) | |
| prop `ro.lumen.tostock` (optional; `0` turns the first-start escape to stock off) | build props | |

The lock of the final install (DESIGN.md 2b) needs nothing more in the image, but: the APK must stay in
/system/priv-app (Android ignores `lockTaskMode="always"` for an app that is not privileged, then only the app's own
key rule and Lumen Home's hand-back remain), the wrapper writes `/sys/power/wake_lock` (root, `u:r:su:s0`), and the
global-key and Home rules come only with a Z9X projector app and a Lumen Home built from a tree that has them
(`apps/LumenProjector/core` sys/InstallGuard, `apps/home` InstallGuard).

Composer hooks:
- HB (done on `hb-1.0.10-beta`): `devices/g0130/image.conf` stages the rc and the script,
  `devices/g0130/device.conf` builds `LumenDsuInstall` and `LumenSetup` (the shared Setup, whose language step
  has the install row on every model since 2026-11-18), `compose_hb.sh` checks them and that
  every rc trigger needs `ro.gsid.image_running=1`, `verify.tsv` checks the image paths and modes,
  `hb_lumen_prop.txt` sets `ro.lumen.dsu_install=1`. None of it is a Z9X gate input.
- X50 (branch `x50-port`, t8): `devices/g0111/image/compose_x50.sh` stages the APK (g0111 platform key,
  `build_apps.sh g0111`), the rc and the script, `verify.tsv` checks paths, modes, labels and the rc gating,
  `x50_prop.txt` sets `ro.lumen.dsu_install=1`. No Setup / Updater fork (the X50 Setup is the Z9X base APK with the
  base's platform key, a g0111 fork would lose its signature permissions; there is no updater): the offer is the
  app's own home-screen entry `.Offer`, switched on by `OfferReceiver` only during a DSU try. The install is gated by the engine's table
  (`Revisions.java`: G0111 / G0100 LIVE on 1.2.64); the old maintainer switch `ro.lumen.dsu_install.stock_write` is read by
  nothing and still refused in any build.prop by verify.tsv.
- Z9X (2026-11-11, A-Z test image): the Z9X image's
  tar-patch recipe with `EXTRA_PRIV_APKS=LumenDsuInstall.apk` (re-signed
  with the Z9X platform key), `EXTRA_ADD` for the rc (0644) and the script (0755) and `EXTRA_PROPS=ro.lumen.dsu_install=1`.
  The 1.0.9 base already has everything else the install needs: `/system/etc/lumen/blobs_allow.txt` (set
  `z9x-v61558-b`), `lumen_blobs.sh`, `gapps_allow.txt` with the MindTheGapps `zip=` block, `lumen_gapps_addon.sh`, `lumen_ota_v1.sh`
  (identical to this tree). No `lumen_ota.sh` in the Z9X image (the Z9X keeps its own `lumen_ota_v1.sh`), so no
  first-start escape to stock there. The release recipe (`devices/g0082/image/steps.tsv` + `devices/g0082/pins` pin) still needs the maintainer's re-record.

The image already has what the engine runs: `dmctl`, toybox `losetup` / `mount`, `gsi_tool`, `app_process`,
`service` (Z9X) and the HB's own `/system/bin/bootctl` (devices/g0130/image/BOOTCTL.md). UNPROVEN on a unit:
`losetup -f -s -r -o OFF -S SIZE`, `dmctl create NAME -ro linear ...`, `mount -t erofs -o ro` of the stock dm devices.
Stock APEX payloads in ext4 (the Z9X and X50 VNDK APEX) are read in-process (`Ext4.java`) and need no `losetup`;
only another payload type would still be loop-mounted.
