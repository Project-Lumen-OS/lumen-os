# The built module the Lumen HDR Store module ships

`../../assets/lumen_hdr/lumen_hdr_k5.15.192.ko` (sha256 b7d62849d4d635c7257778acc8357b8ba6bf37b7c3dde2a58a3385289eef2a22)
is this folder's source built for the X50 line kernel 5.15.192-android14-11-gc245c06d4331-dirty (stock v1.3.38;
`../kernels/5.15.192-gc245c06d4331.env`: ACK android14-5.15-2025-10_r1, stock config, clang r487747c). Two builds gave
the same bytes. It ran live on an X50 Ultra G0111 on stock v1.3.38 under Lumen OS (loaded, switched on, the stock
picture back on unload; no Oops, no CFI report, taint unchanged).

`lumen_hdr_k5.15.192.ko.gate.json`: its offline load gate (`kt lumen-hdr verify-ko`, `../README.md` "Build") against the stock v1.3.38 kernel and
vendor modules: vermagic equal to stock mik.ko, struct module 896 bytes with init/exit at 328/872 like stock, 47
imports (vmlinux 40, mik 4, utpa2k 1, kdrv_xc 2) all CRC-equal, `__cfi_check` present: GATE GREEN.

The binary itself is not part of the public repository (no ELF file is): it ships only inside the Store module's APK,
and this folder is its complete source.
