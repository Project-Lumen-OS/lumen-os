# lumen_kexec: start another kernel from the Play 6 stock kernel (GPL-2.0)

A loadable module for the stock kernel of the XGIMI Play 6 line (Linux 4.19.116+, ARMv7, CONFIG_KEXEC off): it starts
another Linux kernel from the running one the way `kernel_kexec()` and `machine_kexec()` of Linux 4.19 do, without
writing anything to storage. It is the start of Lumen OS Live on that line (the stock system stays as it is, a restart
brings it back). Use and parameters: the comment at the top of `lk_main.c`.

| file | what |
|---|---|
| `lk_main.c` | the module: probe, load, the page list, prepare, the start, the RAM log, the watchdog, the USB power, the OP-TEE and the video memory handling of the jump |
| `lk_ram.h` | the RAM log slots |
| `lk_reloc.S` | the relocation code: `arch/arm/kernel/relocate_kernel.S` of Linux 4.19 with its parameter words kept inside the copy |
| `lk_fdt*.c` | the kernel tree's libfdt (`scripts/dtc/libfdt`) built into the module: the stock kernel exports none of it |
| `Kbuild` | the module's objects |
| `build.sh OUT` | the build: twice in fresh folders in `lumen-kmod:clang11`, kept only when both give the same bytes |

## Kernels
One file for the three stock kernels of the line. Each has the same 10716 exports with the same CRCs, and the functions whose layout the
module depends on (the buffers of mma, device_shutdown, soft_restart, the shared memory of optee, mmc_blk_shutdown, the start of the other
processors) are the same instructions in all of them, compared one by one in the kernels themselves.

| stock | sha256 of the kernel in its boot image | started by it |
|---|---|---|
| v1.7.116 of the Play 6 (G0058) and the Play 6e (G0066), which have one official file | `be3b90775602341aef21e266871b0e0458f3376eee6e6f2968b90da172d4388b` | yes, on a G0058 |
| v1.8.127 of the Play 6 (G0058) | `7ea0deacf4dd55deda62ea3004fb447f923db85cb96232679218338ed954aaa7` | not yet |
| v1.1.10 of the G0080 | `2e1b04fd2d38db0c3a8f1d8a1df233b12ff5a56a1f3219ab8cadbbd4f405c502` | by an older version, which did not get as far as the desktop |

## Build
GPL-2.0 (`LICENSE`). The stock kernel's source is not public, so the module is built against kernel.org 4.19.116
prepared like the stock kernel from the stock firmware of your own Play 6 (its config, the headers of its kheaders.ko,
its export table; nothing of the vendor's is in this repository):

    vendors/xgimi/kernel/tools/prep_kw.sh KW stock k419 <your boot.img> <your kheaders.ko>
    vendors/xgimi/kernel/tools/prep_kw.sh KW p6tree
    KW=KW bash vendors/xgimi/kernel/lumen_kexec/build.sh OUT

prep_kw.sh checks every stock file against `vendors/xgimi/kernel/lumen_port/stock_inputs.sha256`. With those inputs the
build gives `lumen_kexec.ko` sha256 `e9a4c4c457a703c96d94132963f03b528c5cd03619ee23a5bfd5504c6d7caafe`
(v9: RAM log, watchdog, keepmmc, upll_on, utmi_on, optee_off, mma_keep), the one that starts Lumen OS Live on the Play 6.
