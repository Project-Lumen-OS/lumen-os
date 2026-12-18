# tools/build: the one image builder

Every Lumen OS system image (Z9X, Z9X HB, X50 Ultra and Ultra Max, Play 6) is built by one engine from data:

| file | what |
|---|---|
| `devices/<codename>/device.conf` | the registry (models, keys, OTA channels), `tools/devices/devices.py` |
| `devices/<codename>/build.conf` | the build descriptor: base image, apps, props, overlays, keys, OTA channel, host, variants (it replaces `image.conf`; the registry reads its host keys: `devices.py image`) |
| `devices/<codename>/image/steps.tsv` | the recipe: one engine op per row, `WHEN<TAB>OP<TAB>ARGS` |
| `devices/g0082/image/selfbuild.tsv` | the Z9X recipe from a base tar (`steps.self` of its build.conf, option `self`): inputs check (`tools/lumen/inputs.py` and the rules of the Z9X line, `self_inputs.py` of its vendor folder), dexpreopt, the tar members, signing with the given keys, the erofs image, the release files; `build.py self g0082` runs it in the tree (`tools/selfbuild/build.sh image`) |
| `devices/_image/*.txt` | lists shared by devices on the same base (the GSI TV debloat) |

g0100 reuses the g0111 steps. One composer and one prop writer serve every model (build-logic/image, staged for
every device): `compose.sh` on the build host (`bash ~/<remote_dir>/in/compose.sh VERSION [OPTION...]`, the Play 6
container runs `bash /work/in/compose.sh`), `tools/image/compose.sh` (`build.py run` on the Mac), and `props.py`:
the edits of a base image's build.prop files (`apply`, `check`, `model`; the line above the stock model lines is the
descriptor's `var.PROPMARK`) and a model's props recipe `devices/<code>/image/props.tsv` (`write`: the appended blocks
of HB and Play 6, the two Z9X build.prop files on the Mac). One image check serves the HB, the X50 family, RS 20
and the RS30 family: `verify.py RECIPE KEY=VALUE...` (as root) runs a family's recipe `verify.tsv` of WHEN/OP rows
(`devices/g0130/image`, `devices/g0111/image` with `hal_apps.json`, `vendors/<vendor>/lines/rs20/image`,
`vendors/<vendor>/lines/rs30/image`): the composed tree or image against the base entry by entry (removed, changed,
added, replaced, re-signed; owner, mode, label, capability, content), or content-addressed by IN (RS 20), and the line,
prop, APK and HAL rules of the family as data; the RS30 recipe checks the image and its DSU copy against the tree.
`tools/build/build_test.sh` stages
`build.py files dragon_healthy --no-built` and lists its built outputs itself. The Mac-side signing steps stay per device (`./gradlew apks -Plumen.keys=release`,
`sign_device.py`, `tools/build/build_test.sh`, the Z9X release kit): they hold the keys.

## Commands

```
python3 tools/build/build.py check [CODENAME...]            every descriptor and every variant plan, nothing built
python3 tools/build/build.py plan CODENAME VERSION [OPT...]  the resolved variant: tag, version code, build id, steps
python3 tools/build/build.py files CODENAME [--no-built]     every input the device stages (--no-built: not its built=)
python3 tools/build/build.py run CODENAME VERSION [VARIANT]  stage on the build host and compose there
python3 tools/build/build.py compose VERSION [OPT...]        on the host, in ~/<remote_dir>/in (what the wrappers call)
python3 tools/build/build.py self CODENAME [VERSION] [OPT...] a model's steps.self composed here, from this tree ($LUMEN_OUT/<tag>)
python3 tools/build/manifest.py IMAGE|DIR OUTDIR             files.tsv (path, type, mode, owner, size, sha256, xattrs) and props.txt
python3 tools/build/manifest.py diff A B                     exit 1 when two manifests differ
```

`check` runs in `tools/devices/check.sh`-style CI with no host: it parses every `build.conf`, resolves every
variant against the version samples, checks every step names a known op with the right arity, that every input a
step reads is staged, that apps, keys and models exist in the registry, and that the flags are declared.

## build.conf

Strict `key=value` as `device.conf`. Values may use `{NAME}`: `v kind tag bid build_id vcode vname ota_channel
base_sha256 ts uuid utcmin home in out t root sys mb mn img flags`, `var.NAME` values, and `{env:NAME|DEFAULT}`.
`KEY.EXPR=` overrides `KEY=` when the flag expression holds (`,` and, `|` or, `!` not).

Flags come from the version kind (the first `version=` pattern that matches), the options (`options=--opt:flag`,
`--opt=:flag` takes a value as `{flag}`), and `derive=` rules; `refuse=` rejects combinations, `flags_off=` lists
kinds a device does not build. `variants=` names the option sets `run` builds. Some flags never go together in one
plan of any model (`EXCLUSIVE_FLAGS` in build.py: `liveonly`, a Lumen OS Live only plan, with `ota` or `install`): the
planner refuses such a plan wherever it resolves one (plan, files, run, check, compose, self), and `check` reports
every descriptor that has one for some version kind and option set (tools/build/plan_flags_test.py, its mutants
plan_flags_mutate.py).

Required: `codename model keys ota_channel base base_pin apps props overlays tools steps host remote_dir variants
fs pack pack_tool version tag build_id`. Optional: `stage_dir built host_inputs runner runner_out root pack_runner
budget samples options derive refuse flags_off tag_suffix vcode vname uuid epoch vendor_props`. `vendor_props` is the
vendor layer's (`vendors/<vendor>/<vendor>.toml` `[build]`): prop rows every image of that vendor takes, staged like
`props` (XGIMI: `vendors/xgimi/image/vendor_log_prop.txt`, the vendor's debug log tags at INFO).

`base` is `KIND PATH` with KIND `erofs`, `ext4`, `dir` or `tar`; `pack` is `erofs FLAGS`, `build_image INFO SRC`
(the base build's own ext4 tool) or `erofs_tar FLAGS` (an image of a patched tar).

## Steps

`WHEN` is `*` or a flag expression. A bare file name is a staged input in `{in}`, an absolute path is used as is.
Ops are `Engine.op_<name>` in `engine.py`; the ones that write the tree run as root (sudo unless root or
`root=user`), root-side helpers are `tree.py` subcommands.

Rootless (the default for a user who is not root, `LUMEN_ROOTLESS=0` keeps the sudo path): `build.py compose` runs
itself again inside one fakeroot session (fakeroot-tcp, its state in the image folder between `--stage-only` and
`--image-only`), images are mounted read-only with FUSE (fuse2fs, erofsfuse; the folder must be under `$HOME`, `/tmp`,
`/mnt` or `/media`) and their real owners, modes and xattrs are set in the session (`tree.py meta-dump` outside,
`meta-apply` inside). The tools come from `~/lumen-tools/sysroot` (the Ubuntu packages fakeroot, libfakeroot,
fuse2fs, erofsfuse unpacked as the user) or the host. faked keeps owners, modes and labels by (device, inode), so
three rules keep its records true: fuse2fs mounts with `noforget` (libfuse's high-level API answers with its node ids
as inode numbers and gives an entry a new one when the kernel has evicted the inode under memory pressure: the labels
set in the session were lost mid-compose, rsync -X "lgetxattr security.selinux ENODATA", verify "differs from the
base (label)"; erofsfuse numbers inodes by their nid); before a session loads the state file, `build.py` keeps only the
records of live entries of the image folder (a FUSE mount's device number goes back to the kernel and the next mount of
another image gets it: "has another type through the session"); the metadata goes from `meta-dump` to `meta-apply`
through a pipe, and `meta-apply` stops when faked already holds a record of any entry of a fresh mount. Two rules keep
the image byte for byte the sudo path's:
mkfs.erofs runs without `SOURCE_DATE_EPOCH` in its environment (`-T` fixes every inode's time; the variable would
turn that into clamping with extended inodes, and sudo's env_reset always dropped it), and right before the pack
`tree.py xattr-order` lists each entry's xattrs oldest first as ext4 does (faked lists them newest first, and
mkfs.erofs writes them in the order it reads). Proof: the same stage composed through sudo and rootless gives the same
image sha256 on one model of each family (rs30 g0171, x50 g0111, rs20 g0087, hb g0130, kd11cn) on build-host, and the
HB image composed rootless on build-host has the same owners, modes, xattrs and contents (an erofsfuse walk of both).

## First start (one setting for every image)

The language, time and time zone a projector starts with are ONE setting for every model (2026-11-13: English,
the time and the time zone from the network, no fixed zone): `devices/_image/first_start_prop.txt`. `build.py` stages it
and `devices/_image/checks/first_start.py` for every device (`COMMON_FILES`, no build.conf line), so a new model has
them too. Each recipe puts the block at the end of the product build.prop and drops any earlier line of its keys there
(`run_root first_start.py apply {in}/first_start_prop.txt {sys}`; the Z9X's Mac-side `z9x_props.py` and
the self-build's `devices/g0082/image/selfbuild.tsv` append it to the product tail), and checks its image (`first_start.py check` on the mounted image,
the tree before an ext4 pack, or the system tar). The check resolves the boot properties in the Android 14 order
(system, system_ext, vendor, odm, product: a later line of a key wins) with a hostile vendor and odm (the stock XGIMI
vendor sets `persist.sys.language=zh`, `persist.sys.country=CN`, `persist.sys.timezone=Asia/Shanghai`,
`ro.product.locale=zh-CN`), so it passes only when the product block alone decides every key and zygote's locale is
English. No init file or script may set a language or zone of its own (clearing with `setprop KEY ""` is allowed) or
write the automatic time settings, and no overlay may carry `def_auto_time` or `def_auto_time_zone` (the AOSP
defaults, both on, stay).

The block also holds the two other keys every image shares: the stock refresh-rate rule of SurfaceFlinger and the
stock UI density (`ro.config.density_override=240`, 2026-11-30, every stock vendor runs its 1080p UI at 240).
A ro. key of the block is set before init runs any rc and cannot be set again, so a base rc that still sets it
(LineageOS's ATV scaling rc sets the density to 320 at `on fs`) is listed by the image check as refused at boot, not
an error; the repository lint allows no such line in our own files.

`build.py check` refuses a variant without a `first_start.py check` step and runs `first_start.py lint` over the tree:
no descriptor, recipe, prop file, init file, script or overlay source may set a first-start key (proof records,
research dumps and tests are skipped). Tests: `tools/devices/test/first_start_test.sh`.

Lumen Setup's first screen (the remote step: the XGIMI remote is Bluetooth only, and the stock XGIMI wizard also pairs
the remote right after its welcome animation and has no language page) shows the same language:
`apps/setup/src/org/lumen/setup/FirstLocale.java` applies `ro.product.locale` before any step is built when no
step was shown on this /data yet, so a language that /data carries from before (stock data, a value an older image
saved, an unfinished trial) never reaches the first screen. A language picked in the language step or in Settings
stays. The test checks the step order (remote, then language) and this gate in every SetupActivity of the tree.

## The fixes of base APKs (every image)

The settings app (TvSettings), the Open with / Share sheet (IntentResolver) and any other base APK of
`tools/base_patch/patches.tsv` carry their code fixes only when the signer re-signs them through `tools/base_patch`
(`sign_device.py`, `sign_x50_base.py`, `sign_play6.py`, the Z9X recipe's patched copies from `stage/apk/`). A kit that stages an older signed platform set ships the older settings app: X50
Ultra, Ultra Max and TITAN 1.0.10-beta21/15 kept TvSettings 16c4aa9a, without `tvsettings_focus`, so the special app
access lists (Notification access, ...) took no remote focus there. `build.py` stages
`devices/_image/checks/base_fixes.py` and `patches.tsv` for every device (`COMMON_FILES`), and `build.py check` refuses
a variant without a `base_fixes.py check` step (`has_base_fixes_check`). Every recipe runs it on its image (the tree
of the X50 and RS 20 stage too, the Z9X tar with `--tar`): each base file of the table must be there with the
`classes.dex` of the last fix of its chain, and no other settings app (Settings, TvSettings, SettingsGoogle, ...)
may sit in an app folder. Tests: `bash tools/devices/test/base_fixes_test.sh`, mutants
`python3 tools/devices/test/base_fixes_mutate.py`.

## The problem report log helper (every image)

`apps/core/lumen-report/image/lumen_report.rc` and `lumen_report.sh` are staged for every device (`COMMON_FILES`) and
every recipe places them at `system/etc/init/lumen_report.rc` 0644 and `system/etc/lumen/lumen_report.sh` 0755 (tree:
`install` / `place`, Z9X tar: `tar_add`). `build.py check` refuses a device whose plans for its newest sample never
place both (`has_report_helper`), so a new model or recipe cannot ship reports without the system log. What it does:
`apps/core/lumen-report/README.md`.

## The Google sign-in helper (every image)

The PlayIntegrityFix port (`lineage/gmsprops`, private sources): a library preloaded only into the Google processes a
data file lists (`wrap.<process>`, set by the init helper while Google services are there), which answers their
property reads with a certified device's values. No keybox, nothing on boot or vendor. One step places it on every
model, `gmsprops ABI {sys}` (a tree) or `tar_gmsprops ABI` (the Z9X tar), written by `tools/build/gmsprops.py` from
one layout per userspace (device.conf `abi`):

| path | arm32 | arm64 | mode, owner, label |
|---|---|---|---|
| `system/lib/liblumen_gmsprops.so` | arm build | arm build (the 32-bit zygote) | 0644 root:root `system_lib_file` |
| `system/lib64/liblumen_gmsprops.so` | - | arm64 build | 0644 root:root `system_lib_file` |
| `system/bin/lumen_gmsprops` | arm build | arm64 build | 0755 root:shell `system_file` |
| `system/etc/init/lumen_gmsprops.rc` | the rc | the rc | 0644 root:root `system_file` |
| `system/etc/lumen/gms_props.conf` | the data file | the data file | 0644 root:root `system_file` |

The rc, the data file and the pins (`gmsprops_arm.sha256`, `gmsprops_arm64.sha256`) are in `devices/_image/gmsprops`
and staged for every device (`COMMON_FILES`); the builds are `build/gmsprops` (`COMMON_BUILT`, git-ignored), made on a
build host with `sh lineage/gmsprops/build.sh build/gmsprops` (reproducible: the same bytes as the pins). Every step
checks each staged build against its pin, its ELF class, machine and kind, the rc for its two lines and the data file
first; a tree step never overwrites a file and refuses a base of the other userspace. The data file is one for all
models: the print is a certified phone's, not the projector's, and a signed data update with a higher serial
(`/data/system/lumen/gms_props.conf`) replaces it on every model at once. The helper turns on from one signal of every
model, `sys.lumen.gapps`, which the image's Google services add-on reader sets at each start (`release/ota/image/lumen_gapps_addon.sh`
on the Z9X, Z9X HB, X50 family, TITAN and RS 20, `devices/g0058/image/lumen_gapps.sh` on the Play 6): `mounted:<n>` or
`builtin` is on, any other word off (`sys.lumen.gapps_addon` counts only while the signal is unset). The RS30 line (RS30, MIRA)
has no Google services way yet, so the helper there stays idle. A family leaves the helper out only with a written reason
in its build.conf, `gmsprops_off=<why, at least four words>`; no model does today. `build.py check` refuses a device whose
newest sample never places the helper or never checks it, a second step, a step or check of another ABI than
device.conf's, and a check before the step or on another target than the plan's last `first_start.py check`
(`gmsprops_rule`), unless it opts out with such a reason, and refuses a shorter reason or an opt-out next to a step
(`gmsprops_off_problem`). `build.py files` and `run` refuse a `build/gmsprops` that is not the pins. The image checks:
`gmsprops.py check IN ABI SYSDIR` (or `--tar TAR`) in every recipe and in the RS30 `verify.tsv`, and the lists of
added files of the HB, X50 family and RS 20 `verify.tsv` (op `add-gmsprops`) take the layout from
`gmsprops.expected`. Tests: `bash tools/devices/test/gmsprops_image_test.sh`, mutants
`python3 tools/devices/test/gmsprops_mutate.py`; the runtime smoke on the android-34 google_apis x86_64 emulator
(build-host): `bash lineage/gmsprops/test/emu_smoke.sh TREE WORK`; the four process names against the manifests of the
add-ons the images take (MindTheGapps 14 ATV arm and arm64 in `lineage/gapps`, aapt2):
`python3 lineage/gmsprops/test/gms_procs.py`.

## Prebuilt apps (Lumen Play in every image)

An app that ships with its own signature and updates itself over the copy in the image is never re-signed with a
projector key: it enters the image as its published APK. `devices/_image/prebuilt.tsv` pins each file per ABI of
device.conf (package, versionCode, size, sha256, signer, download URL, licence notice), `build.conf` names the app
(`prebuilt=LumenPlay`) and the recipe installs it with one step, `prebuilt NAME ABI {sys}/app/NAME` (a tree) or
`tar_prebuilt NAME ABI system/app/NAME` (the Z9X tar). Both check the staged file against the pin first and write
the same folder (`tools/build/prebuilt.py`): the APK byte for byte, `NOTICE.txt` (licences and where the source is)
and the APK's `lib/<abi>/*.so` unpacked into `lib/<isa>`, because Android never extracts the libraries of a system
app that was not updated. Folders 0755, the APK and notice 0644, the libraries 0755 as Android unpacks them into
/data; a pack that applies the AOSP fs_config defaults (the HB's `mkfs.erofs --mount-point`, Play 6's
`build_image`) writes every file 0644, and the image checks expect that (`prebuilt.fs_config_pack`): Lumen Play
2.0.1 runs its TorrServer from its own copy, so it starts with either mode. Root, `system_file`. A plain
`/system/app` is enough: no privileged permission is needed (DLNA multicast, the foreground service and the boot
receiver are normal permissions), and the projector app gives the two app ops the player needs
(apps/core/lumen-files-access).

```
python3 tools/build/prebuilt.py fetch            download what is missing into build/prebuilt (git-ignored), check it
python3 tools/build/prebuilt.py check --apks build/prebuilt     the table, the notices, the files and their libraries
```

`build.py check` refuses a `prebuilt=` app without a row for the device's ABI or without its step, and a step whose
ABI is not the device's. `build.py files` and `run` add `build/prebuilt/<file>` (checked) to what is staged. The
image checks know the folder from the same table: the HB and X50 family `verify.tsv` (op `add-prebuilt`) pin
every entry, `tools/sign/check_image.py` (Z9X) accepts exactly the pinned signer on that APK path, and
`sign_device.py check-image` searches `build/prebuilt` for S1. A new app version is a new table row pair, the same
notice updated, and nothing else. Tests: `bash tools/devices/test/prebuilt_test.sh`.

## Keys

No key ever reaches a build host. APKs, APEXes and the platform set are signed on the Mac
(`./gradlew apks -Plumen.keys=release`, `tools/devices/sign_device.py`, `tools/build/build_test.sh`); only their signed
outputs are staged (`stage_dir`, `built`). `build.py files` lists the `built=` paths after the repository files
(each missing one is named and the exit is 1), `run` stages them on every host, `host=local` included (a folder
whole under its name). `run` refuses a staged folder that holds anything key-like. The Z9X
(`host=local`) builds on the Mac and reads `~/.lumen-keys` in place for `check_image.py`.

## Proving a change keeps the images

Build both sides on the same staged inputs, `BUILD_ID` and `SOURCE_DATE_EPOCH`, then compare the image hashes, or
for ext4 (the Play 6 `build_image` writes a fresh UUID and time each run) the manifests:

```
sudo python3 tools/build/manifest.py old.img m-old && sudo python3 tools/build/manifest.py new.img m-new
python3 tools/build/manifest.py diff m-old m-new
```
