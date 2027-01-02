# The Lumen kernel hub on the XGIMI stock kernels

One `lumen_port.ko` per kernel profile of `../../image/kprofiles.tsv` (the generic source:
`platform/kernel/lumen_port`). The k167, k189 and k419 hubs carry no vendor binding: they import nothing but the kernel,
so each loads on every stock build of its profile. The k192 hub carries the MT9681 picture binding (`bind_mt9681.c`,
`bind_mt9681_pq.c`: the stage `pq.tmo_lut`, Lumen HDR is its first client): it imports seven symbols of the stock
vendor modules mik, utpa2k and kdrv_xc (MI_DISP_GetHandle/GetAttr/SetAttr/GetPictureParam, KDrv_XC_VR_ReadByte/
WriteByte, MApi_XC_HDR_Control), whose CRCs are the same in all 17 stock builds of k192 (the record holds them per
build), and it binds only where its read-only probe finds the proven picture memory layout (TMO slot empty at 0x2e0,
the 3D LUT block at 0x8000 + 0x7328, VR 0x10000 with a free tail); anywhere else the stage stays unbound and a client
is refused at its load (-ENOENT, the loader rolls back).

| file | what |
|---|---|
| `builds.tsv` | per profile: arch, build container, clang, kernel tree, the stock build whose config and Module.symvers it uses, release |
| `build.sh PROFILE OUT` | builds the hub twice in fresh folders on a build host (docker; KW = the kernel work folder with the ACK trees, stock configs and symbol tables of builds.tsv, made by `vendors/xgimi/kernel/tools/prep_kw.sh` from the stock firmware) and keeps it only when both builds give the same bytes |
| `prebuilt/lumen_port_<profile>.ko` | the file the images install (`/system/etc/lumen/`) and kprofiles.tsv names with its sha256 |
| `prebuilt/lumen_port_<profile>.ko.gate.json` | its gate record: sha256, the source it was built from (sha256 per file + the builds.tsv row), the tree commit, and per profiled stock build (the boot image of every official FULL package of every model's `vendor_firmware`) the insmod model's checks and the stock CRC of every symbol it imports |

## Profiles and stock builds (records of 2026-12-15, 2026-12-29 and 2027-01-02: 29 stock builds, all accepted)
| profile | models | stock builds recorded |
|---|---|---|
| k192 (arm64 5.15.192) | X50 Ultra, Ultra Max, TITAN, RS30 (all), MIRA, AURA | 17: X50 1.2.54 1.2.64 1.2.66 1.3.38, TITAN 1.2.54 1.2.99 1.3.38 1.3.44, G0155 1.1.42, G0155/G0169/G0171 1.1.66 1.1.78 1.2.11, G0170 1.2.5, RS30 1.1.47 1.2.27, MIRA 1.3.1 1.4.3 |
| k167 (arm64 5.15.167) | Z9X, RS 20, T10 | 7: Z9X 6.15.19 .58 .62, RS 20 1.6.50 1.6.52 1.6.55, T10 1.6.3 |
| k189 (arm32 5.15.189) | Z9X HB, Z6X Pro Flagship, Z6X 5th generation | 3: 6.16.24 (3.2.1 of the G0147 has its kernel), 6.17.12 (6.17.18 has the kernel of 6.17.12: the same banner, the same 122 modules), and 1.1.1 of the G0113 |
| k419 (arm32 4.19.116) | Play 6, Play 6e (G0066), G0080 | 3: 1.7.116, 1.8.127, and 1.1.10 of the G0080 |
JMGO KD11CN (k192 ABI) has no kernel row and gets no hub (that is a decision of its own).

## Rebuild and record (a Linux build host with docker)
1. `bash vendors/xgimi/kernel/lumen_port/build.sh PROFILE OUT` (prints `BUILD_OK PROFILE SHA256`), copy
   `OUT/PROFILE/lumen_port.ko` to `prebuilt/lumen_port_PROFILE.ko`. A profile with bindings builds against the
   versioned exports of the stock vendor modules of its builds.tsv stock build (`KW/prof/<stock>/vendor/*.ko`,
   `tools/kt/kt kmod symvers`); a client (Lumen HDR: its `kernel/tools/build_client.sh`) is built in the same two runs
   against this very hub.
2. `tools/kt/kt kmod record --vendor xgimi --profile PROFILE --stock-root KW/prof --cmdline KW/prof/cmdline_mt9681.txt
   --commit <tree commit>`: the insmod model against every profiled stock build whose banner is a kernel row of the
   profile (a row without a build is red); writes the record. Every stock build of a profile with bindings needs its
   vendor modules in `KW/prof/<build>/vendor/` (kdrv_xc, utpa2k, mik of the same FULL package, vendor partition) and
   the file `KW/prof/<build>/inherit_taint` = `vendor_workaround` when its kernel image carries the vendor's
   inherit_taint workaround ("a workarond here. must fix!" next to the mainline refusal of a GPL module that uses
   GPL-only symbols and symbols of a proprietary module: kdrv_xc is proprietary); all 17 k192 builds carry it.
3. The new sha256 into the hub row of kprofiles.tsv; `tools/kt/kt kmod gate` GREEN (hubs and their clients).
A new stock firmware: profile its boot image into KW/prof (`tools/kt/kt kmod profile --out KW/prof BOOT`), add its kernel row, then step 2
for its profile (the gate is red until the record has a build for the new row).

## What the gate checks in CI (`kt kmod gate`, asked by `KmodTest`)
The file's sha256 = record = kprofiles hub row; the API = `lumen_port.h`; the tree's source = the recorded source;
the profile row's arch, struct module size and module_layout = the file's; every kernel row of the profile has a
recorded stock build and every recorded build is a kernel row; the insmod model run again on the file against each
recorded build accepts it with exactly the recorded checks.

## Building it yourself
GPL-2.0 like the generic source. What a build needs that is not in this repository comes from the stock firmware of
your own projector, never from us: `vendors/xgimi/kernel/tools/prep_kw.sh` makes the kernel work folder KW (the ACK trees of
builds.tsv, kernel.org 4.19.116 for k419, and per stock build the config, Module.symvers and, for k192, the vendor
modules kdrv_xc, utpa2k and mik, each checked against the sha256 pins of `stock_inputs.sha256` here). Then
`KW=<folder> LB=<LineageOS 21 prebuilts> bash vendors/xgimi/kernel/lumen_port/build.sh PROFILE OUT`. Outside the Lumen
tree's own tools the binding's `vendor.symvers` comes from the two GPL-2.0 Kotlin files
`tools/kt/src/main/kotlin/org/lumen/kt/kmod/{Ko,Symvers}.kt`: `kotlinc` them with `-include-runtime -d lumen-kmod.jar`
and pass `KMOD_JAR=lumen-kmod.jar`.
