# Z9X on the arm64 base of this tree: parity proof (stage 10, trial)

Against the current published Z9X beta: `z9x-1.1.0-beta18` (G0082, `lumen-os-1.1.0-beta18-nogms-system.img`, built on
the published 1.0.9 signed tar by the old tar recipe). Method as RS 20 (`docs/architecture/BASE_FROM_SOURCE.md` "Parity
proof per family"): `tools/build/manifest.py` over both images mounted read-only (erofsfuse as the user), every
differing row explained here as intended or fixed.

The new image: G0082 `z9x-1.1.0-beta49` (a TEST build: never published, deleted after this check) composed 2026-12-08
on xgimi-ryzen by the rootless engine from branch base-z9x-1207 (recipe `devices/g0082/image/steps.tsv`, checks
`devices/g0082/image/verify.tsv`) on the base `lineage/bases/arm64` 355de161 (source key 5dc2908b). The base was signed
on the Mac with the Z9X release keys (`tools/sign/apex_sign.py` + `sign_tar.py`: 154 re-signed rows, the compressed
APEXes kept as `.capex`), the apps with the release keys (15 this tree's build, 1 prebuilt). Image sha256
15976135deffccc0, 6441 entries. `verify.py` OK on the staged tree and on the image (base 6479 entries, new 6391,
removed 212, changed 98, added 124, re-signed rows 154; own APKs 15, prebuilt 1, kept base copies 0).

## The result in one table (beta18 -> the new image)

| rows | count | verdict |
|---|---|---|
| same (path, type, mode, owner, label, sha256) | 5323 | - |
| changed content | 814 | intended, below |
| changed mode of a symlink only (0755/0644/0750 -> 0777) | 303 | no effect: the kernel ignores a symlink's mode; the tar flow stored the tar header's mode, the rootless erofs engine stores 0777 as `lstat` gives it |
| changed type, owner or SELinux label | 0 | - |
| added | 1 | `lost+found` of the ext4 base |
| removed | 43 | intended, below |

## Changed content (814)

- The base rebuilt from the current tree (2026-12-07) instead of the 1.0.9 tar's GSI of 2026-10-03: 633 `.so`, 70
  binaries in system/bin, 16 `.capex` + 5 `.apex`, 19 odex + 2 art + 1 vdex of the boot and system jars, the ssh tools in
  product/bin, `hwservicemanager`, `adb_root`, `stagefright`, the allocator service.
- `system/framework/services.jar` (+ `.prof`, `.bprof`): beta18 carried the services.jar swap of `tools/base_patch`
  (framework `z9x`), the new image the base's own build with `lineage/patches/hdmi` compiled in (the same HDMI fix).
- SELinux `*_contexts` (5) and the vintf compatibility matrices (5): only the `#line` / source path comments differ
  (`out/` -> `/out/`, the build runs in the container); no rule or matrix entry changed. `build-manifest.xml`: the
  pinned manifest with its revisions.
- APKs: the six Lumen apps of the image (Z9xAirPlay, Z9xProjector, Z9xTvInput, Z9xUpdater, LumenMiracast, Z9xHome)
  are this tree's build of the trial commit; the platform set of the new base re-signed with the release platform key
  (ContactsProvider, IntentResolver, NetworkStack, PackageInstaller_tv, SettingsProvider, LineageParts,
  TvSettingsTwoPanel, TvSystemUI). IntentResolver and TvSettingsTwoPanel carry the `tools/base_patch` fixes (chain
  ends 593366d7 and 7c205ffd, `base_fixes.py` OK on stage and image).
- Init and scripts: the nine `system/etc/init/z9x_*.rc` of the v1 set and `z9x_bootinfo.sh`, `z9x_diag.sh`,
  `z9x_power_wake.sh`, `z9x_poweroff.sh`: beta18 shipped copies without the licence line, otherwise
  byte-identical to the tree files the new image places. `z9x_nui.sh`: the RS30 eye card rows (69516dd11, after
  beta18; they act only on the vendor's multi-ToF card command). `lumen_hdmirx.sh`: G0169 in the model list (tree change).
- `privapp-permissions-z9xhome.xml`: beta18 shipped the 1.0.9 list, which lacks GET_ACCOUNTS_PRIVILEGED,
  START_ACTIVITIES_FROM_BACKGROUND, REAL_GET_TASKS and KILL_ALL_BACKGROUND_PROCESSES (the same stale list every
  1.0.9-based image carried; no effect today: Home is platform-signed and system_ext disables the privapp check). The new
  image has the tree's list. `default-permissions/z9x-home.xml`, `z9x-updater.xml`: comment and licence lines of the
  1.0.9 copies.
- build.prop files: the base stamps (date, fingerprint, `ro.build.version.incremental` eng.root.20261207.100552 and
  the Lumen one with `.lumen10`, LineageOS version), the display id and `ro.z9x.version`/`ro.z9x.build_id` of the
  test build; three rows of system/build.prop in another order (same values). system_ext/etc/build.prop: the base's
  `ro.adb.secure=0` and `persist.sys.usb.config=adb` (beta18: 1 / none), `ro.product.system_ext.model=AOSP TV on ARM64`
  (beta18: XGIMI Z9X) and `ro.setupwizard.mode=DISABLED` (no reader: the setup wizard is removed). The values in force
  are product's, read last (`ro.adb.secure=1`, `persist.sys.usb.config=none`, as on RS 20); see the open items.

## Removed (43)

- The `oat/arm64` odex and vdex of ten apps (Z9xAirPlay, Z9xProjector, Z9xTvInput, Z9xUpdater, LumenDsuInstall,
  LumenFiles, LumenMiracast, Z9xHome, Z9xSetup, and LumenKeyboard in the LeanbackIME folder): the old Mac release
  flow dexpreopted the apps; the source-base recipe ships them without odex like every other model, so ART compiles them
  in the background after the first start (that start is slower once).
- `system/etc/empty_dir` (a 1.0.9 tar leftover), `privapp_whitelist_org.lineageos.{setupwizard,updater}.xml` (their apps
  are in `platform/image/arm64_debloat.txt`).

## Fixed during this trial (branch base-z9x-1207)

- `verify.tsv` took the RS 20 trial rule (`line-bad`: no OTA prop), which refused the Z9X's own
  `ro.z9x.ota.manifest_url`: the public image's adb rule (`adb-public`) instead.
- The base `oat/` of IntentResolver and TvSettingsTwoPanel held the unfixed dex's checksum (ART would only fall back to
  the APK): the recipe drops both folders as the 1.1.0 images do (`tools/base_patch/README.md`). The first trial image
  had them (+8 rows); this one has not.

## Open before a Z9X beta from this recipe (a beta to stable is the owner's call, kt promote)

1. system_ext's adb rows: write `ro.adb.secure=1` and `persist.sys.usb.config=none` there too (z9x_prop.txt), so no
   partition carries an open default even though product's rows are in force (the same for RS 20, X50, KD11CN).
2. `ro.product.system_ext.model`: beta18 wrote XGIMI Z9X (z9x_props.py); keep it unless a check shows no reader.
3. App odex: keep the Mac dexpreopt of the Z9X apps (first start speed) or ship them as the other models do.
4. OTA continuity from 1.0.10 / 1.1.0-beta18: the incremental moves to eng.root.20261207.100552.lumen10, the
   fingerprint to the new base; the first OTA is a full payload (most files change).
5. Landing: gate.py Z9X pins (apps list + Z9xLineagePlatformOverlay + Z9xTvSettingsHdrOverlay, the recipe's inputs ->
   pending rows -> `kt pins-pending drain`), tests that read the old tar recipe, the release kit flow (the kit's
   z9x_base_signed.py into the tree), the old unread files (build_prop_v1.txt, product_prop_v1.txt, selfbuild.tsv)
   removed with their recorded inputs pushed to the CI store first (`docs/repo/CI.md`), the ledger row of the Z9X tar.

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
