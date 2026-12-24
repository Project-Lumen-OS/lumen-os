# lumen_hdr: the Lumen HDR kernel module (GPL-2.0)

Scene-adaptive HDR10 tone curve as a Linux kernel module over the stock MI display driver (`mik.ko`, `utpa2k.ko`,
`kdrv_xc.ko`) of the MT9681 projectors. Licence: GNU GPL version 2 (`LICENSE`), like the kernel it is loaded into.
The Lumen Store module Lumen HDR (`lumen-hdr` of [lumen-modules](https://github.com/Project-Lumen-OS/lumen-modules)) carries the built file and loads it; where it may load is
the data file `../assets/lumen_hdr/support.rows` (README one level up).

## What it does
The stock PQ takes a 256-point TMO LUT only with the TMO IP in customer mode, which the stock firmware never enables
and never gives a block. While it drives the curve on HDR10 the module turns that mode on in memory
(`lumen_hdr_pq.c`: VR mode bit 0x2a1/0x02, descriptor 0x2e0 pointing at an unused VR tail block 0xf800), and on leave
puts every byte back and lets the CFD fall back to its stock TMO; `enable=0` and unloading restore the stock PQ byte
for byte. Measured on the post-PQ capture of an X50 Ultra on stock v1.3.38: stock clips above ~300 nits, Lumen HDR
keeps 400..1500 nit detail; the stock-curve write and the leave path are identical to stock. Only the exported
`KDrv_XC_VR_ReadByte/WriteByte` are used. LUT flags 0x00010002 (PQ in, gamma out).

Highlights: `meta_mode=1` reads the stream's static metadata (GetAttr 0x306: MaxCLL, else the mastering peak) as the
source-peak cap (downward only, the 4000-nit ceiling stays) and as the fallback when histogram reads fail
(`hist_stale_ms`); `knee_pct` / `knee_min_pct` start the roll-off lower (never below that share of the target, never
above the BT.2390 knee); `end_slope_pct` keeps a slope up to the source peak and backs off to 0 where the knee meets the
BT.2390 one. Defaults keep the original engine bit for bit (the meta test's digests, `test/legacy_golden.json`). The Store module loads it
with `meta_mode=1 knee_pct=200 knee_min_pct=25 end_slope_pct=85`. Histogram and luma statistics are read only on
HDR10 ticks (with no video every failed read made the vendor driver log four lines).

Read-only extras: `tmo_type_addr` / `vr_client_addr` (kallsyms addresses, checked by sprint_symbol),
`/sys/kernel/lumen_hdr/stats`, `/sys/kernel/lumen_hdr/pq` (customer mode state), `/sys/kernel/lumen_hdr/vr`
(`echo "OFF LEN" >`, hex dump).

## Build
Two modules come from this folder. The hub client (`lumen_hdr_main.c` + `lumen_hdr_curve.c`, Kbuild default) is what
Lumen Core loads on an image with its capability kmod: `bash tools/build_client.sh PROFILE OUT` on a build host stages
this folder with the generated tables and hands it to the Lumen kernel hub's build (`vendors/<vendor>/kernel/lumen_port/
build.sh`), which builds the hub and the client twice against that very hub (its `lumen_port.h` and Module.symvers) and
keeps them only when both runs give the same bytes; the client goes to `../assets/lumen_kmod/lumen_hdr_<profile>.ko`
with its sha256 in `../assets/lumen_kmod/kmod.rows`, and `tools/kt/kt kmod record-client --module <this vendor module>
--stock-root KW/prof --cmdline KW/prof/cmdline_mt9681.txt --modsyms OUT/<profile>/lumen_port.symvers --commit <commit>`
writes its gate record `prebuilt/lumen_hdr_<profile>.ko.gate.json` (every stock build of the profile, the tree's hub
loaded first; Core's own rule: imports only of the kernel and the hub's `lumen_port_v1_*`). The self-contained module
of older images (`legacy/`, Kbuild `LH_LEGACY=1`) is built as below.

The stock kernel source is not public, so the module is built against the Android common kernel (ACK) of the same
sublevel with the stock config read from the boot image (`kernels/<release>.env`: ACK tag, config, release string) and
a Module.symvers made from the stock kernel's ksymtab CRCs plus the stock `__crc_*` of mik, utpa2k and kdrv_xc
(`kt lumen-hdr symvers IMAGE Module.symvers mik.ko utpa2k.ko kdrv_xc.ko`). In a container with clang r487747c:
`tools/prep.sh` (KENV=/k/kernels/<file>), then `kt lumen-hdr tables lumen_hdr_tables.h` (ST 2084 EOTF and gamma 2.2,
public formulas) and `tools/build_mod.sh`.
A rebuild never matches a sha exactly (`.llvm.<hash>` local symbol names and the build id move): compare the loadable
sections and the normalised per-function disassembly instead.

`kt lumen-hdr verify-ko KO IMAGE REF_KO MOD.ko...` is the offline load gate against a stock kernel and its vendor
modules: vermagic, struct module size with init/exit at the stock offsets, every import CRC-equal, `__cfi_check`
present.

`kt lumen-hdr` is the module's build tools: the Kotlin files `tools/kt/src/main/kotlin/org/lumen/kt/hdr/*.kt`
(GPL-2.0 like this folder, published with it). In the Lumen tree `tools/kt/kt lumen-hdr ...`; anywhere else
`kotlinc tools/kt/src/main/kotlin/org/lumen/kt/hdr -include-runtime -d lumen-hdr.jar`, then
`java -cp lumen-hdr.jar org.lumen.kt.hdr.LumenHdrKt ...`; `tools/build_client.sh` takes that jar as `HDR_JAR` (and the hub's
`build.sh` the jar of `kmod/Ko.kt` + `kmod/Symvers.kt` as `KMOD_JAR`) in a tree without `tools/kt/kt`. They write byte for byte what the Python scripts that came
with the module wrote (gen_tables.py, gen_symvers.py, verify_ko.py, meta_test.py; proved on the stock v1.3.38 kernel,
its three vendor modules and every built module, 2026-12-10) and need no kabi.py or pyelftools. The gate record of the file
the Store module ships is `prebuilt/lumen_hdr_k5.15.192.ko.gate.json` (GREEN against stock v1.3.38 of the X50 line, and
with the same result against the TITAN overseas v1.3.44: `prebuilt/README.md`).

## Where it may load
Only on a kernel and vendor display driver set it was built for AND proven on live: the module reads and writes the
stock PQ memory at fixed places of those driver builds. Today one set: X50 Ultra G0111, X50 Ultra Max G0100 and TITAN
Noir H0061, Pro H0062, Max H0063 on stock v1.3.38 (one stock package: the same kernel and the same three driver modules
byte for byte), and the three TITAN on their overseas v1.3.44 (2026-12-04), which is that set again: the same three
driver modules byte for byte and a kernel whose code is byte-equal (`prebuilt/README.md`), so the row matches it as it
is and no row was added. Z9X G0082 (kernel 5.15.167, `kernels/5.15.167-g6af14f615a75.env`) shares the driver code on the write
and restore path and its VR layout equals the X50's, but the newest engine has not been built and proven there yet;
RS30, MIRA, AURA and RS 20 run other driver builds whose PQ memory was never checked live. A new set = a build, a
read-only VR layout check on a unit, an HDR10 pattern test (every highlight step stock shows stays distinguishable,
mids brighter than stock), then one row of `support.rows`.

## Tests
`sh test/run_host.sh`: generates the tables, builds `lh_host` from the module's own C file, runs
`kt lumen-hdr meta-test lh_host test/legacy_golden.json`, then `host_test.py` on a test clip and a stock HDR.ini (exit 77 = SKIP on a host without numpy +
imageio_ffmpeg (LH_PY), the clip (LH_CLIP, `test/make_clip.py` makes one) or the ini (LH_INI)). Picture numbers from a
post-PQ capture: `test/capab.py`, `test/stockfit.py`.
