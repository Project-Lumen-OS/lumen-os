# The generic tools of the Lumen kernel modules (GPL-2.0)

Lumen's kernel modules (the hub `platform/kernel/lumen_port` with the bindings of `vendors/<vendor>/kernel/lumen_port`,
the Lumen HDR client, the start module of `vendors/<vendor>/kernel/`) load into the projectors' STOCK kernels. A vendor
that publishes no kernel source leaves one way to build them: the public kernel of the same version, prepared with the
stock kernel's own config and export table. Everything vendor-made comes from the stock firmware of your own projector
(its official FULL package or a dump of your unit); the repository holds only the sha256 of those files
(`vendors/<vendor>/kernel/lumen_port/stock_inputs.sha256`), and the vendor's `kernel/tools/prep_kw.sh` makes the kernel
work folder KW from them and from the public sources, refusing any file that is not the pinned one.

| file | what |
|---|---|
| `tools/kt/kt kmod profile --out DIR BOOT...` | the profile of a stock kernel (`StockKernel.kt`): banner, config, Module.symvers from its ksymtab/kcrctab (arm64 PREL32, arm32 absolute, 4.19 too), a module of its ramdisk. `kt kmod config BOOT` prints the config alone |
| `shim.sh SRC STOCKCFG` | the Kconfig shim: selects every =y stock option the Android common kernel tree defines, so olddefconfig keeps them |
| `Dockerfile.clang11` | the clang 11 container of the 4.19 builds (`lumen-kmod:clang11`) |

The 5.15 builds run in the LineageOS 21 build container with its prebuilt clang (the vendor's `builds.tsv`: r487747c,
r450784e) and `kernel-build-tools`; `LB` of the vendor's `lumen_port/build.sh` is that prebuilts folder of a LineageOS
21 checkout. Getting the stock files out of an official FULL package: an A/B package carries `payload.bin` (the boot
and vendor images inside, any payload extractor reads them); a non-A/B package carries its boot image as a member of
the zip. The stock modules a binding needs sit in the vendor partition's module folder; a dump of your own unit has the
same files.

## Compare a driver set with a candidate build offline

Run `tools/kt/kt kmod compare --candidate OUT --reference OUT/kernel/kheaders.ko DRIVERS/*.ko`
with the output of one finished kernel build. Use any module produced by that build as the
reference. Keep its original `.config` and final `Module.symvers` in OUT. Pass the drivers
of a single firmware and kernel version together, including their dependencies.

The command prints the candidate layout, a table of failures and counts of matching kernel
symbols and drivers passing static checks. It returns nonzero on any failure. A driver is
checked with its own prerequisites, so alternative radios can coexist in the input folder.
An undeclared provider is inferred only when unique. With MODVERSIONS, a different release
prefix is reported separately from the compatible part of vermagic.

This does not validate signatures, firmware load order or device behaviour. A clean table
does not establish that the hardware can boot. No drivers are modified or loaded.
