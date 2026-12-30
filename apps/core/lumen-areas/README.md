# lumen-areas: the systems of a projector with one half

Most projectors have two system halves, and update_engine writes the one that does not run. The XGIMI Play 6 has one half, no slots, no vbmeta, no boot
HAL, and a boot loader that knows of one system. This module is how such a projector takes updates all the same, and it has the formats that the installer
inside of Lumen OS Live shares with it. Plain Java without Android.

| class | what |
|---|---|
| `Lp`, `SpareTable` | the partition table of super (liblp), and the two kinds of it here: `system` in super, or in the pieces of a file on another partition |
| `Ext4`, `SpareFile` | a reader of ext4, and where a file lies on its partition |
| `Bin`, `Blk`, `Sectors` | bytes, block devices, pieces |
| `Board`, `RootBoard` | what root code needs of the projector, and the real one. The installer adds its own part (`Device`, `AndroidDevice`) |
| `AreaUpdate` | an update, step by step. `AreaGuard` has the whole list of its writes, `AreaImage` what the new system is asked, `AreaNote` the note in misc |
| `AreaMain` | the entry point. Init starts it on a request (`release/ota/image/lumen_areas.rc`) out of the APK of the updater |

The updater app orders and follows (`ViaAreas` in [lumen-updater](../lumen-updater/README.md)). When an update ends as `half`, the table that starts was touched
and could not be put back: the app asks once for `undo`, and if that fails too it says that either version may start. The two sides know each other by properties
(`sys.lumen.area.*`) and by the order (`AreaOrder`), a file beside the package.

## The two areas

| area | where | after an installation out of Lumen OS Live |
|---|---|---|
| `_a` | the first place of super that no other partition has | the system of the maker |
| `_b` | the file `lumen/system.img` on another partition of the maker that nobody mounts, `ro.lumen.ota.spare` (`cache` on the Play 6) | Lumen OS |

One runs, and an update goes into the other. So **the first update takes the place of the maker's system**, and the updater says that before it asks. After it
the two areas have this version and the one before. A Lumen OS that a computer once wrote into super begins with the file.

The first stage maps the partition `system` as the first table of super says: its first copy, and the second one only if the first is damaged. The second table
keeps the version before. An update writes in this order, and each step is read back from the disk before the next one:

1. the image into the area that does not run. Its digest is that of the signed manifest,
2. the image is mounted through the new table by this kernel and asked: the same kind of init, the libraries and the SELinux rules for this vendor, our
   module for this kernel, no mount of the partition with the file, and the way back itself,
3. the running table into the second table, second copy first,
4. the note in misc (56 KiB, one sector): the new version is on trial,
5. the new table into the second copy of the first table,
6. the new table into the first copy. **This one write decides.**

Cut off before the last one the running version starts, and cut off in it or behind it the new one. `AreaUpdateTest` cuts, refuses and falsifies every one of
them and asks what starts.

**Why a file and not its old pieces.** The area that is written never runs, so nothing holds the partition of the file, and it can be mounted. A new file can be
larger than the one before, a partition that somebody has emptied is no matter, and whoever mounts it later finds a sound file system in which the image is a
file. Written over the known pieces it would have none of that and save one mount. While the system runs *from* the file the partition cannot be mounted, and
then the update goes to super.

## Who takes a bad version back

The boot loader does not. So the new version does it, with the boot gate of every other model (`release/ota/image/lumen_ota.sh`, `hal=areas`, the words are in
`lumen_ota_hal.sh`, "One half"):

- `lumen_ota.sh early` is the first thing that init runs when the partitions are there, before `/data` and before anything of Android. It counts the start in the
  note. The fourth start without a complete one before puts the second table back and restarts.
- From then on the gate judges as everywhere: `system_server` or zygote that begins again and again, no end of the start within 150 seconds behind odsign, or services that are missing
  90 seconds after it take the version back at once. Only a complete start with sound services makes it a good one.
- A start that hangs in the kernel or in init ends by the watchdog of the projector. That can switch the projector off, and then somebody has to switch it on again
  before the next start is counted.

The installation out of Lumen OS Live leaves such a note too, with the word `first`. What was there before it is the system of the maker, so the way back also empties the data, and a complete start is all that ends the trial: the
limits of the gate are those of an update, and a first start formats the data and compiles. What hangs for fifteen minutes or dies eight times is ended by `lumen_escape.sh`, as on every model.

**What cannot be taken back:** a version that dies before init runs its first action. Nothing of ours has run then, so nothing has counted. The kernel and the
first stage are those of the maker and are not written by an update, the image was read back and mounted by the same kernel, and step 2 asks for what an init needs.
What is left is the case for the USB stick of the maker, and the updater says that too.

## Tests

`./gradlew :lumen-areas:check` updates a made-up projector (`TwoAreas`, in `test/support`) whose partitions are files with real ext4 in them. `OneHalfTest` of
`:ota-image` starts what was written with the scripts of the image. On one Play 6 an update was
written in both directions, into super and into the file. An update over the internet was not tried yet, see `docs/ADD_A_MODEL.md` for the trials that an update needs
before its channel opens for everybody.
