# lumen_hdr: the Lumen HDR kernel module (GPL-2.0)

Scene-adaptive HDR10 tone curve as a Linux kernel module over the stock MI display driver (`mik.ko`, `utpa2k.ko`,
`kdrv_xc.ko`) of the MT9681 projectors. Licence: GNU GPL version 2 (`LICENSE`), like the kernel it is loaded into.
The Lumen Store module Lumen HDR (`lumen-hdr` of [lumen-modules](https://github.com/Project-Lumen-OS/lumen-modules)) carries the built file and loads it; where it may load is
the data file `../assets/lumen_hdr/support.rows` (README one level up).

## What it does
The stock PQ takes a 256-point TMO LUT only in the customer mode of its TMO, which the stock firmware never enables
and never gives a block. The Lumen kernel hub (`vendors/xgimi/kernel/lumen_port`, `bind_mt9681_pq.c`) turns that mode on in
memory while this module gives it a curve, only on HDR10, and puts every byte back when the module passes, is switched off
or unloaded: then the CFD falls back to its stock TMO. Measured on the post-PQ capture of an X50 Ultra on stock v1.3.38:
stock clips above ~300 nits, Lumen HDR keeps 400..1500 nit detail.

Highlights: `meta_mode=1` reads the stream's static metadata (GetAttr 0x306: MaxCLL, else the mastering peak) as the
source-peak cap (downward only, the 4000-nit ceiling stays) and as the fallback when histogram reads fail
(`hist_stale_ms`); `knee_pct` / `knee_min_pct` start the roll-off lower (never below that share of the target, never
above the BT.2390 knee); `end_slope_pct` keeps a slope up to the source peak and backs off to 0 where the knee meets the
BT.2390 one. Defaults keep the original engine bit for bit (`CurveTest` has the digests). The Store module loads it
with `meta_mode=1 knee_pct=200 knee_min_pct=25 end_slope_pct=85`. Histogram and luma statistics are read only on
HDR10 ticks (with no video every failed read made the vendor driver log four lines). What it does now stands in
`/sys/kernel/lumen_hdr/stats`.

## Build
`bash tools/build_client.sh PROFILE OUT` on a build host stages this folder with the generated tables (`kt lumen-hdr tables`:
ST 2084 EOTF and gamma 2.2, public formulas) and hands it to the build of the Lumen kernel hub (`vendors/<vendor>/kernel/lumen_port/
build.sh`), which builds the hub and this client twice against that very hub (its `lumen_port.h` and Module.symvers) and
keeps them only when both runs give the same bytes. The client goes to `../assets/lumen_kmod/lumen_hdr_<profile>.ko`
with its sha256 in `../assets/lumen_kmod/kmod.rows`, and `tools/kt/kt kmod record-client --module <this vendor module>
--stock-root KW/prof --cmdline KW/prof/cmdline_mt9681.txt --modsyms OUT/<profile>/lumen_port.symvers --commit <commit>`
writes its gate record `prebuilt/lumen_hdr_<profile>.ko.gate.json` (every stock build of the profile, the tree's hub
loaded first; Core's own rule: imports only of the kernel and the hub's `lumen_port_v1_*`).

`kt lumen-hdr` is in `tools/kt/src/main/kotlin/org/lumen/kt/hdr/*.kt` (GPL-2.0 like this folder, published with it). In the Lumen
tree `tools/kt/kt lumen-hdr ...`; anywhere else
`kotlinc tools/kt/src/main/kotlin/org/lumen/kt/hdr -include-runtime -d lumen-hdr.jar`, then
`java -cp lumen-hdr.jar org.lumen.kt.hdr.LumenHdrKt ...`; `tools/build_client.sh` takes that jar as `HDR_JAR` (and the hub's
`build.sh` the jar of `kmod/Ko.kt` + `kmod/Symvers.kt` as `KMOD_JAR`) in a tree without `tools/kt/kt`. They need no other tool.

`Kbuild` and the head of `lumen_hdr_main.c` still speak of `legacy/`, a self-contained module that is gone (README one level up). The gate record binds
their bytes to the built file, so these lines go with the next build.

## Where it may load
Only on a kernel and vendor display driver set it was proven on live: the hub reads and writes the
stock PQ memory at fixed places of those driver builds. Today one set: X50 Ultra G0111, X50 Ultra Max G0100 and TITAN
Noir H0061, Pro H0062, Max H0063 on stock v1.3.38 (one stock package: the same kernel and the same three driver modules
byte for byte), and the three TITAN on their overseas v1.3.44 (2026-12-04), which is that set again: the same three
driver modules byte for byte and a kernel whose code is byte-equal (`prebuilt/README.md`), so the row matches it as it
is and no row was added. Z9X G0082 (kernel 5.15.167) shares the driver code on the write
and restore path and its VR layout equals the X50's, but the newest engine has not been built and proven there yet;
RS30, MIRA, AURA and RS 20 run other driver builds whose PQ memory was never checked live. A new set = a build, a
read-only VR layout check on a unit, an HDR10 pattern test (every highlight step stock shows stays distinguishable,
mids brighter than stock), then one row of `support.rows`.

## Tests
`./gradlew :lumen-hdr-mt9681:check`: `CurveTest` builds the module's own C file with the tables of the module and compares its curve with a reference in floating point and with the
first engine, bit for bit. `HubClientTest` plays the kernel hub for `lumen_hdr_main.c`. `../test` has both.

For the picture on a unit take a still with patches of known light (PQ, BT.2020, 100 to 4000 nits), and look at stock and Lumen HDR on
the very same frame.
