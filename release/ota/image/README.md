# The pieces of the image for updates, for the first start and for the files of the manufacturer

The recipes of the images place these files as they are (`image-plan/layer/parts/update_client.tsv` and the recipe of the
line). Nothing here touches boot, vbmeta, vendor or any XGIMI partition, but for the three exceptions that the head of
`lumen_ota.sh` names.

## 1. Every projector that takes updates

| Source (`release/ota/image/`) | Image path | Why |
|---|---|---|
| `lumen_ota.rc`, `lumen_ota.sh` | `system/etc/init/lumen_ota.rc`, `system/etc/lumen/lumen_ota.sh` | the boot gate: takes an update back that does not start, tells the updater what it sees, and is the way out of a start that never completes |
| `lumen_ota_hal.sh`, `lumen_ota_escape.sh`, `lumen_ota_finish.sh` | `system/etc/lumen/` | the parts of the gate that it reads when it needs them: the boot HAL and the settings of the model, the way out of a start that never completes, the last copy of an update |
| the model's `ota_gate.conf` | `system/etc/lumen/ota_gate.conf` | what differs between the models: the way to the boot HAL, the services that must run, the limits, the last step |
| `lumen_escape.rc`, `lumen_escape.sh` | `system/etc/init/lumen_escape.rc`, `system/etc/lumen/lumen_escape.sh` | the watch over a start that never completes |
| `lumen_update_verifier.rc` | `system/etc/init/update_verifier.rc` | **replaces** the base member (same service name; stock behaviour on normal boots) |
| `lumen_areas.rc` | `system/etc/init/lumen_areas.rc` | only a projector with one half: the count of the starts at init, and the root side of an update |
| `lumen-updater-default-permissions.xml` | `system/product/etc/default-permissions/lumen-updater.xml` | POST_NOTIFICATIONS pre-grant |

The Z9X alone has the boot rescue before the gate: `lumen_rescue.rc` and `lumen_rescue.sh` (three failed starts in a row,
then fastbootd; `ro.lumen.rescue=0` turns it off).

What ends a start that never completes (8 starts of system_server, or 15 minutes awake):

1. An update: the gate goes back to the other half after 4 starts of system_server or of zygote or 8 minutes, and at the 4th attempt. Zygote is counted because
   system_server counts its starts itself, and one that dies before its code runs, as with a broken `services.jar`, never does.
2. The first start after an install for good: back to the stock system in the other half, on erased data. Only while this half
   has never completed a start and the other one is proven to hold the stock system that the installer left there. With one half the next start does it.
3. No proven way back: `last=` of `ota_gate.conf`. `fastbootd` on the HB. `restart` on the others: at most three restarts in a
   row, and only for a half that never completed a start, so that the bootloader takes its tries of it.
4. Lumen OS Live: a restart, which is the stock system.

**One half** (`hal=areas`, the Play 6). There is no slot and no boot HAL, and the boot loader counts nothing. Two areas stand in for the halves, and the partition table of super for
the HAL: which one starts is what its first table names, and the second table keeps the one before ([lumen-areas](../../../apps/core/lumen-areas/README.md)). So `lumen_ota.sh early` counts the starts of a new
version at `init`, in one sector of misc, and puts the one before back at the 4th. The first start after an installation is counted there too, and what comes back then is the system of the maker, with empty data. The watch of the gate begins at `init` too and gives a start 150 seconds behind odsign
(`devices/g0058/image/ota_gate.conf`), because init can stand still before it says `pending`, and without a way back it leaves the start alone. The state files of the gate lie in `/data/misc/lumen_ota`, because such a system has no `/metadata`.

`ota_props.txt` has the properties of the Z9X. `./gradlew :ota-image:check` plays all of it, with the data of every family, a boot HAL and a bootloader that keep the
halves in misc, and the boot rescue (`test/kotlin/org/lumen/ota/start`).

`ro.lumen.keys=release` is true only in an image that was packed with its signed files (`tools/sign/README.md`). An unsigned one goes nowhere.

## 2. The files of the manufacturer

No image has a file of MediaTek or XGIMI. The projector gives them itself: the install for good out of a trial of Lumen OS Live
(`vendors/xgimi/apps/live-installer`, `Blobs.java`) copies them from the user's own stock system into the logical partition
`lumen_blobs_<slot>`, a trial reads them from the stock half, and `lumen_blobs.sh` bind-mounts them at boot (post-fs-data exec,
after init.rc's part: default mount namespace, APEXes active; before `on boot`, where audioserver, the vendor audio HAL and the
codecs start). The table is the one of the Z9X. Every other model has the same reader with a `blobs.conf` and a list of its own
(`image-plan/layer/parts/blobs_reader.tsv`).

| Source | Image path | Mode | Label |
|---|---|---|---|
| `lumen_blobs.sh` | `system/etc/lumen/lumen_blobs.sh` | 0755 | system_file |
| `lumen_blobs_stock.sh` | `system/etc/lumen/lumen_blobs_stock.sh`, read in a trial alone | 0755 | system_file |
| `lumen_blobs.rc` | `system/etc/init/lumen_blobs.rc` | 0644 | system_file |
| `blobs_allow.txt` | `system/etc/lumen/blobs_allow.txt` | 0644 | system_file |
| `lumen_compat.rc` | `system/etc/init/xgimi_compat.rc` (**replaces** the base member) | 0644 | system_file |
| 0-byte files | the 6 placeholder paths of `blobs_allow.txt` under `system/` (`system/system_ext/lib{,64}/libc2plugin_store.so`, `.../vendor.mediatek.hardware.c2.info@1.0.so`, `system/lib{,64}/libcodec2_soft_common.so`) | 0644 | **system_lib_file** |

The `bind=` lines of `blobs_allow.txt` have no placeholder: `lumen_blobs.sh` binds the user's copy
straight over `/vendor/etc/audio_policy_configuration.xml` and
`/apex/com.android.vndk.v34/lib{,64}/libstagefright_foundation.so`; without them the vendor audio HAL's primary module does
not load (**no sound**), so an install without `lumen_blobs` has no sound and no secure video. The
audio policy is XGIMI's stock file without the subwoofer port and AV3A profiles, derived
from the stock original by deleting lines (`from=<sha256>:<sed 'N,Md'>`). Set id `z9x-v61558-b` (9 files).

Which list an image has says `word.ALLOWF` of its model. The RS 20 models on the stock v1.6.52 have their own one
(`vendors/xgimi/firmware/rs20-1.6.52/image/rs20_1652_blobs_allow.txt`, set id `rs20-v1652-a`): XGIMI changed the audio policy in that
version, so their copy is made of another original. The other eight files are the same.

`lumen_blobs.sh` works in its own tmpfs `/mnt/lumen_blobs` (required: `/mnt` is noexec and a bind keeps the
flags of its source mount), refuses a partition with an absolute or `..` member name (`bad:path`) or with
a link / device / fifo member or any entry that is not a directory or a regular file of at most 4 MiB
(`bad:entry`: checked before extracting, and again before hashing, against sparse giants), and
remounts the tmpfs read-only after the binds. Result `sys.lumen.blobs` = `ok` | `missing` | `partial` |
`bad:<why>` (`tmpfs`, `read`, `path`, `tar`, `entry`, `manifest`, or the first problem file).
`lumen_blobs_<slot>` survives Lumen updates only because they are PARTIAL payloads (`UpdateRules`
of the project `release` refuses every other one); a non-partial payload would delete it.

The policy of the images (`image-plan/policy`) refuses an image that has a file of these lists with a content, and
every step of a release asks the finished one. Tests: `./gradlew :ota-image:check`.

## 2b. The Google services add-on

No published image has Google services. The user downloads the official MindTheGapps Android 14 ATV arm64 zip, or lets Lumen
OS Live download it. The install accepts it only when its sha256 has a block in `gapps_allow.txt`, builds an erofs image of
exactly the listed files (each checked by sha256, owner root, 0755 / 0644, `system_file` on every inode, then `MANIFEST`) and
writes it into the logical partition `lumen_gapps_addon_<slot>` (`vendors/xgimi/apps/live-installer`, `Google.java` and `Erofs.java`).

The installer for a computer made that partition until 2026-12: as ext4, filled on the projector, or as the same erofs image. Such
projectors keep it across updates, so `lumen_gapps_addon.sh` mounts erofs (with `context=`, then without), then ext4, with the
same checks; `sys.lumen.gapps_addon.fs` says which.

| Source | Image path | Mode | Label |
|---|---|---|---|
| `lumen_gapps_addon.sh` | `system/etc/lumen/lumen_gapps_addon.sh` | 0755 | system_file |
| `lumen_gapps_rights.sh` | `system/etc/lumen/lumen_gapps_rights.sh` | 0755 | system_file |
| `lumen_gapps_addon.rc` | `system/etc/init/lumen_gapps_addon.rc` | 0644 | system_file |
| `gapps_allow.txt` | `system/etc/lumen/gapps_allow.txt` | 0644 | system_file |
| `lumen-gapps-addon-sysconfig.xml` | `system/etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml` (dirs `gapps`, `gapps/sysconfig` 0755) | 0644 | system_file |

`lumen_gapps_addon.sh` (exec at post-fs-data, like `lumen_blobs.sh`): only with `ro.lumen.gms=0` and the partition; not
when the boot rescue counter says this is the 3rd start of the slot in a row without boot_completed (then
the marker `/metadata/lumen_gapps_addon/off` = `<n> <slot> <ro.lumen.build_id>` keeps it off on that slot and build;
another slot or build ignores it). An update slot that the OTA
gate can still roll back (`/metadata/ota/snapshot-boot` names the other slot, `ro.lumen.ota.gate` not 0, no
`no_rollback` for this slot: the rule of `lumen_rescue.sh`) never gets the marker: the gate rolls back at its 4th
attempt to the old slot with its Google services, and a 3rd start that completes keeps them on the new build
(up to 1.0.9 the 3rd start wrote the marker, so one rough first start of an update left the new build without
Google services for good). Each boot run with the partition adds one line to `/metadata/lumen_gapps_addon/log.txt`
(slot, build, start number, update slot, result, time; `log.old` at 16 KiB), read with `adb root` +
`adb shell cat /metadata/lumen_gapps_addon/log.txt`;
`blockdev --setro`, erofs (or ext4, on a projector that a computer once filled) mounted read-only at `/mnt/lumen_gapps_addon` with `context=u:object_r:system_file:s0`
(MindTheGapps' own installer labels every file system_file; the Z9X runs SELinux permissive anyway), nosuid,
nodev; `MANIFEST` must name an allow-listed zip and repeat exactly its file lines; every file present with its
size, nothing else (metadata only: no hashing of ~450 MB while init waits, no unzip at boot; one `find` lists the
partition and one `awk` compares); then read-only,
lower-only overlays: the image's sysconfig layer over `/system/etc/sysconfig` (SetupWraith's wizard and boot
receiver off, GMS's update screen off, the 4 packages not stopped: the Google entries of the Google edition's
z9x.xml), the partition's `product`, `system_ext/priv-app`, `system_ext/etc/permissions`, `system/app`,
`system/etc/permissions` over the same `/system` paths (no `lumen_blobs` target is under any of them). One
overlay fails: all are unmounted again. Finally `ro.com.google.gmsversion` (MindTheGapps' `gapps.rc` value; the
add-on leaves that file out because init parses `/product/etc/init` before the mount). Result
`sys.lumen.gapps_addon` = `ok` | `none` | `skip` | `off` | `bad:<why>`, `sys.lumen.gapps_addon.zip` = the zip's sha256,
`sys.lumen.gapps_addon.ms` = how long init has waited; a problem report has all of them (`props.txt`).
The one repair (boot run only, when every mount failed): the install from Lumen OS Live between the rename of the
add-on's erofs volume name and the fix wrote the 17-byte `lumen_gapps_addon` into the 16-byte
volume_name, so its last byte (0x6e) sits in feature_incompat and every stock kernel refuses the partition. When the
first 4 KiB are exactly that writer's (`sbwhy`: nothing before the superblock, its fixed fields, no checksum or compat
feature, the old name and 0x6e, the rest zero, its block count within the partition, the add-on's root inode), the
20 bytes at 1088 become the fixed writer's (`lumen_gapps`, feature_incompat 0): read-write only around that one
write (`conv=fsync`), read-only again, buffers flushed, read back, then the mount again. Once per unit: the marker
`/metadata/lumen_gapps_addon/repair` = `try|done|fail <slot> <build> [why]` before the write and after the read-back;
with it, never again. Anything else is refused without a write; the log line says `repair:refused <why>`,
`repair:failed <why>` or `repair:done`. The heads it goes by: `release/ota/image/test/gapps_heads` (`GappsAddonTest` repairs
broken.hex into fixed.hex; the Lumen OS Live writer's own host test holds both to the writer and to the stock kernels).
Bounded: no step begins once 4 s are over (`bad:slow`), and a try to mount or the listing ends after 2 s, so init waits
6 s at most (the PWM watchdog margin is ~7 s). A slow start is not kept, the next one tries again. The Z9X HB took
1.9 to 2.15 s with a process for each file, and the limit was 2 s: that is why the listing is one process now.
Behind the start the service `lumen_gapps_rights` (`lumen_gapps_rights.sh`) puts right what is left:
Android gives the add-on's `default-permissions` only at the first start with a new `ro.build.fingerprint`, so apps that were
away in that start, or in any later one, are without them; the script gives what nobody has decided, once for each build and
after each start without the add-on (`/data/lumen/gapps_rights`). In a start without it, Google Play services and the remote
service of Android TV that are left in /data cannot run without their rights and crash at every start; they are switched off until
the add-on is back (`/data/lumen/gapps_parked`), and an app that the user switches on again stays on. Result
`sys.lumen.gapps_addon.rights` = `same` | `given:<n>` | `parked:<n>` | `failed`.
Any failure: the system starts without Google services. The partition is not in /data (kept by factory
resets) and is kept by Lumen OS updates because every payload is PARTIAL. The add-on's files are
byte for byte the Google edition's MindTheGapps members minus the five it already dropped (Katniss,
DfuService, GoogleOneTimeInitializer, GoogleCalendarSyncAdapter, GoogleFeedback) and minus the two LineageOS
helpers that are not in the zip (LineageCustomizer, LineageGoogleSetupWraithOverlay).

**In a file** (`ro.lumen.gapps.place=data`, the Play 6). A projector with one half has no partition for the add-on: its kernel has no erofs, and a new partition would mean to write the one table that starts, from the
running system. So the same reader takes an ext4 in the file `/data/lumen/gapps.img`, and nothing is written but files on the data partition. The worst that can come of it is a start without Google. It is no folder: Android
switches case folding on for its data, and the kernel refuses a folder of such a file system as a layer of an overlay (`overlayfs: filesystem on '%s' not supported`).

| who | what |
|---|---|
| the page Google services (`GoogleActivity` of `vendors/xgimi/apps/live-installer`, opened by a row in Settings > About) | off until somebody presses Add. Downloads the package of the image's list (`gapps_allow_arm32_lean.txt`, 17 files, 169 MiB) and asks for the rest. After a start without them it says why: Add for files that are not right, a restart for anything else, and Remove for both |
| `lumen_gapps_data.rc`, `GoogleMain`, `GoogleFile`, `LoopDrive` | make an ext4 in `/data/lumen/gapps.img.new` with the image's `mke2fs`, unpack into its mount, each file by its digest, bring all of it to the disk and give it its name at last. `gapps_state/whole` has its digest, so that nobody downloads twice. Remove is a mark, `gapps_state/unwanted`, because the running system uses the file |
| `lumen_gapps_addon.sh` | a loop device over the file, read-only, mounted where the partition would be, then the same comparison, limits and overlays. The device goes with its last user. It counts its starts itself (`gapps_state/count`): the third one in a row without an end goes without Google, `gapps_state/off` keeps it so for this half and build |
| `lumen_gapps_addon.sh leave` | at a shutdown, asked by `lumen_gapps_data.rc`: the seven mounts go out of the way, and the file is let go when the last program that uses it ends. Else the data partition could not be unmounted |
| `lumen_ota_escape.sh` | a start with the add-on that hangs for 15 minutes, or whose system_server dies 8 times: off, and one restart. An update on trial is judged by the gate first |
| `lumen_gapps_rights.sh` | behind a start: ends the count, writes down which packages came out of the add-on, and after a Remove takes the file and these packages away |

An update of Lumen OS never touches the file, and both versions read it. A factory reset takes it away. Seen in a virtual machine (a kernel 5.15 of Google, the shell, toybox, awk and mke2fs of the check image, a data partition with
case folding): the refusal of a folder, the file made and read, six overlays, and after `leave` and the end of a program with an open file no loop device is left. The kernel of the Play 6 is 4.19, and it has mounted its own modules
(APEX) the same way at every start. Not known: how long the reader takes there, and whether Google takes the sign-in. `GoogleFileTest` has the root side, `GappsAddonTest`, `GappsRightsTest` and `OneHalfTest` the scripts.

Gates: the plan of each model (`image-plan/layer/parts/gapps_addon.tsv`: the files byte for byte with their modes and labels) and
`./gradlew guardAddOns` for the lists. `./gradlew addOnList -Pdownload=<zip> -Purl=<address>` prints the block of a new download. Its tests:
`GappsAddonTest` and `GappsRightsTest` of `./gradlew :ota-image:check`.

## 3. Properties and broadcasts the projector app may use

| Name | Values | Meaning |
|---|---|---|
| `sys.lumen.ota` | `none`, `pending`, `marked`, `merging`, `unhealthy`, `rollback`, `rolledback` | `pending` = this boot runs an unverified update slot: **never do a boot-dark power-off while pending** (a boot loop must look like a boot loop, so the gate can roll back). `unhealthy` (new in 1.0.1) = the update slot runs and cannot (or need not) roll back any more, but a health check failed or the boot HAL refused the mark; never a reboot |
| `sys.lumen.ota.why` | short text (<= 90 chars) | why `unhealthy`, or why a rollback was not possible (`no rollback: ...`); empty otherwise. For the updater to show next to `unhealthy` |
| `ro.lumen.restart_word` | `shell` on the Play 6, else not there | the word that the reason of a restart begins with there, `reboot,shell,lumen-ota`: its boot loader switches the projector off after a reason that it does not know. Apps restart through `Reboot` of [lumen-system](../../../apps/core/lumen-system/README.md) |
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
