# Lumen HDR (Lumen Store module)

`org.lumen.module.hdr`, app `LumenModuleHdr`, a free module of Lumen Store (level optional, not in any image; a
release build is signed with the Lumen module key on the Mac and published in the Store's catalog). Its row on the
Picture page (`assets/lumen_module/rows.tsv`) opens its one screen (`MainActivity`).

## How the kernel module gets in (`LoadPath`), and what it never does
The curve is a kernel module, and nothing a normal or system app may do loads one (SELinux denies `module_load` to
app domains, system_app included). Which way it gets in is decided in one place, `LoadPath`, from Lumen Core's answer:

- **Lumen Core with the capability kmod** (Core API 7, an image with the root loader `lumen_kmod`): `KmodLoader`. The
  kernel module is the client of the Lumen kernel hub that the vendor module gives (`assets/lumen_kmod/kmod.rows` and
  its `.ko`): it imports only the kernel and the hub's `lumen_port_v1_*` and registers on the hub's stage `pq.tmo_lut`;
  the image's hub owns the vendor picture path. On: the unit is checked first in this app's own shell against
  `assets/lumen_hdr/support.rows` (model, kernel, the three vendor display drivers; anything else is refused with the
  reason and Core is not asked), then Core gets the level's parameters (`kmod.param`, in the row's order, enable last)
  and loads it (`kmod.load`: Core checks the file against this kernel, the loader loads the hub first, rolls back on
  any fault and blocks a build after a crash), and Core loads it again after every power-on. Off: `kmod.unload` (the
  hub puts the vendor curve back byte for byte). Removing the module: Core unloads it. No debugging setting, no prompt,
  no root of this app.
- **Any older image** (no Core, Core API below 7, no kmod, or kmod without the loader): `LegacyRootLoader`, the old
  self-contained kernel module (`assets/lumen_hdr/lumen_hdr_k5.15.192.ko`) through the unit's own adbd on
  127.0.0.1:5555 (`AdbClient`, `AdbKey`: the same RSA prompt a computer gets, allowed once on the screen), once per
  power-on: it checks the unit before root against the same table, asks adbd for root, copies the kernel module and
  the guard to /dev/lhdr (tmpfs) and checks both hashes, starts the guard (it leaves adbd's process group so the next
  adbd restart does not end it) and asks adbd for non-root. The guard loads the kernel module only on a proven set with
  its hash checked, switches it as the screen asks (`want` / `state` files in the module's own data, `GuardLink`) and
  gives the stock picture back on Off, when the module is removed or its data cleared, and a restart always comes back
  stock. Only on this path the user turns on, once per power-on, USB debugging + Rooted debugging (Android developer
  options) and Network debugging (For developers), and allows the prompt once ("Always allow"); the screen shows those
  steps only there.

Nothing is written to a partition, to /data outside the module's own files and Core's own data, to a persistent
property or a setting.

## Where it runs
The table, the built kernel modules and the guard come from the vendor module the recipe takes first
(`app.layers`: `module lumen-hdr-mt9681`); the kernel module's GPL-2.0 source is that module's `kernel/` folder. Today:
the X50 line on stock v1.3.38 (the set the kernel module ran live on) and the TITAN on stock v1.3.44 (the same kernel
code and driver modules, so the same row); the catalog offers the module to those models.

## Licence
This folder: the repository's licence (PolyForm Noncommercial 1.0.0). The kernel module: GNU GPL v2, like the kernel
it is loaded into (its folder's LICENSE).

## Tests
`sh test/run.sh` (suite `lumen_hdr_module`): AppTest (adb wire format and key against a key made by `adb keygen`, the
client against a scripted adbd, the table grammar, the guard files, the legacy loader's steps on a scripted unit) and
KmodPathTest (`LoadPath` on Cores of every kind, `KmodLoader` against a scripted Core). `sh test/mutate.sh` (CI
mutator `lumen_hdr_module`): every rule of `LoadPath` and `KmodLoader` taken away once, each must turn the test red.
The real table, kmod.rows against `KmodLoader` and the guard: the vendor module's `test/run.sh` (suite
`lumen_hdr_mt9681`); the kernel modules against every stock kernel: `tools/kt/kt kmod gate` (suite `lumen_port_gate`).
