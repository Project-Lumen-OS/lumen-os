# lumen-hdr-mt9681: Lumen HDR on the MT9681 projectors

The vendor side of the Lumen Store module Lumen HDR (`lumen-hdr` of [lumen-modules](https://github.com/Project-Lumen-OS/lumen-modules), its recipe takes this module first):

| path | what |
|---|---|
| `assets/lumen_hdr/support.rows` | where the kernel module may load: the property of the model code and one row per kernel + vendor display driver set it was built for and proven on live (grammar: `Support.java` of the Store module) |
| `assets/lumen_kmod/kmod.rows` | the kernel modules Lumen Core loads on an image with the capability kmod (grammar: lumen-core `KmodRows`): one row per kernel profile with its file, sha256, the hub API major, the parameters the Store module asks Core to set (`KmodLoader`, same order, enable last) and its hub stage |
| `assets/lumen_kmod/lumen_hdr_k192.ko` | the hub client built from `kernel/` (`kernel/tools/build_client.sh`) for kernel profile k192: imports only the kernel and the hub's `lumen_port_v1_*`; gate record `kernel/prebuilt/lumen_hdr_k192.ko.gate.json` against every stock build of k192 with the tree's hub loaded first; not in the public repository (no ELF file is), only inside the module's APK |
| `assets/lumen_hdr/lumen_hdr_k5.15.192.ko` | the self-contained kernel module of the legacy path (images without Core's kmod), built from `kernel/legacy/` for the X50 line kernel (`kernel/prebuilt/README.md`); not in the public repository, only inside the module's APK |
| `assets/lumen_hdr/lumen_hdr_guard.sh` | the legacy path's root guard the module starts once per power-on through the unit's own adbd: loads the kernel module only on a proven set with its hash checked, switches it as the module asks, puts the stock picture back when asked, when the module is removed or its data cleared |
| `kernel/` | the kernel module's source, build kit, offline load gate and host tests (GNU GPL v2, `kernel/LICENSE`) |
| `test/guard_test.sh` | the guard on a fake root (`tools/suites.tsv`). The table against real unit readings and kmod.rows against `KmodLoader` are tested with the Store module |

Supported today: X50 Ultra, X50 Ultra Max and TITAN Noir, Noir Pro, Noir Max on stock v1.3.38 (one stock package, the
set the kernel module ran live on). Other families and firmware versions get a row only after their own live proof
(`kernel/README.md` "Where it may load"). On the hub path the table still decides before Core is asked, and the hub's
picture binding binds only on the proven picture memory layout (else the client is refused at its load and rolled
back).
