#!/bin/bash
# run inside the kernel build container, /k = the work dir (kout prepared by prep.sh, the module source in /k/mod)
set -eu
export PATH=/k/tc/clang-r487747c/bin:/k/tc/kbt/bin:$PATH
export LD_LIBRARY_PATH=/k/tc/kbt/lib64
cd /k/mod
make -C /k/ack O=/k/kout M=/k/mod ARCH=arm64 LLVM=1 LLVM_IAS=1 clean >/dev/null 2>&1 || true
make -C /k/ack O=/k/kout M=/k/mod ARCH=arm64 LLVM=1 LLVM_IAS=1 modules 2>&1 | tee /k/mod_build.log | tail -20
ls -la /k/mod/lumen_hdr.ko
