# lumen-hdr-mt9681: Lumen HDR on the MT9681 projectors

The vendor side of the Lumen Store module Lumen HDR (`apps/modules/lumen-hdr`, its recipe takes this module first):

| path | what |
|---|---|
| `assets/lumen_hdr/support.rows` | where the kernel module may load: the property of the model code and one row per kernel + vendor display driver set it was built for and proven on live (grammar: `Support.java` of the Store module) |
| `assets/lumen_hdr/lumen_hdr_k5.15.192.ko` | the kernel module built from `kernel/` for the X50 line kernel (`kernel/prebuilt/README.md`); not in the public repository (no ELF file is), only inside the module's APK |
| `assets/lumen_hdr/lumen_hdr_guard.sh` | the root guard the module starts once per power-on through the unit's own adbd: loads the kernel module only on a proven set with its hash checked, switches it as the module asks, puts the stock picture back when asked, when the module is removed or its data cleared |
| `kernel/` | the kernel module's source, build kit, offline load gate and host tests (GNU GPL v2, `kernel/LICENSE`) |
| `test/run.sh` | the table against real unit readings and the guard on a fake root (`tools/arch/suites.sh` suite `lumen_hdr_mt9681`) |

Supported today: X50 Ultra, X50 Ultra Max and TITAN Noir, Noir Pro, Noir Max on stock v1.3.38 (one stock package, the
set the kernel module ran live on). Other families and firmware versions get a row only after their own live proof
(`kernel/README.md` "Where it may load").
