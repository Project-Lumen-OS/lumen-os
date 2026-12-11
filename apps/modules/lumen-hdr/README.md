# Lumen HDR (Lumen Store module)

`org.lumen.module.hdr`, app `LumenModuleHdr`, a free module of Lumen Store (level optional, not in any image; a
release build is signed with the Lumen module key on the Mac and published in the Store's catalog). Its row on the
Picture page (`assets/lumen_module/rows.tsv`) opens its one screen (`MainActivity`).

## How it gets root, and what it never does
The curve is a kernel module, and nothing a normal or system app may do loads one (SELinux denies `module_load` to
app domains, system_app included), so Lumen Core cannot do it either and this module needs no Core operation. Lumen OS
images are userdebug with Rooted debugging: the module is its own adb client of the unit's adbd on 127.0.0.1:5555
(`AdbClient`, `AdbKey`: the same RSA prompt a computer gets, allowed once on the screen) and, once per power-on
(`Loader`):
1. checks the unit before root (model, kernel, the three vendor display drivers) against the table
   `assets/lumen_hdr/support.rows`; anything else is refused with the reason;
2. asks adbd for root, copies the kernel module and the guard to /dev/lhdr (tmpfs) and checks both hashes;
3. starts the guard (it leaves adbd's process group so the next adbd restart does not end it), asks adbd for non-root.
The guard loads the kernel module only on a proven set with its hash checked, switches it as the screen asks (`want`
/ `state` files in the module's own data, `GuardLink`) and gives the stock picture back on Off, when the module is
removed or its data cleared. Nothing is written to a partition, to /data outside the module's own files, to a
persistent property or a setting: a restart of the projector always comes back stock.

The user turns on once per power-on: USB debugging + Rooted debugging (Android developer options) and Network debugging
(For developers), and allows the prompt once ("Always allow").

## Where it runs
The table, the built kernel module and the guard come from the vendor module the recipe takes first
(`app.layers`: `module lumen-hdr-mt9681`); the kernel module's GPL-2.0 source is that module's `kernel/` folder. Today:
the X50 line on stock v1.3.38 (the set the kernel module ran live on) and the TITAN on stock v1.3.44 (the same kernel
code and driver modules, so the same row); the catalog offers the module to those models.

## Licence
This folder: the repository's licence (PolyForm Noncommercial 1.0.0). The kernel module: GNU GPL v2, like the kernel
it is loaded into (its folder's LICENSE).

## Tests
`sh test/run.sh` (suite `lumen_hdr_module`): AppTest (adb wire format and key against a key made by `adb keygen`, the
client against a scripted adbd, the table grammar, the guard files, the loader's steps on a scripted unit). The real
table and the guard: the vendor module's `test/run.sh` (suite `lumen_hdr_mt9681`).
