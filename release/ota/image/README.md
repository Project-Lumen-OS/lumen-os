# The pieces of the image for updates, for the first start and for the files of the manufacturer

The recipes of the images place these files as they are (`image-plan/layer/parts/update_client.tsv` and the recipe of the
line). Nothing here touches boot, vbmeta, vendor or any XGIMI partition, but for the two exceptions that the head of
`lumen_ota.sh` names.

## 1. Every projector with two system halves

| Source (`release/ota/image/`) | Image path | Why |
|---|---|---|
| `lumen_ota.rc`, `lumen_ota.sh` | `system/etc/init/lumen_ota.rc`, `system/etc/lumen/lumen_ota.sh` | the boot gate: takes an update back that does not start, tells the updater what it sees, and is the way out of a start that never completes |
| the model's `ota_gate.conf` | `system/etc/lumen/ota_gate.conf` | what differs between the models: the way to the boot HAL, the services that must run, the limits, the last step |
| `lumen_escape.rc`, `lumen_escape.sh` | `system/etc/init/lumen_escape.rc`, `system/etc/lumen/lumen_escape.sh` | the watch over a start that never completes |
| `lumen_update_verifier.rc` | `system/etc/init/update_verifier.rc` | **replaces** the base member (same service name; stock behaviour on normal boots) |
| `lumen-updater-default-permissions.xml` | `system/product/etc/default-permissions/lumen-updater.xml` | POST_NOTIFICATIONS pre-grant |

The Z9X alone has the boot rescue before the gate: `lumen_rescue.rc` and `lumen_rescue.sh` (three failed starts in a row,
then fastbootd; `ro.lumen.rescue=0` turns it off).

What ends a start that never completes (8 starts of system_server, or 15 minutes awake):

1. An update: the gate goes back to the other half after 4 starts of system_server or 8 minutes, and at the 4th attempt.
2. The first start after an install for good: back to the stock system in the other half, on erased data. Only while this half
   has never completed a start and the other one is proven to hold the stock system that the installer left there.
3. No proven way back: `last=` of `ota_gate.conf`. `fastbootd` on the HB. `restart` on the others: at most three restarts in a
   row, and only for a half that never completed a start, so that the bootloader takes its tries of it.
4. Lumen OS Live: a restart, which is the stock system.

`ota_props.txt` has the properties of the Z9X. Host test of all of it, with the data of every family and with the boot rescue:
`sh tools/devices/test/lumen_ota_test.sh`. The device shell is mksh, a ksh, so the test runs the scripts under ksh too
where there is one.

`ro.lumen.keys=release` is true only after `tools/sign/sign_tar.py` ran; the tar with the test keys
is the *input* of signing, the flashed image is always the signed one (`tools/sign/sign_release.sh`).

## 2. Files for PUBLIC images only (not the private v1)

Implemented in 1.0.1 by `tools/lumen_v1.sh VARIANT=public` (2026-10-09). The private image keeps the
MediaTek Codec2 libs and the base's XGIMI / MediaTek audio files inside `/system` (as v6.5). A public
image must not: it gets all nine from the user's own system via the installer (`installer/`, `blobs`
step: stock or a running Lumen OS) into the logical partition `lumen_blobs_<slot>`, and `lumen_blobs.sh`
bind-mounts them at boot (post-fs-data exec, after init.rc's part: default mount namespace, APEXes
active; before `on boot`, where audioserver, the vendor audio HAL and the codecs start).

| Source | Image path | Mode | Label |
|---|---|---|---|
| `lumen_blobs.sh` | `system/etc/lumen/lumen_blobs.sh` | 0755 | system_file |
| `lumen_blobs.rc` | `system/etc/init/lumen_blobs.rc` | 0644 | system_file |
| `blobs_allow.txt` | `system/etc/lumen/blobs_allow.txt` | 0644 | system_file |
| `lumen_compat.rc` | `system/etc/init/xgimi_compat.rc` (**replaces** the base member: the same file without the three binds below) | 0644 | system_file |
| 0-byte files | the 6 placeholder paths of `blobs_allow.txt` under `system/` (`system/system_ext/lib{,64}/libc2plugin_store.so`, `.../vendor.mediatek.hardware.c2.info@1.0.so`, `system/lib{,64}/libcodec2_soft_common.so`) | 0644 | **system_lib_file** |
| removed | `system/etc/xgimi/audio_policy_configuration.xml`, `system/etc/xgimi/libstagefright_foundation{,64}.so` (base members) | | |

The three removed files are the `bind=` lines of `blobs_allow.txt`: `lumen_blobs.sh` binds the user's copy
straight over `/vendor/etc/audio_policy_configuration.xml` and
`/apex/com.android.vndk.v34/lib{,64}/libstagefright_foundation.so` (what the base's xgimi_compat.rc does
from `/system/etc/xgimi` on the private image); without them the vendor audio HAL's primary module does
not load (**no sound**), so a public install without `lumen_blobs` has no sound and no secure video. The
audio policy is XGIMI's stock file without the subwoofer port and AV3A profiles: the installer derives it
from the stock original by deleting lines (`from=<sha256>:<sed 'N,Md'>`), a running Lumen OS already
has it. Set id `z9x-v61558-b` (9 files; `mtk-c2-v61558-a` was the 6 codec libs).

`lumen_blobs.sh` works in its own tmpfs `/mnt/lumen_blobs` (required: `/mnt` is noexec and a bind keeps the
flags of its source mount), refuses a partition with an absolute or `..` member name (`bad:path`) or with
a link / device / fifo member or any entry that is not a directory or a regular file of at most 4 MiB
(`bad:entry`: checked before extracting, and again before hashing, against sparse giants), and
remounts the tmpfs read-only after the binds. Result `sys.lumen.blobs` = `ok` | `missing` | `partial` |
`bad:<why>` (`tmpfs`, `read`, `path`, `tar`, `entry`, `manifest`, or the first problem file).
`lumen_blobs_<slot>` survives Lumen updates only because they are PARTIAL payloads (`make_ota.py`,
enforced by `sign_payload.py`); a non-partial payload would delete it (release/ota/image/README.md).

and **no** `libcodec2store.so`. Props: `ro.lumen.variant=public`, `ro.lumen.ota.manifest_url=.../update-public.json`
(release/ota/image/README.md), build id suffix ending in `p`. Gates: `lumen_v1.sh` preflight / prep
(`public_preflight`, `public_base_check`: the allow-list's bind= hashes are the base's own files, the
public rc is the base rc minus those binds), `check_image.py --variant public`, and on the signing computer
`release/ota/check_release_assets.py` on the release files. Host tests: `sh release/ota/test/blobs.sh`,
`bash release/ota/test/installer_blobs.sh`, `bash release/ota/test/public_members.sh`.

## 2b. The Google services add-on (PUBLIC images, both editions; used by Lumen OS without Google)

Implemented 2026-10-10 (only "Lumen OS без Google" is published, and the guide tells a user how
to add Google services himself). The user downloads the official MindTheGapps Android 14 ATV arm64 zip; the
installer's `gapps --zip FILE` (`installer/lumen-install.sh` / `.ps1`) accepts it only when its sha256 has a
block in `gapps_allow.txt`, creates or resizes the logical partition `lumen_gapps_addon_<slot>` in super in fastbootd
(after checking super's free space; `part=` bytes, 512 MiB today), formats it with `fastboot format:ext4`,
restarts, fills it over adb root with `installer/lib/gapps_fill.sh` (exactly the 23 allow-listed files, `unzip -p`
of each member into its own path, each checked by sha256, then `MANIFEST`), runs the image's
`lumen_gapps_addon.sh check`, and then wipes the data like `flash` (not with `--keep-data`). `gapps --remove` deletes
the partition (also from fastboot mode) with the same wipe.

Since 2026-10-30 the full install with `--gapps-zip` builds
the partition on the computer instead: an erofs image of the same tree (root, 0755 / 0644, `system_file` on
every inode, the same MANIFEST), bit for bit the one `installer/lib/gapps_images.txt` names, flashed into
`lumen_gapps_addon_<slot>` in the same fastbootd session as system and before the one wipe. `lumen_gapps_addon.sh` mounts erofs
(with `context=`, then without), then ext4, with the same checks; `sys.lumen.gapps_addon.fs` says which. The installer
reads the line `# lumen-gapps-fs: erofs ext4` of the image's `lumen_gapps_addon.sh` before it builds an erofs add-on:
keep it in every image.

| Source | Image path | Mode | Label |
|---|---|---|---|
| `lumen_gapps_addon.sh` | `system/etc/lumen/lumen_gapps_addon.sh` | 0755 | system_file |
| `lumen_gapps_addon.rc` | `system/etc/init/lumen_gapps_addon.rc` | 0644 | system_file |
| `gapps_allow.txt` | `system/etc/lumen/gapps_allow.txt` (= `installer/lib/gapps_allow.txt`) | 0644 | system_file |
| `lumen-gapps-addon-sysconfig.xml` | `system/etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml` (dirs `gapps`, `gapps/sysconfig` 0755) | 0644 | system_file |

`lumen_gapps_addon.sh` (exec at post-fs-data, like `lumen_blobs.sh`): only with `ro.lumen.gms=0` and the partition; not
when the boot rescue counter says this is the 3rd start of the slot in a row without boot_completed (then
the marker `/metadata/lumen_gapps_addon/off` = `<n> <slot> <ro.lumen.build_id>` keeps it off on that slot and build
until the installer's `gapps` turns it on again; another slot or build ignores it). An update slot that the OTA
gate can still roll back (`/metadata/ota/snapshot-boot` names the other slot, `ro.lumen.ota.gate` not 0, no
`no_rollback` for this slot: the rule of `lumen_rescue.sh`) never gets the marker: the gate rolls back at its 4th
attempt to the old slot with its Google services, and a 3rd start that completes keeps them on the new build
(up to 1.0.9 the 3rd start wrote the marker, so one rough first start of an update left the new build without
Google services for good). Each boot run with the partition adds one line to `/metadata/lumen_gapps_addon/log.txt`
(slot, build, start number, update slot, result, time; `log.old` at 16 KiB), read with `adb root` +
`adb shell cat /metadata/lumen_gapps_addon/log.txt`;
`blockdev --setro`, ext4 mounted read-only at `/mnt/lumen_gapps_addon` with `context=u:object_r:system_file:s0`
(MindTheGapps' own installer labels every file system_file; the Z9X runs SELinux permissive anyway), nosuid,
nodev; `MANIFEST` must name an allow-listed zip and repeat exactly its file lines; every file present with its
size, nothing else (metadata only: no hashing of ~450 MB while init waits, no unzip at boot); then read-only,
lower-only overlays: the image's sysconfig layer over `/system/etc/sysconfig` (SetupWraith's wizard and boot
receiver off, GMS's update screen off, the 4 packages not stopped: the Google entries of the Google edition's
z9x.xml), the partition's `product`, `system_ext/priv-app`, `system_ext/etc/permissions`, `system/app`,
`system/etc/permissions` over the same `/system` paths (no `lumen_blobs` target is under any of them). One
overlay fails: all are unmounted again. Finally `ro.com.google.gmsversion` (MindTheGapps' `gapps.rc` value; the
add-on leaves that file out because init parses `/product/etc/init` before the mount). Result
`sys.lumen.gapps_addon` = `ok` | `none` | `skip` | `off` | `bad:<why>`, `sys.lumen.gapps_addon.zip` = the zip's sha256.
The one repair (boot run only, when every mount failed): the install from Lumen OS Live between the rename of the
add-on's erofs volume name and the fix wrote the 17-byte `lumen_gapps_addon` into the 16-byte
volume_name, so its last byte (0x6e) sits in feature_incompat and every stock kernel refuses the partition. When the
first 4 KiB are exactly that writer's (`sbwhy`: nothing before the superblock, its fixed fields, no checksum or compat
feature, the old name and 0x6e, the rest zero, its block count within the partition, the add-on's root inode), the
20 bytes at 1088 become the fixed writer's (`lumen_gapps`, feature_incompat 0): read-write only around that one
write (`conv=fsync`), read-only again, buffers flushed, read back, then the mount again. Once per unit: the marker
`/metadata/lumen_gapps_addon/repair` = `try|done|fail <slot> <build> [why]` before the write and after the read-back;
with it, never again. Anything else is refused without a write; the log line says `repair:refused <why>`,
`repair:failed <why>` or `repair:done`. The heads it goes by: `release/ota/test/gapps_heads` (`gapps.sh` repairs
broken.hex into fixed.hex; the Lumen OS Live writer's own host test holds both to the writer and to the stock kernels).
Bounded: one 2 s budget for the whole run (`bad:slow` when used up), the ext4 mount 2 s, each tree listing
1 s: at most about 3 s while init waits (the PWM watchdog margin is ~7 s).
Any failure: the system starts without Google services. The partition is not in /data (kept by factory
resets) and is kept by Lumen OS updates because every payload is PARTIAL (release/ota/image/README.md). The add-on's files are
byte for byte the Google edition's MindTheGapps members minus the five it already dropped (Katniss,
DfuService, GoogleOneTimeInitializer, GoogleCalendarSyncAdapter, GoogleFeedback) and minus the two LineageOS
helpers that are not in the zip (LineageCustomizer, LineageGoogleSetupWraithOverlay).

Gates: `lumen_v1.sh` preflight (`gapps_preflight`: the rc is the one exec, the script's only mounts, setprops
and writes, its one repair write bounded to those 20 bytes, no unpacking, no read-write mount; the allow-list = the
installer's copy and passes
`release/ota/gapps_allow.py check`; the sysconfig layer = z9x-sysconfig.xml minus z9x-sysconfig-nogms.xml),
`check_image.py --variant public` (`check_gapps_addon`: byte-identical, modes, labels, allow-list rules).
Host tests: `sh release/ota/test/gapps.sh` (suite gapps_addon, mutants `gapps_mutate.py`),
`bash release/ota/test/gapps_preflight.sh` (suite gapps_preflight), `bash release/ota/test/installer_gapps.sh`,
`bash release/ota/test/public_members.sh`.

## 3. Properties and broadcasts the projector app may use

| Name | Values | Meaning |
|---|---|---|
| `sys.lumen.ota` | `none`, `pending`, `marked`, `merging`, `unhealthy`, `rollback`, `rolledback` | `pending` = this boot runs an unverified update slot: **never do a boot-dark power-off while pending** (a boot loop must look like a boot loop, so the gate can roll back). `unhealthy` (new in 1.0.1) = the update slot runs and cannot (or need not) roll back any more, but a health check failed or the boot HAL refused the mark; never a reboot |
| `sys.lumen.ota.why` | short text (<= 90 chars) | why `unhealthy`, or why a rollback was not possible (`no rollback: ...`); empty otherwise. For the updater to show next to `unhealthy` |
| reboot reasons | `reboot,lumen-ota` (updater), `reboot,lumen-ota-rollback`, `reboot,lumen-ota-stuck` (gate: 8 min without boot_completed and no rollback possible), `reboot,fastboot` (boot rescue) | attended reboots: no boot-dark power-off |
| `sys.lumen.ota.busy` | `1` while the updater downloads/installs, else `0` (best effort `SystemProperties.set`) | do not enter STR / real power-off while `1`; the updater also holds a partial wake lock while `update_engine` writes |
| broadcast `org.lumen.updater.action.OTA_STATE` | extras `busy` (boolean), `state` (string: idle, downloading, installing, ready, error) | sent to holders of the signature permission `org.lumen.updater.permission.OTA_STATE` |
| provider `content://org.lumen.updater/state` | `call("state", null, null)` -> Bundle {busy, state, version, ready, progress} | read permission `org.lumen.updater.permission.OTA_STATE` (signature) |

For Z9X Home (C17, "Update ready" badge): the same provider; `ready=true` means "restart to finish",
`state=available` means an update can be downloaded. Open the updater with
`new Intent("android.settings.SYSTEM_UPDATE_SETTINGS").setPackage("org.lumen.updater")`.

For Setup Done (C17): show "Protected video components missing" when `sys.lumen.blobs` is set and not
`ok` (public images only; the property is absent on the private image). Since the public 1.0.1 image the
same files also carry the audio: `missing` there also means no sound from the projector.
