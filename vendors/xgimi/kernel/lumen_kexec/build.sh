#!/bin/bash
# SPDX-License-Identifier: GPL-2.0
# build.sh OUT: builds lumen_kexec.ko for the Play 6 stock kernel 4.19.116+ from this folder, twice in fresh folders, in
# the container lumen-kmod:clang11 (platform/kernel/tools/Dockerfile.clang11), and keeps it only when both builds give
# the same bytes. KW = the kernel work folder after 'prep_kw.sh KW stock k419 ...' and 'prep_kw.sh KW p6tree'
# (vendors/xgimi/kernel/tools/prep_kw.sh): the 4.19.116 tree prepared like the stock kernel and the stock Module.symvers.
# Output OUT/lumen_kexec.ko (debug info stripped, as it was handed out) + OUT/SHA256. The container paths are the ones
# of the build whose sha256 the README names (the tree at /w/tree-1.7.116, the module in /w/out/kexec): the build id hashes
# the debug info, which names them, so other paths give other bytes.
set -eu
OUT=${1:?usage: KW=<kernel work folder> build.sh OUT}
KW=${KW:?KW = the kernel work folder (vendors/xgimi/kernel/tools/prep_kw.sh)}
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../../.." && pwd)
STOCK=$(awk -F'\t' '$1 == "k419" { print $6 }' "$G/vendors/xgimi/kernel/lumen_port/builds.tsv")
K=$KW/p6tree/linux-4.19.116
[ -f "$K/scripts/mod/modpost" ] || { echo "build.sh: no prepared tree $K (prep_kw.sh KW p6tree)" >&2; exit 2; }
[ -f "$KW/prof/$STOCK/Module.symvers" ] || { echo "build.sh: no $KW/prof/$STOCK (prep_kw.sh KW stock k419 ...)" >&2; exit 2; }
docker image inspect lumen-kmod:clang11 > /dev/null 2>&1 \
  || docker build -q -t lumen-kmod:clang11 -f "$G/platform/kernel/tools/Dockerfile.clang11" "$G/platform/kernel/tools"
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd)
docker run --rm -e HOST_UID="$(id -u)" -v "$KW/p6tree:/w/tree-1.7.116" -v "$KW/prof/$STOCK:/w/stock:ro" \
  -v "$HERE:/src:ro" -v "$OUT:/o" lumen-kmod:clang11 bash -c '
set -eu
export ARCH=arm CROSS_COMPILE=arm-linux-gnueabihf-
K=/w/tree-1.7.116/linux-4.19.116
cp /w/stock/Module.symvers $K/Module.symvers
for n in 1 2; do
  rm -rf /w/out; mkdir -p /w/out/kexec; cp /src/Kbuild /src/*.c /src/*.h /src/*.S /w/out/kexec/
  make -s -C $K M=/w/out/kexec CC=clang-11 HOSTCC=gcc modules
  arm-linux-gnueabihf-strip --strip-debug /w/out/kexec/lumen_kexec.ko
  cp /w/out/kexec/lumen_kexec.ko /o/lumen_kexec.ko.$n
done
chown $HOST_UID:$HOST_UID /o/lumen_kexec.ko.1 /o/lumen_kexec.ko.2
'
cd "$OUT"
a=$(sha256sum lumen_kexec.ko.1 | cut -d' ' -f1); b=$(sha256sum lumen_kexec.ko.2 | cut -d' ' -f1)
[ "$a" = "$b" ] || { echo "build.sh: two builds differ ($a $b)" >&2; exit 1; }
mv lumen_kexec.ko.1 lumen_kexec.ko; rm -f lumen_kexec.ko.2
echo "$a  lumen_kexec.ko" > SHA256
echo "BUILD_OK lumen_kexec $a $(strings -a lumen_kexec.ko | grep -m1 '^vermagic=')"
