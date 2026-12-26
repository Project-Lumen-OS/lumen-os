# What an image needs for the install for good

What an image needs so that its Setup / Updater can offer the install during a DSU try. None of it acts on a
normal boot: every init trigger needs `ro.gsid.image_running=1`.

| file in the image | from | mode |
|---|---|---|
| /system/priv-app/LumenDsuInstall/LumenDsuInstall.apk | `./gradlew app -Papp=LumenDsuInstall`, signed with the image's platform key | 0644 |
| /system/etc/init/lumen_dsu_install.rc | `vendors/xgimi/apps/live-installer/image/lumen_dsu_install.rc` | 0644 |
| /system/etc/lumen/lumen_dsu_install.sh | `vendors/xgimi/apps/live-installer/image/lumen_dsu_install.sh` | 0755 root |
| prop `ro.lumen.dsu_install=1` (optional; `0` is the kill switch) | build props | |
| prop `ro.lumen.fiemap.loop_fallback=1` + gsid with the loop patch (only for DSU from Lumen) | `lineage/patches/dsu/` | |
| the way back of a first start that never completes: `lumen_escape` runs `lumen_ota.sh escape` | `release/ota/image/lumen_escape.{rc,sh}`, `lumen_ota.{rc,sh}` and the model's `ota_gate.conf` (`image-plan/layer/parts/update_client.tsv`) | 0644, scripts 0755 |
| prop `ro.lumen.tostock` (optional; `0` turns the first-start escape to stock off) | build props | |

The lock of the final install (DESIGN.md 2b) needs nothing more in the image, but: the APK must stay in
/system/priv-app (Android ignores `lockTaskMode="always"` for an app that is not privileged, then only the app's own
key rule and Lumen Home's hand-back remain), the wrapper writes `/sys/power/wake_lock` (root, `u:r:su:s0`), and the
global-key and Home rules come only with a projector app and a Lumen Home built from a tree that has them
(`FinalInstall` of `apps/core/lumen-system`, asked by `KeyReceiver` and by `InstallGuard` of `apps/home`).

Who places them: `image-plan/layer/parts/live_install.tsv` the rc and the script, the list `apps` of the model the package,
and the property file of the line `ro.lumen.dsu_install=1`. A model with `install_flow = 'live'` has none of it, and
`./gradlew :image-plan:modelRules` refuses a plan that places one. `vendors/xgimi/apps/live-installer/test/wrapper_tests.sh` asks that every
trigger of the rc needs `ro.gsid.image_running=1`. Whether the install is open is decided in `[release]` of the model.

The image already has what the engine runs: `dmctl`, toybox `losetup` / `mount`, `gsi_tool`, `app_process`,
`service` (Z9X) and the HB's own `/system/bin/bootctl` (`image-plan/layer/recipes/hb.tsv`). UNPROVEN on a unit:
`losetup -f -s -r -o OFF -S SIZE`, `dmctl create NAME -ro linear ...`, `mount -t erofs -o ro` of the stock dm devices.
Stock APEX payloads in ext4 (the Z9X and X50 VNDK APEX) are read in-process (`Ext4.java`) and need no `losetup`;
only another payload type would still be loop-mounted.
