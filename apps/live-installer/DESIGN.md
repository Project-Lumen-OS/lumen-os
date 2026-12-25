# LumenDsuInstall: install Lumen OS from a DSU try, without a computer (design, 2026-11-08)

> **Rules.** Live writes of this path on their own only on the **Z9X HB G0130 on stock 6.16.24** (section 4.2:
> the HB is gated row by row on model code x stock version in `Revisions.java`, verdicts from the support matrix
> the design notes), with a verified HB restore stick. In code: `Profile.LIVE_MODELS = [G0130]`
> and `Revisions.live("hb") = [G0130 6.16.24, G0130 6.17.12, G0148 6.17.12]` (tests pin both; the G0148 row opened
> on 2026-11-11 for the public beta 1.0.10-beta9, before a live G0148 test). Since 2026-11-11 (
> decision, his own unit) the **Z9X G0082 on stock 6.15.58 and 6.15.62** writes for real too, gated the same way
> (`Revisions.live("z9x")`, 6.15.19 plan and dry run only; the design notes), and every write of every
> model passes `Engine.WriteGuard` (section 4.3); since 2026-11-13 the **X50 Ultra G0111 on stock 1.2.64**
> writes for real too (`Revisions.live("x50")`; the Ultra Max G0100 stays trial only, `Revisions.G0100_LIVE = false`
> until a real Ultra Max dump is checked; 1.2.54 plan and dry run only; the maintainer switch of beta1..beta3 is gone; preconditions, write plan and GO in
> the design notes); since 2026-11-14 the X50 images and since an earlier change the TITAN images carry
> the shared updater, so on every model the stock vbmeta gets flags 3 after the verified switch (updates go to the
> stock slot); RS30 (G0155) and Play 6
> (G0058) are refused by model. Nothing in this document was run on a projector.

Labels: **PROVEN** = live on a unit (date), or a host test against real stock bytes / the real image scripts.
**LIKELY** = follows from proven facts and AOSP source. **UNPROVEN** = needs the HB live test (section 8).

## 1. What it does

Lumen OS runs as a DSU try on top of stock (`ro.gsid.image_running=1`; how it got there: LumenFlasher TRY, or adb
with `gsi_tool`, PROVEN on a test Z9X 2026-11-08 with the stock gsid). The Setup welcome screen and the
Updater then offer **Install Lumen OS on this projector**. The app (`org.lumen.dsuinstall`) shows the read-only
check, asks twice (the second time: erase everything), and the root side writes Lumen OS into the **inactive** A/B
slot. The stock slot stays as it is and is the A/B fallback until the first Lumen OS update.

Parts:
- `src/.../Engine.java`: checks, plan, install; `Lp` (LP metadata), `Misc` (A/B block + BCB), `Avb` (footer, hash
  tree, vbmeta flags), `Blobs` (codec/audio files, ustar), `Apex` (stock APEX payloads), `Ext4` (read-only ext4
  reader for those payloads), `Profile` (per model).
  Pure Java, no `android.*`: the host tests run the same classes against a fake projector.
- `src/.../RootMain.java` + `AndroidDevice.java`: root entry under `app_process` (`probe | check | dry ID |
  install ID | reboot`), tools of the image (`dmctl`, `mount`, `losetup`, `gsi_tool`, `service`/`bootctl`).
- `src/.../InstallActivity.java`: the UI; sets `sys.lumen.dsu.request` / `.confirm`, follows `sys.lumen.dsu.*`.
- `image/lumen_dsu_install.rc` + `.sh`: init services, every trigger gated on `ro.gsid.image_running=1`; kill switch
  `ro.lumen.dsu_install=0`. Integration: `image/INTEGRATION.md`.

## 2. The flow (all writes on the target slot t; s = running stock slot)

`check` (read-only; mounts stock partitions read-only and unmounts them):
model/profile, DSU running, the image is Lumen OS for this model (HB `ro.lumen.device=goat_elegant`, 32-bit; Z9X
`ro.lumen.version` + `ro.lumen.image_family=z9x`, no `ro.lumen.device`, 64-bit), orange, A/B + dynamic + VAB, misc A/B block valid and **s marked
successful with tries left and not verity-corrupted** (MBOOT is U-Boot `android_ab`: it skips a slot without tries
or with verity_corrupted even when it is marked successful), no stock update pending in `/metadata/ota` (`snapshot-boot`,
or `state` Unverified..MergeFailed: refusal `ota`, the user waits on stock), no `-cow` in the running table (an update
still using them, by `snapshots/<name>` or a `<name>-base|-src|-cow-img|-user-cow*` device: `ota`, otherwise the
leftovers of a finished update, which libsnapshot drops only when the next update starts: refusal `leftover`, waiting
never helps, only a stick restore or the computer install clears them, `Snapshots.java`, tests `ota:`, mutants
`tools/devices/test/dsu_ota_mutate.py`), the plan of the new table fits,
static slot partitions (must-be-same equal; copy-list noted), vbmeta, every allow-listed codec/audio file found
with the right sha256, boot HAL client kind, gsid. Info lines: keep plugged in (battery n/a), restore stick, erase.
The **plan id** = sha256 over everything the install will do (tables, extents, slot hashes, vbmeta, blobs image,
A/B block). `install` runs only with the id the user confirmed and re-checks everything first (stale id: nothing
written, host test).

`install`:
1. **verify**: the running DSU image (the dm device under `/`, `system_gsi`) against its own AVB hash tree, full
   recomputation (avbtool algorithm) + sha256. A damaged DSU file stops here, nothing written (host test).
2. **unbootable**: boot HAL `setSlotAsUnbootable(t)`, read back by tries (AOSP libboot_control sets tries 0 and
   successful 0 and KEEPS the priority; AOSP and MBOOT judge a slot by its tries, never by the priority): MBOOT never
   tries a half-written t.
3. **backup**: LP metadata area, misc head, `vbmeta_t`, every slot-t partition about to change, to `/data/lumen_dsu`
   (the DSU's own /data; for a retry, lost with the wipe).
4. **slots**: per-model partitions that differ are copied s -> t and read back (HB: optee, armfw, xgimiconfig;
   Z9X since 2026-11-11 the HB rule: optee, owl, satf, xgimiconfig). Neither copies
   vbmeta_system since 1.0.10-beta4: vbmeta_t has verification off, so neither MBOOT nor first-stage init reads the
   chained vbmeta_system_t, and it stays on the HB NEVER-WRITE list (`devices/g0130/install/RUNBOOK.md`).
   Must-be-same (HB and Z9X: boot, dtbo, mboot, tvconfig, tvservice, bootdata): any difference
   stops the check (never ours to write; boot/bootloader stay untouched).
5. **vbmeta**: `vbmeta_t` = `vbmeta_s` with flags |= 3 (HASHTREE_DISABLED | VERIFICATION_DISABLED, the value
   `fastboot --disable-verity --disable-verification` leaves; the install guides use it). `vbmeta_s` of stock is
   left alone until the switch is verified (step 10a).
6. **system**: `system_t` = the running image incl. its footer, through `dmctl create lumen_dsu_system linear` over
   exactly the planned extent of super; read back by sha256.
7. **blobs**: `lumen_blobs_t` (4 MiB, group `default`, as fastbootd creates it) = ustar of MANIFEST + the files.
   Since 1.0.10-beta6 MANIFEST also holds the record of the stock system kept in slot s: `stock_slot=_s`,
   `stock_system=<first sector of system_s in super>:<sha256 of the 4096 bytes there>` and
   `stock_table=<byte offset of slot s's primary LP metadata>:<sha256 of its first 80 bytes>` (magic, versions,
   header and tables checksums: any rewrite of slot s's table changes them). Sectors, not bytes: the device shell
   computes in 32 bits. The installed slot t's own table names only `_t` partitions (as libsnapshot writes a
   target table), so `system_s` is not mapped there and `lumen_ota.sh` reads both from super. `lumen_blobs.sh`
   reads only `set=` from MANIFEST.
   Source: the stock slot read-only (`system_s`, `system_ext_s`, `product_s`, `vendor_s` from their dm devices; for
   `/apex/<name>/...` the stock APEX whose `apex_manifest.pb` name matches: an ext4 `apex_payload.img` is read
   in-process by `Ext4` and the file copied to the work dir, any other payload type is loop-mounted read-only at its
   offset; `.capex` inflated first), with the `from=` derivation; else the source slot's own `z9x_blobs_s` (a slot that
   runs public Lumen OS). Allow-list = the running image's `/system/etc/lumen/blobs_allow.txt`, the same file its
   `lumen_blobs.sh` checks at boot (host test: that script accepts our partition with the real Z9X and HB lists).
   A stock partition the running DSU system already uses (the stock `vendor_s` is the DSU's `/vendor`) is never
   mounted a second time: `Mounts` finds the mount point whose device is it or stacks it (major:minor from sysfs,
   through every device-mapper layer: live HB beta3 trial, `/vendor` = dm-verity over `vendor_a`, the second mount
   failed with "Device or resource busy"), and if a mount is still refused as busy while the device-mapper stack
   mounted at `/<name>` holds exactly that partition, the files are read there. Same rule for system, system_ext and
   product (normally not mounted in a DSU try: the image's skip_mount.cfg and the DSU's own system); the sha256
   check of the allow-list stays.
   Only a stock vendor or odm is ever read where the running DSU system uses it: its system, system_ext, product and
   /apex are the GSI's own. Every stock path is resolved inside the stock slot's own mounts, with links followed by
   hand (an absolute target is a stock path again: the stock `/system/system_ext -> /system_ext` is the stock
   system_ext_a, never the running one), and the file must lie under a stock mount. An APEX is found as an .apex /
   .capex file (ext4 payload read in-process, else mounted read-only) or as a FLATTENED folder matched by its apex_manifest name: the stock HB
   (Android 13, ro.apex.updatable unset) has `/system/apex/com.android.vndk.current` = com.android.vndk.v33. Live HB
   beta4 trial: before this the search skipped that folder, followed the absolute system_ext link into the running
   Lumen and found the GSI's VNDK v33 copy (sha256 1c11aeff..., refused by the allow-list, nothing written).
   Live Z9X trial 2026-11-11 (first install from a trial on stock 6.15.58): the check failed with
   `etc/xgimi/libstagefright_foundation.so: not found in the stock slot`. The stock VNDK APEX is
   `/system/apex/com.android.vndk.current.apex` (com.android.vndk.v34, stored, ext4 payload at offset 4096) and was
   reachable only through `losetup` + `mount` of that payload, a path no unit had run before; the message carried no
   reason. Now an ext4 payload is read in-process (`Ext4`: extents and block maps, 32/64-bit descriptors, hashed
   folders, links; refuses inline data, encryption, compression, meta_bg, a pending journal), its file copied under
   the work dir's `apex/files/<name>/`, which counts as a stock root, and the blobs line names the reason when a stock
   APEX or a file in it cannot be read. Host proof: the real stock 6.15.58 VNDK APEX gives both allow-listed
   libstagefright_foundation files (d6cd92ce..., 8e36f8ea...) through the engine (test `apex-ext4`, real file from
   the maintainer's stock dump, never committed).
7b. **google** (section 2a): `lumen_gapps_addon_t` = the checked add-on image, only when Google services are Yes.
8. **table**: LP metadata slot t, primary + backup, then read back, the running slot's table re-hashed (must be
   unchanged), `system_t` / `lumen_blobs_t` re-mapped **through the new table** and compared again.
   New table: `system_t` and `lumen_blobs_t` fresh (1 MiB aligned, in gaps no copy of any metadata slot names; only when
   that leaves no room, once more with slot t's OWN old table counted as free, its COW partitions excepted unless
   `staleOld` proves them: an earlier install into t that never started keeps system_t, lumen_blobs_t and lumen_gapps_addon_t
   in that table, and without this a retry needs super twice over; on the real factory Z9X 6.15.62 head 415 of
   4404 MiB were left, a user report 2026-11-28. Slot t is unbootable before the first write, the running and the spare
   tables stay taken, the WriteGuard still refuses any write over the running table, and every plan that fits
   without it is unchanged byte for byte: replay of the real HB, X50, RS30 and Z9X heads, `Lp.Plan.reusedOld`);
   HB shares `vendor/product/system_ext` extents of s (KEEP, the image skips them), Z9X shares `vendor` and drops
   `product/system_ext` (as its computer install deletes them); `lumen_gapps_addon` of a Lumen source is not carried over.
9. **wipe**: BCB `boot-recovery` + `recovery\n--wipe_data\n--reason=lumen-dsu-install\n` in misc[0..2048] (same
   layout as the installer's Play 6 request, whose pinned sha256 the Java builder reproduces), read back.
10. **activate**: boot HAL `setActiveBootSlot(t)` (Z9X AIDL `service call` code 9, measured parser; HB the image's
    `bootctl`, the HIDL 1.2 client the HB OTA gate already uses), read back: t first with tries, not successful;
    s keeps its successful bit and tries. Otherwise: stock active again and t unbootable, judged ONLY by the A/B
    block read back (a "no" or a timeout of the HAL proves nothing); the wipe request and the slot-t table are taken
    back only when that read-back shows stock active and t unbootable. If t may be active, both stay (MBOOT must
    never meet an active t without its table) and the failure is reported as "check the slots" (review F1).
10a. **stock vbmeta** (1.0.10-beta6, decision 2026-11-10): only after step 10 read back slot t active,
    `vbmeta_s` = the same stock vbmeta with flags 3 (only the 4 flag bytes differ; skipped when it has 3 already).
    The first update goes to slot s and never writes vbmeta (`ota.conf` `ab_ota_partitions`), so without this the
    updated system would not verify and the updater refuses every update. Stock still starts with flags 3 (
    test of both slots with flags 3, 2026-10-29), so the way back stays. A failed write here is reported and leaves
    the beta5 layout (stock vbmeta verifying, updates refused, way back as before); nothing is undone.
11. **dsu**: `gsi_tool wipe` (scheduled while running; `disable` as fallback); the recovery wipe of /data and
    /metadata removes it anyway.

Then **Restart now** (`reboot,recovery`, only after a finished install): stock recovery (in the shared boot image,
equal in both slots by the check) wipes /data, then MBOOT boots t, Lumen OS setup. t fails its tries -> MBOOT goes
back to s (stock, on wiped data).

Failure handling (host tests for each): check fails / stale id / not live -> nothing written. Fail before the
switch -> t stays unbootable, the slot-t table is restored from the backup, the wipe request is taken back; stock
boots as before. HAL "success" with an unchanged A/B block -> back to stock. Anything else: the XGIMI stick.

## 2a. Google services: yes or no (2026-11-11, request)

The welcome screen has one switch, **Google services: Yes / No**. Lumen OS publishes one system image per projector,
without Google (rules: no Google edition is built or published); Google services are the add-on partition
`lumen_gapps_addon_<slot>` that the image's own `lumen_gapps_addon.sh` checks against `/system/etc/lumen/gapps_allow.txt` at every start.
So the choice never picks another system image (`Google.java`):

| trial image | Yes | No | default |
|---|---|---|---|
| no Google (`ro.lumen.gms=0`) with add-on support (allow-list with a `zip=` block + `lumen_gapps_addon.sh`) | the same verified trial image + a fresh `lumen_gapps_addon_t` | the image alone (as before) | what the trial runs with: Yes only when its own add-on is mounted (`sys.lumen.gapps_addon=ok`), else No |
| Google inside (`ro.lumen.gms=1`, lab only) | the image as it is | refused (no other image exists) | Yes |
| no add-on support | refused | the image alone | No |

- **Yes**: the app downloads the MindTheGapps zip named by the image's allow-list from its official URL (`url=`) into
  its own files folder (`Fetch.java` over the shared download of apps/core/lumen-download, the one the updater and
  Lumen Installer use: 4 to 8 range connections against the per-connection shaping of GitHub, every range kept after
  a cut, a cancel or a restart, a connection silent for 20 s dropped, a round without data for 30 s started again with
  a fresh link up to 5 times in a row without new bytes; a file of another size refused, sha256, marker). The check (`sys.lumen.dsu.google=on`, set by
  the app before the request) checks that file again (`Google.checkZip`: size and sha256 of the `zip=` line), builds
  the add-on image in the DSU's /data (`Erofs.java`: plain erofs, compact inodes, every inode labelled
  system_file, MANIFEST in the format of `installer/lib/gapps_fill.sh`, every file streamed from the zip and checked
  by sha256 and size against the allow-list; the layout depends only on the list, so the size is planned before the
  zip is read) and plans `lumen_gapps_addon_t` as one more fresh partition (group `default`, as fastbootd creates it on a
  computer install). A Lumen source slot's own add-on is replaced, never doubled.
- The plan id holds `google=on|off`, the add-on image's sha256, its size and the zip's sha256: a choice changed after
  the check is a stale plan (nothing written).
- Install step **google** (between blobs and table): the image written through `dm-linear lumen_dsu_gapps` over the
  planned extent, read back, and checked once more through the new table like system and blobs. No: the step only
  says so; the new table has no `lumen_gapps_addon_t` (checked).
- Refusals (check fails, nothing written): Yes without the download or with another file, Yes on an image without
  add-on support, No on an image with Google inside, an unknown choice word, Yes when the image's update channel is
  not a no-Google one.
- **Updates follow the choice** without any record: both choices keep the image's own no-Google channel
  (`update-<device>-nogms.json`, or its `-test` beta); an update writes only system (partial payload), and every
  partition it does not list, `lumen_gapps_addon` included, goes along to the updated slot (the same mechanism that keeps
  `lumen_blobs`, `release/ota/image/lumen_gapps_addon.sh` header). `Google.channel` is that rule; an image with Google inside
  follows its own channel, with Yes only.
- Proof: `test/GoogleTests.java` (choice, default, saved choice, channel, add-on image, fake HB end to
  end, refusals), `test/FetchTests.java` (the download against a GitHub-like server on a bad line: a speed limit per
  connection, a flow that goes silent after 16 KB, the whole path freezing again and again, a first answer that never
  comes, 404 and 503, a redirect off the hosts, resume after a cancel, the older one-connection .part), `test/gapps_image_tests.sh` (fsck.erofs, dump.erofs owner/mode/label, erofs_kcheck, the
  image's lumen_gapps_addon.sh `check` and boot run accept the add-on built from the fixture zip AND from the real
  MindTheGapps arm ATV zip of the HB), mutants `tools/devices/test/dsu_google_mutate.py`.
- Not proven on a projector: the HB kernel mounting this writer's erofs (fsck.erofs and the script accept it; the
  computer installer's mkfs.erofs image is the one proven live on hb-t9), Google sign-in after an in-trial install,
  an update keeping the add-on made this way.

## 2b. The lock of the final install (2026-11-11, request)

From the press on the confirm dialog's Install until the install ends (the success screen, then Restart) or stops
(the error screen), the remote must not leave or close the installer by accident. The install itself never depends on
the screen: `lumen_dsu_install` is an init service that runs RootMain as root under app_process, so closing, hiding or
killing the app does not stop a running install (it only follows `sys.lumen.dsu.*`). The lock keeps the user on the
progress so he sees the end. Layers (`InstallLock.java` holds the rules):

- **System lock**: the progress and its end run on `WriteActivity`, its own task with `android:lockTaskMode="always"`.
  Android honours "always" for privileged apps only (this APK is in /system/priv-app), and then locks the task as soon
  as it starts (ActivityTaskSupervisor.realStartActivityLocked, LOCK_TASK_AUTH_LAUNCHABLE_PRIV, Android 14 source):
  full lock task mode, no device owner, no allow-list, no confirm dialog. While it holds, the system refuses Home,
  the recent apps, Android settings and every other app's activity (also those that the remote's keys or HDMI-CEC
  would start), and global actions. The error screen ends it (`stopLockTask`, allowed for the task's own uid); the
  success screen keeps it, its only button is Restart. `InstallActivity` hands a running or finished install to it
  (`toWriteScreen`), so the screens before Install stay as leavable as before.
- **Keys of the screen**: `dispatchKeyEvent` + `onBackPressed` eat Back, Escape, Menu and every other key on the
  progress (only the volume passes) and on the success screen (volume, D-pad and OK for Restart pass).
- **Global keys** never reach any screen (GLOBAL_BUTTON broadcasts): the Z9X projector app (`sys/InstallGuard`, the
  first thing `KeyReceiver.handle` checks after the motor stop) ignores them all while `ro.gsid.image_running=1` and
  `sys.lumen.dsu.state=installing`: no quick panel, game menu, source chooser, voice assistant, screensaver, app key,
  focus overlay, no power key (no sleep, no power menu, the progress stays in view). Only a raised eye-protection
  mask still takes the gear. Lumen Home (`InstallGuard`) takes no key in that state and, should it ever come to the
  front, hands the screen straight back to the installer (`org.lumen.dsuinstall.action.INSTALL`, at most once a
  second). Bluetooth is never touched: the remote keeps working.
- **Screen and CPU**: the window keeps the screen on (FLAG_KEEP_SCREEN_ON, so no idle screensaver or sleep), and the
  root wrapper holds the kernel wake lock `lumen_dsu` for install / dry, so a sleep from outside (HDMI-CEC standby
  from a console, a timer) never suspends the SoC while slot t is written.
- **No dead end**: RootMain beats (`sys.lumen.dsu.beat`, a new value every 2 s while install / dry lives). A RootMain
  that ends without its own final state (killed, crashed) gets `failed` from the wrapper at once (a crashed check
  gets `blocked`); a heartbeat that stops for 30 s while the progress shows (the root side died with its wrapper,
  or never started) makes the app end the writing state (`failed`, msg "the installer stopped answering") and show
  the error screen: the keys come back in every case.
- Proof: `test/lock_tests.sh` (LockTests: writing rule, key rule over every key code, heartbeat watch,
  heartbeat; the wiring of manifest, InstallActivity, WriteActivity, RootMain), `test/wrapper_tests.sh` (wake lock,
  end states), mutants `test/lock_mutate.py`; the projector app `apps/LumenProjector/core/test/install` and Lumen Home
  `apps/home/test/install` (the rule). Not proven on a projector: the
  lock task mode on the Lumen TV framework (log line "lock task mode 1" of WriteActivity), Home refused while locked,
  the wake lock on the Z9X kernel. Live check without a write: `RootMain dry <plan>` from adb root sets the writing
  state, so the projector app's and Home's key rules can be tried during a dry run. Left as it is: a sleep timer set
  before Install still fades the picture out when it runs down (the install goes on under the wake lock), and a
  pulled plug still cuts the power.

## 3. Why not update_engine during the DSU

Not used by design, even if it accepted the payload: under Virtual A/B its COW images would live in the DSU's own
/data (`/data/gsi/ota` of `userdata_gsi`), which does not exist when slot t boots outside the DSU, and the data wipe
of the first boot would meet a pending merge. The direct path (LP table + dm-linear) has no state outside the two
slots and was already verified byte for byte against liblp on the HB and X50 super (flasherlib; the Java port gives
the same table as flasherlib on both real heads, host test).

## 4. Per model (Profile.java)

| | HB G0130 | Z9X G0082 | X50 G0111 |
|---|---|---|---|
| live | (G0130, 6.16.24) only; DRY or REFUSE rows by the matrix (4.2) | (G0082, 6.15.58), (G0082, 6.15.62); 6.15.19 DRY | (G0111, 1.2.64); G0100 1.2.64 and 1.2.54 DRY (2026-11-13, `G0100_LIVE` false) |
| image check | `ro.lumen.device=goat_elegant`, no abilist64 | `ro.lumen.version`, `ro.lumen.image_family=z9x`, no `ro.lumen.device`, abilist64 | `ro.lumen.device=g0111`, `ro.lumen.image_family=x50`, abilist64 |
| shared / dropped | vendor, product, system_ext / lumen_gapps_addon | vendor / product, system_ext, lumen_gapps_addon | vendor, product, system_ext / lumen_gapps_addon |
| copied s -> t if different | optee, armfw, xgimiconfig | optee, owl, satf, xgimiconfig | optee, owl, satf, xgimiconfig (vbmeta_system dropped 2026-11-13, HB review F5) |
| vbmeta of the stock slot | flags 3 after the switch (updates go there) | flags 3 after the switch | never written (no updater; an image with an update channel is refused) |
| must be equal | boot, dtbo, mboot, tvconfig, tvservice, bootdata | boot, dtbo, mboot, tvconfig, tvservice, bootdata | boot, dtbo, mboot, tvconfig, tvservice, bootdata |
| blobs | 4 MiB, `blobs_allow.txt` | 4 MiB, `blobs_allow.txt` | 16 MiB, `x50_blobs_allow.txt` (need=eye: nativeui) |
| boot HAL | `bootctl` (HIDL 1.2) | AIDL `service call` | AIDL `service call` (vendor `android.hardware.boot-service.default`) |
| /data | ext4 | f2fs | f2fs |
| offer | Setup welcome row + Updater (HB layers) + home-screen entry `.Offer` | home-screen entry `.Offer` (OfferReceiver) | home-screen entry `.Offer` (OfferReceiver) |

### 4.2 HB revisions: model code x stock version (`Revisions.java`, 2026-11-09)
The Z9X HB (goat_elegant, MT9660) ships under three model codes, **G0130, G0118, G0148**, on stock **6.16.24** and
**6.17.12**. The HB profile (partition layout, HAL, blobs size) is shared; what each revision may do is a data table,
not code: one row per (profile, model code, stock version) with a verdict and per-revision quirks, plus an `*` row per
model for every other version. `Profile.of` maps every model code of the rows to the HB profile; a goat_elegant code
without rows (e.g. G0101) is "not supported". The stock version is `ro.vendor.build.version.incremental` of the
running vendor (`v6.16.24`; in a DSU try `/vendor` is the stock vendor), fallback: the `v<x.y.z>:` segment of
`ro.vendor.build.fingerprint`; the Lumen Installer reads the same property on stock.

The verdicts are the support matrix of the design notes (section 5, 2026-11-09) applied to
THIS image. The maintainer's first rule ("real writes only for G0130 on 6.17.12 until the matrix says otherwise") was
replaced by the matrix: G0130 on 6.16.24 is the verified combination; 6.17.12 is "allow with changes" that this image
does not have yet (the 6.17.12 vendor gmpf HAL hash 715affd0 instead of 908de964, so LumenProjector / HbBoot / LumenInfo
latch closed: no menu, no boot handshake; and the 6.17.12 audio policy source 93a25325 the blobs list cannot derive).

| model | stock 6.16.24 | stock 6.17.12 | any other / unknown |
|---|---|---|---|
| G0130 (Product_dapengse) | **LIVE** (real install) | **LIVE** (2026-11-10, the 6.17.12 changes in the image) | REFUSE |
| G0148 (Product_dapengfhm) | REFUSE (cross-flashed: 6.16.24 has no G0148 config) | **LIVE** (2026-11-11, beta9, before a live G0148 test; was DRY) | REFUSE |
| G0118 (Product_dapenghm, the Z9X Flagship) | REFUSE (no unit on it was ever read) | **LIVE** (2026-12-01: boot chain, super layout and vendor byte-equal to the G0148 6.17.12 dump in six stock reports; only its own amplifier config differs, read by the vendor) | REFUSE |

- **LIVE**: check, dry run, real install. **DRY**: check and dry run; `sys.lumen.dsu.live=0`, a real install is refused
  before any write with a text naming the model, the stock version and the cleared rows; no switch opens it (the X50
  maintainer switch is not read for the HB). **REFUSE**: the check fails on the `revision` line, no plan id, no dry run.
- Quirks per row: `product` = the stock `ro.vendor.xgimi.product.name` of that model (mismatch: FAIL "cross-flashed";
  empty: WARN); `blobsSet` = the `set=` the image's blobs allow-list must carry for that stock (LIVE row:
  `hb-v61624-a`). For every HB row the stock vendor must have the model's own config folder
  (`/mnt/vendor/xgimiconfig/<model>/system.ini`; missing folder: FAIL, unreadable `/mnt/vendor/xgimiconfig`: WARN).
- The app shows its own localized text from `sys.lumen.dsu.model` / `.stock` / `.gate` (`gate_dry`, `gate_refuse`
  in `res/values{,-ru}`: "Модель G0148 с прошивкой 6.17.12 пока не допущена к установке из пробы ...").
- A matrix change goes into `Revisions.TABLE` row by row, each with its case in `DsuTests.revisions()` (every model x
  {6.16.24, 6.17.12, other, unknown}: verdict, published gate, dry run, real install or refusal with nothing
  written); 12 mutants of the gate (row flips, product, config, version parser, live reset) are killed by them.
- **The computer installer needs the same table** (not changed here, matrix section 6): `installer/lib/devices.conf`
  has one `hb.MODEL=G0130` and one `hb.VENDOR_OK=v6.16.24`. It needs a pair list (`hb.MODELS_OK=G0130:v6.16.24,...`,
  `MODEL` kept as the first entry for old readers) with the same verdicts, the product-name and xgimiconfig-folder
  checks, `SYSTEM_MAX` = 2021269504 (minimum over supported versions), per-version `from=` alternatives in
  `blobs_allow.txt` (6.17.12 source `93a25325...` with `282,285d;402,403d;440,442d` gives the allowed target
  `1f5cb656...`) in `lumen-install.sh` and `.ps1`, a Russian refusal naming model and version (G0118: "send a
  LumenDump"), and a case per model x version in `installer_hb.sh` / `installer_ps1_hb.sh`. The Lumen Installer APK
  takes the same rows from its signed list of projectors (`tools/devices/installer_index.py` builds it from this table).

### 4.1 X50 (G0111): facts from the full dump (2026-11-08)
Real bytes used by the host tests (never committed): the super head (first MiB = the earlier `x50_super_head.bin`,
sha256 `67d133c5...57a6`) and the misc A/B block. Everything else read on the builder.
- **Slots.** Stock runs `_a`; misc+0x800 is the AOSP `bootloader_control` (magic BCAB, CRC ok) with exactly the HB
  bytes: a priority 15, tries 2, successful; b priority 14, tries 3, not successful. misc[0..2048] (BCB) is zero.
- **Boot HAL.** vendor `android.hardware.boot-service.default` (rc `vendor.boot-default`, VINTF
  `IBootControl/default`, AIDL) = AOSP libboot_control on that block; it ran in the t7 DSU trial (pid 263,
  `IBootControl/default` in `dumpsys -l`). Codes 9 setActiveBootSlot, 10 setSlotAsUnbootable (AIDL order).
- **super.** All three metadata slots equal; only `system_a` 942546944, `vendor_a` 1543102464, `product_a`
  131313664, `system_ext_a` 33144832 bytes have extents, every `_b` is empty; groups `group_oem_a/_b` max 4613734400.
  Plan for the X50 DSU image (1006141440 bytes with its footer) + 16 MiB blobs: `system_b` at sector 5181440,
  `lumen_blobs_b` at 7147520, free 1874 MiB before, 898 MiB after, `group_oem_b` 2587 of 4400 MiB (host test).
  `vendor_b`, `product_b`, `system_ext_b` share the `_a` extents (read-only erofs; the installer's x50 profile keeps
  them too; the stock fstab mounts all four with `first_stage_mount,slotselect`).
- **Static slots.** Equal: boot, dtbo, mboot, tvconfig, tvservice, bootdata (sha256 in MANIFEST.txt). Different but
  the same firmware: vbmeta (same struct and descriptors, `avbtool info_image` identical, first difference at 8192),
  vbmeta_system (first difference at 4096, struct 3584 bytes), optee (FIT of 1666841 bytes identical, the rest
  differs), owl (first 8 MiB identical), satf (first 4 KiB identical): the tails are random filler in both slots.
  xgimiconfig: the same v1.2.64 ext4 tree (dirs of 29-Jun-2026 in both), `_a` mounted 3 times (rw, slotselect),
  `_b` never. So no side is newer; `_a` is the one that boots now: copying `_a` -> `_b` makes slot b bit for bit the
  slot MBOOT already boots (optee/owl/satf consistency holds by construction).
- **vbmeta.** Flags 0 in both slots, MBOOT 01.01.260629, `androidboot.verifiedbootstate=orange`. `vbmeta_b` =
  `vbmeta_a` with flags 3 (the state the Z9X computer install leaves; Z9X boots with it; on the X50 LIKELY, not
  proven). fstab: system `avb=vbmeta_system,avb_keys=/avb/...`, vendor `avb=vbmeta`, product/system_ext `avb`:
  with HASHTREE_DISABLED in the top-level vbmeta first-stage mounts them without dm-verity.
- **Wipe.** recovery is in the shared boot image; the history shows `reboot,factory_reset` on this unit (a stock
  recovery wipe has run here). fstab: userdata and metadata f2fs, `formattable`.
- **Way back.** fastbootd has no transport on the X50. The automatic safety nets are the first-start escape (section 5) and
  the A/B fallback (slot b fails its 6 tries -> MBOOT boots a, stock, on wiped data), plus the XR04E stick (the maintainer
  says it works; unverified).
  A Lumen that boots but is unusable is not a failed boot: from its adb root, `service call
  android.hardware.boot.IBootControl/default 9 i32 0` + reboot returns to stock (the design notes).


### 4.3 Z9X G0082 live (decision 2026-11-11) and the write guard

Our own Z9X (G0082, horse_popular, MT9952, stock 6.15.58 in slot a after a stick restore, bootloader unlocked
from the factory, MBOOT not ours) is the second live unit. Rows: `Revisions.live("z9x") = [G0082 6.15.58, G0082
6.15.62]` (the two stocks the Z9X computer install and OTA already support; the design notes: the 20
applied dtbo overlays, kernel, first stage, vbmeta keys and chains, VNDK APEX, c2 libs and the vendor HALs Lumen uses
are byte-identical), 6.15.19 DRY (older vendor, no dump of its super), every other version REFUSE. Stock product
`Product_dapeng`, blobs set `z9x-v61558-b` (the image's `/system/etc/lumen/blobs_allow.txt`, the same file since 1.0.8).
The image must say `ro.lumen.image_family=z9x` (an X50 image is also horse_popular). SELinux on the Z9X is permissive from the
bootloader command line (`androidboot.selinux=permissive`, dump `info/kernel_cmdline.txt`), so the platform-signed app
sets `sys.lumen.dsu.*` there as on the HB; the root work runs in `u:r:su:s0` (userdebug image).

What the Z9X install writes, all of it on slot b (t) unless said otherwise:
- slot b's two LP metadata copies in super (new table: `system_b`, `lumen_blobs_b`, `lumen_gapps_addon_b` with Google services
  Yes, `vendor_b` = the extents of `vendor_a`; XGIMI's `product` / `system_ext` left out as the computer install
  does); `system_b` / `lumen_blobs_b` / `lumen_gapps_addon_b` content through dm-linear devices over free extents only;
- `optee_b`, `owl_b`, `satf_b`, `xgimiconfig_b` = their `_a` copies, only where they differ;
- `vbmeta_b` = stock `vbmeta_a` with flags 3; `vbmeta_a` = the same, written only after slot b read back active (both
  open, as HB 1.0.10-beta6: an OTA from slot b writes slot a, whose vbmeta must already let any system boot);
- misc: the BCB wipe request (bytes 0..2047) and, through the boot HAL only, slot b unbootable first and active last.
Never written, by any code path: boot, dtbo, mboot, recovery, vendor (shared, never mapped writable), tvconfig,
tvservice, bootdata (must be equal in both slots, else refused), vbmeta_system (verification is off), GPT / the eMMC
boot areas, uenv, xgimidatabase / xgimisps / xgimicri / persist / project_id / tvcertificate, userdata / metadata
(the stock recovery wipes them on the next start, as XGIMI's own reset does), and anything of slot a but `vbmeta_a`.

`Engine.WriteGuard` makes that a rule of the writer, not of the plan: `Writer.put` / `copy` / `viaDm` and the boot
HAL's unbootable call ask the guard before opening anything, in the dry run as well (a dry run that would be refused
fails the same way). Allowed: exactly the list above. A profile that listed boot or vendor, a plan that placed system_b
on a stock extent, a write into slot a's metadata, a write to `vbmeta_a` before the switch: refused, nothing written
(tests `z9x: guard: ...`, mutants `tools/devices/test/dsu_z9x_mutate.py`).

Way back on the Z9X:
- before the switch every failure leaves stock active with nothing of slot a changed (the HB rule, section 3);
- a Lumen slot b that never completes its first start: the first-start escape (section 5) goes back to slot a on wiped
  data. A slot b that dies before that watch runs: MBOOT's tries run out and slot a (stock, successful, tries 2) starts; the
  image's `lumen_rescue` may first send it to fastbootd (3 failed starts), which leaves by itself;
- the computer: `fastboot set_active a` + the stock recovery wipe, or the XGIMI USB-stick restore (proven on this
  unit), both untouched by the install (MBOOT, boot, recovery are never written).

## 5. After the install (open, not built here)
- **Updates** (1.0.10-beta6). The first Lumen OS OTA targets s (stock). Since step 10a `vbmeta_s` has flags 3, so
  LumenUpdater's `Preflight.vbmeta()` (flags bit 2 of `sys.lumen.vbmeta_other.flags`) lets the update start and the
  updated slot s boots. An install made by beta4 / beta5 (stock `vbmeta_s` with flags 0) is still refused at that
  step until its stock vbmeta gets flags 3. The stock system in slot s is known by the MANIFEST record of step 7:
  `lumen_ota.sh stock_record` accepts slot `$other` as stock only while the record names it, slot `$other`'s LP
  table header in super is byte-equal to the recorded one and the recorded sector still starts with the recorded
  4096 bytes. An update to slot s rewrites that table first (libsnapshot), and lumen_blobs goes along to the new slot,
  so the record then names the running slot: from then on there is no stock slot and the first-start escape below
  does not act. Host proof: `test/run.sh` installs the fake HB with the engine and runs the gate's
  `hb:first_engine` cases on its super, lumen_blobs_b and vbmeta_a (a hung first start goes back to stock,
  refused after one byte of slot a's table changes). Not yet run on a projector.
- Translations: en + ru only (15 locales to add before a release). Texts rewritten in plain words (2026-11-11):
  no semicolons, no long dashes, no technical words (`test/strings_check.py`, both installer apps); the check list
  shows `chk_<id>` texts, the engine's own lines only under Details.
- The DSU guards of the design notes 4.1 (lumen_escape, OTA gate under `ro.gsid.image_running`).
- **First-start escape** (1.0.10-beta4 on the HB, every model that can be installed for good since 2026-12-25;
  `release/ota/image/lumen_escape.sh` and `lumen_ota.sh escape`, review F4). A start that never completes (8 system_server
  starts, or 15 min awake) of a slot that is not marked successful goes back to the stock slot, when that one is a proven
  fallback: its vbmeta with verification on, or since 1.0.10-beta6 flags 3 with a matching stock record; marked successful
  with tries, no update pending or merging. It writes only the BCB wipe request (read back) and the boot HAL, in this
  order, then `reboot,recovery`, so stock never starts on Lumen OS's data. Without a proven way back (a computer install, a
  boot HAL that does not answer, a marked slot) the last step of the model comes, `last=` of its `ota_gate.conf`:
  `fastbootd` on the HB; `restart` on all others, at most three in a row and only for a slot that never completed a start,
  so that MBOOT takes its tries of it. During a DSU try the same watch ends in a plain reboot into the stock system.
- **No way back on request.** 2026-11-13: an installed Lumen OS offers no "go back to the XGIMI system" entry
  (the 1.0.10-beta4 `ReturnActivity` / `.Return` and `lumen_ota.sh tostock check|go` are removed). Whoever wants the
  stock system back restores it with the XGIMI recovery USB stick (`docs/install/en.md#stock`).

## 6. Gated changes outside this app (listed, separate commits)
- Setup welcome row and Updater hand-over (no OTA work under DSU; opens the installer): the row is shared by every
  model since 2026-11-18 (`apps/setup` `InstallOffer`, first row of the language step; the HB layer
  `apps/LumenSetup` and its forks.tsv row are gone, the public tree gets a held copy without the row), the updater
  hand-over lives in the shared `apps/core/lumen-updater` (`Dsu.java`, behind `UpdateTarget.dsuHandover`); active only
  with `ro.gsid.image_running=1`, no kill switch `ro.lumen.dsu_install=0` AND the installer app present. The Z9X updater
  (`devices/g0082/apps/updater/target.spec`, dsu_handover false) is not changed.
- `lineage/patches/dsu/0001-libfiemap-loop-fallback-for-dsu.patch`: Lumen's own gsid gets the loop-device
  fallback back, only for `/data/gsi/dsu/` images and only with `ro.lumen.fiemap.loop_fallback=1` (section 7).

## 7. Loop fallback in Lumen's gsid (separate, gated)
LineageOS 21 (android-14.0.0_r50 libfiemap, `image_manager.cpp` `MapImageDevice`) refuses to map an image when /data
is not on device-mapper ("/data must be mounted on top of device-mapper"); android-14.0.0_r1 still fell back to
`MapWithLoopDevice` (XGIMI's stock gsid behaves like r1: "Created loop device", PROVEN on the Z9X). The patch
restores that fallback only for DSU images (`IsSubdir(data_dir_, "/data/gsi/dsu/")`) and only when the image sets
`ro.lumen.fiemap.loop_fallback=1`, so OTA snapshot images (`/data/gsi/ota`) keep today's behaviour. Built into gsid
on the builder (not done here); host check: the patch applies to the pinned system/core revision.

## 8. Proven vs needs the HB
| claim | status |
|---|---|
| DSU of Lumen 1.0.9 boots on XGIMI with the stock gsid, next boot back | PROVEN live, a test Z9X, 2026-11-08 |
| LP reader/writer byte-exact on HB and X50 super; Java = flasherlib plan on both | PROVEN host (real heads) |
| HB plan: system_b at sector 4147200, 1279 MiB free in aligned gaps, 1.0.9 HB image (604 MiB) + blobs fit | PROVEN host (real HB head) |
| blobs partition accepted by the image's lumen_blobs.sh (Z9X and HB lists) | PROVEN host |
| BCB bytes = installer's pinned request; BCAB decode/predict on HB bytes | PROVEN host |
| hash tree check against avbtool footers | PROVEN host |
| every step, order, read-back, undo; nothing outside the plan changes | PROVEN host (fake HB) |
| adapters on the HB: dmctl, losetup -o/-S, erofs mounts of stock partitions in DSU, `/sys` sizes, `bootctl` under DSU | UNPROVEN |
| stock APEX files (Z9X / X50 VNDK v34, ext4 payload) without a loop device, real 6.15.58 APEX | PROVEN host (real file); live check pending |
| DSU boot on the HB (stock product/system_ext present; skip_mount.cfg) | UNPROVEN |
| MBOOT honours the BCB wipe request + `reboot,recovery` on the HB, recovery wipes /data and /metadata | UNPROVEN |
| MBOOT boots a slot whose vbmeta is the stock vbmeta with flags 3 | PROVEN on this HB (Visit 1 2026-10-29 wrote stock vbmeta + flags 3 to both slots; stock and Lumen booted, OTA T7 switched a -> b -> a) |
| slot t boots with copied optee/armfw/xgimiconfig; A/B fallback to s | LIKELY (the copies are byte-equal to s on the dump except filler) |
| first-start escape: BCB, set-active read-back, refusals, the last step of each family | PROVEN host (`tools/devices/test/lumen_ota_test.sh` first_*); live UNPROVEN |
| X50: dump facts of 4.1, plan on the real X50 head, fake X50 install end to end (G0111 and G0100: X50Tests, mutants dsu_x50_mutate.py), the image's x50_blobs.sh accepts the engine's 16 MiB partition (11 of 11, sys.lumen.nui=ok) | PROVEN host |
| X50: boot HAL in the DSU, MBOOT with flag-3 vbmeta_b, slot b first boot, recovery wipe via BCB, A/B fallback | UNPROVEN (the maintainer's T1-T3, the design notes) |

## 9. First HB test (exact)
See the design notes for review's version. Steps, each a separate OK:
0. Restore stick: `XGIMI_GOATELEGANT_XR03D.bin`, 2160464496 bytes, md5 `b7eae2c74341a4e0b62764a4093dd8c7`,
   `V_0.0.0` at 0x100, REE line at 0x300, `MTK` at 0x500; MBR + one FAT32, empty `factory.txt`, `cp -X`. Builder with
   fastboot and the A-A cable at hand (a failed DSU boot can end in stock fastbootd: `fastboot reboot`).
1. **T1 probe, read-only, on the HB as it runs now** (Lumen 1.0.9, adb root over the network from the builder):
   `adb push LumenDsuInstall.apk /data/local/tmp/` then
   `adb shell 'CLASSPATH=/data/local/tmp/LumenDsuInstall.apk app_process /system/bin org.lumen.dsuinstall.RootMain probe'`.
   Pass: model G0130, LP table parses, PLACE lines, A/B block decodes with the running slot successful, slot hashes,
   vbmeta parses, blobs found (from `lumen_blobs_<slot>`), `boot HAL bootctl`. Writes nothing (`/data/lumen_dsu` only).
2. **T2 DSU boot on the HB** (writes only `/data/gsi`, `/metadata/gsi`; one reboot undoes): the HB 1.0.9 image +
   AVB hashtree footer (`prepare_stick.py image`, own RSA4096 key), gsid with the loop fallback (section 7, or the
   stock-gsid bind the maintainer used on the Z9X), `gsi_tool install --gsi-size N --userdata-size 8G --no-reboot`,
   `gsi_tool enable --single-boot`, reboot. Pass: `ro.gsid.image_running=1`, boot completed, picture, sound off is
   expected (no blobs in DSU). Next reboot: back to the installed system.
3. **T3 check + dry run in the DSU**: `RootMain check`, then `RootMain dry <plan id>`. Pass: every check ok, the
   verify step recomputes the hash tree, every write printed as WOULD.
4. **T4 real install** (the tester agrees that the HB data is wiped): from the app or
   `RootMain install <plan id>`, then `RootMain reboot`. Pass: recovery wipes, slot switched, Lumen setup,
   `sys.lumen.blobs=ok`, sound, `bootctl get-current-slot` = t. Fallback check (optional): `bootctl set-active-boot-slot s`.
5. Way back at any point: the XGIMI stick (power button 6-7 s).
