# lumen-hdr-mt9681: Lumen HDR on the MT9681 projectors

The vendor side of the Lumen Store module Lumen HDR (`lumen-hdr` of [lumen-modules](https://github.com/Project-Lumen-OS/lumen-modules), its recipe takes this module first):

| path | what |
|---|---|
| `assets/lumen_hdr/support.rows` | where the kernel module may load: the property of the model code and one row per kernel + vendor display driver set it was proven on live (grammar: `Support.java` of the Store module) |
| `assets/lumen_kmod/kmod.rows` | the kernel modules Lumen Core loads (grammar: lumen-core `KmodRows`): one row per kernel profile with its file, sha256, the hub API major, the parameters the Store module asks Core to set (`KmodLoader`, same order, enable last) and its hub stage |
| `assets/lumen_kmod/lumen_hdr_k192.ko` | the hub client built from `kernel/` (`kernel/tools/build_client.sh`) for kernel profile k192: imports only the kernel and the hub's `lumen_port_v1_*`; gate record `kernel/prebuilt/lumen_hdr_k192.ko.gate.json` against every stock build of k192 with the tree's hub loaded first; not in Git (no ELF file is): the build of the Store module brings it by its row `lumen-hdr-k192` of `inputs.lock`, and makes no package without it |
| `kernel/` | the kernel module's source, build kit, offline load gate and host tests (GNU GPL v2, `kernel/LICENSE`) |
| `test/` | the curve and the client of the hub, on a computer. The table against real unit readings and kmod.rows against `KmodLoader` are tested with the Store module |

Supported today: X50 Ultra, X50 Ultra Max and TITAN Noir, Noir Pro, Noir Max on stock v1.3.38 (one stock package, the
set the kernel module ran live on). Other families and firmware versions get a row only after their own live proof
(`kernel/README.md` "Where it may load"). The table decides before Core is asked, and the hub's
picture binding binds only on the proven picture memory layout (else the client is refused at its load and rolled
back).

Version 1.0 of the module loaded a self-contained kernel module by itself, with root over the debugging of the projector, because no image had a loader. Lumen Store gives the version of today only to
images that have one (X50 line from 1.0.10-beta34, TITAN from 1.0.10-beta25), so that way is gone. The source of the kernel module in the packages 1.0 to 1.2 is
`kernel/legacy` at the tag [x50-1.0.10-beta36](https://github.com/Project-Lumen-OS/lumen-os/tree/x50-1.0.10-beta36/vendors/xgimi/modules/lumen-hdr-mt9681/kernel).
