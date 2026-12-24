#!/bin/bash
# SPDX-License-Identifier: GPL-2.0
# prep_kw.sh: the kernel work folder KW the Lumen kernel modules are built in (vendors/xgimi/kernel/lumen_port/build.sh,
# vendors/xgimi/kernel/lumen_kexec/build.sh), from public sources plus the stock firmware of YOUR projector. Nothing of
# the vendor's comes from this repository: every stock file is yours (the boot image and vendor modules of its official
# FULL package, or of a dump of your unit), checked against the sha256 pins of
# vendors/xgimi/kernel/lumen_port/stock_inputs.sha256 before anything uses it. On a Linux build host with git, python3,
# curl and docker.
#   prep_kw.sh KW ack PROFILE                      the Android common kernel of the profile (k192, k167, k189: the ACK
#                                                  tag of the stock sublevel) into KW/<tree of builds.tsv>
#   prep_kw.sh KW stock PROFILE BOOT [FILE...]     the stock build of builds.tsv from BOOT (your boot image, or its raw
#                                                  kernel) into KW/prof/<stock> with kscan.py: config, Module.symvers,
#                                                  profile.json; refused unless the kernel, config and Module.symvers are
#                                                  the pinned ones. FILE: the stock modules the profile needs (k192:
#                                                  kdrv_xc.ko utpa2k.ko mik.ko of the same firmware, KW/prof/<stock>/
#                                                  vendor/; k419: kheaders.ko, KW/prof/<stock>/kheaders.ko), pinned too
#   prep_kw.sh KW p6tree                           k419 (after its stock step): kernel.org 4.19.116 prepared like the
#                                                  stock Play 6 kernel in lumen-kmod:clang11 (platform/kernel/tools/
#                                                  Dockerfile.clang11): the stock config, the headers of the stock
#                                                  kheaders.ko, the MT5889 machine headers of TCLOpenSource/mt9221
#                                                  (public, GPL-2.0 OR BSD-3-Clause) and kernel-arm-Makefile.patch (next
#                                                  to this script), into KW/p6tree/linux-4.19.116
# kscan.py and shim.py are the generic tools of platform/kernel/tools (README.md there).
# Then: KW=... bash vendors/xgimi/kernel/lumen_port/build.sh PROFILE OUT, or vendors/xgimi/kernel/lumen_kexec/build.sh.
set -eu
KW=${1:?usage: prep_kw.sh KW (ack PROFILE | stock PROFILE BOOT [FILE...] | p6tree)}; CMD=${2:?command}
H=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$H/../../../.." && pwd)
PT=$G/platform/kernel/tools
BT=$G/vendors/xgimi/kernel/lumen_port/builds.tsv
PINS=$G/vendors/xgimi/kernel/lumen_port/stock_inputs.sha256
# the Android common kernel tag of each 5.15 tree (the stock kernel's sublevel)
ACK_TAGS="ack192=android14-5.15-2025-10_r1 ack167=android14-5.15-2024-11_r1 ack189=android13-5.15-2025-09_r1"
ACK_COMMITS="f81cc694a5dbfe5b72a1631a3a68b6287b7e3f87 08f9380c9c2052ac78217fbb5bad1649af5c6e98 1c3825f8ac0ae8910e4e2368c0e901619de00fde"
LINUX_URL=https://cdn.kernel.org/pub/linux/kernel/v4.x/linux-4.19.116.tar.xz
LINUX_SHA=8ee65d23ec23abb4ae195ff354a15da7d6d20ed6dcecc40db02bd06b076b7b64
TCL_REPO=https://github.com/TCLOpenSource/mt9221.git
TCL_COMMIT=098aa173622fa59a5531b9b01d8f9fc3b0e539f8
TCL_DIR=drivers/mstar2/hal/mt5889/cpu/arm/include
# the machine headers the stock-like tree takes (the folder above without ct-ca9x4.h, motherboard.h, uncompress.h):
# sha256 of their sorted 'sha256sum ./path' lines
TCL_DIGEST=6795647c7a79e0d1224da2c58345491e8edfb922510c56fa236006c3ba8fca1e
die() { echo "prep_kw: $*" >&2; exit 1; }
sha() { sha256sum "$1" | cut -d' ' -f1; }
row() { awk -F'\t' -v p="$1" '$1 == p' "$BT"; }
pin() { awk -F'\t' -v p="$1" -v i="$2" '$1 == p && $2 == i { print $3 }' "$PINS"; }
check() {  # PROFILE ITEM FILE
  local want; want=$(pin "$1" "$2"); [ -n "$want" ] || die "$1: no pin for $2 in $PINS"
  [ "$(sha "$3")" = "$want" ] || die "$1 $2: $3 is not the pinned stock file (sha256 $(sha "$3"), want $want)"
  echo "ok $1 $2 $want"
}
mkdir -p "$KW"; KW=$(cd "$KW" && pwd)
case $CMD in
ack)
  P=${3:?profile}; r=$(row "$P"); [ -n "$r" ] || die "no profile $P in builds.tsv"
  TREE=$(echo "$r" | cut -f5)
  tag=$(for t in $ACK_TAGS; do [ "${t%%=*}" = "$TREE" ] && echo "${t#*=}"; done)
  [ -n "$tag" ] || die "$P: tree $TREE is not an Android common kernel (k419: p6tree)"
  [ -f "$KW/$TREE/Makefile" ] || git clone -q --depth 1 -b "$tag" https://android.googlesource.com/kernel/common "$KW/$TREE"
  case " $ACK_COMMITS " in *" $(git -C "$KW/$TREE" rev-parse HEAD) "*) ;; *) die "$TREE: $tag is not one of the pinned commits" ;; esac
  mkdir -p "$KW/tools"; cp "$PT/shim.py" "$KW/tools/shim.py"   # build.sh runs /k/tools/shim.py in its container
  echo "ACK_OK $P $TREE $tag $(git -C "$KW/$TREE" rev-parse HEAD)"
  ;;
stock)
  P=${3:?profile}; BOOT=${4:?boot image}; shift 4
  r=$(row "$P"); [ -n "$r" ] || die "no profile $P in builds.tsv"
  STOCK=$(echo "$r" | cut -f6)
  T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
  python3 "$PT/kscan.py" "$T" "$BOOT" > "$T/kscan.log" || { cat "$T/kscan.log"; die "kscan.py $BOOT"; }
  [ -d "$T/$STOCK" ] || die "$P: $BOOT is not the stock build $STOCK of builds.tsv (kscan.py: $(ls "$T" | grep -v kscan.log | tr '\n' ' '))"
  got=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["sha256"])' "$T/$STOCK/profile.json")
  [ "$got" = "$(pin "$P" kernel)" ] || die "$P: kernel sha256 $got is not the pinned one"
  echo "ok $P kernel $got"
  check "$P" config "$T/$STOCK/config"
  check "$P" Module.symvers "$T/$STOCK/Module.symvers"
  rm -rf "${KW:?}/prof/$STOCK"; mkdir -p "$KW/prof"; cp -a "$T/$STOCK" "$KW/prof/$STOCK"
  for f in "$@"; do
    n=$(basename "$f")
    if [ "$n" = kheaders.ko ]; then check "$P" kheaders.ko "$f"; cp "$f" "$KW/prof/$STOCK/kheaders.ko"
    else check "$P" "vendor/$n" "$f"; mkdir -p "$KW/prof/$STOCK/vendor"; cp "$f" "$KW/prof/$STOCK/vendor/$n"; fi
  done
  for i in $(awk -F'\t' -v p="$P" '$1 == p && $2 ~ /^vendor\// { print $2 }' "$PINS"); do
    [ -f "$KW/prof/$STOCK/$i" ] || die "$P: the binding needs $i of the same firmware (pass it after BOOT)"
  done
  echo "STOCK_OK $P $STOCK -> $KW/prof/$STOCK"
  ;;
p6tree)
  r=$(row k419); STOCK=$(echo "$r" | cut -f6); S=$KW/prof/$STOCK
  [ -f "$S/config" ] && [ -f "$S/kheaders.ko" ] || die "run 'prep_kw.sh KW stock k419 BOOT kheaders.ko' first"
  check k419 config "$S/config"; check k419 kheaders.ko "$S/kheaders.ko"
  mkdir -p "$KW/dl"
  [ -f "$KW/dl/linux-4.19.116.tar.xz" ] || curl -sfL -o "$KW/dl/linux-4.19.116.tar.xz" "$LINUX_URL"
  [ "$(sha "$KW/dl/linux-4.19.116.tar.xz")" = "$LINUX_SHA" ] || die "linux-4.19.116.tar.xz: sha256 is not $LINUX_SHA"
  M=$KW/dl/mt5889; rm -rf "$M" "$KW/dl/tcl"; mkdir -p "$KW/dl/tcl" "$M"
  (cd "$KW/dl/tcl" && git init -q && git remote add o "$TCL_REPO" && git fetch -q --depth 1 --filter=blob:none o "$TCL_COMMIT" \
    && git sparse-checkout set --no-cone "$TCL_DIR" && git checkout -q FETCH_HEAD)
  cp -a "$KW/dl/tcl/$TCL_DIR/." "$M/"; rm -f "$M/mach/ct-ca9x4.h" "$M/mach/motherboard.h" "$M/mach/uncompress.h"
  d=$(cd "$M" && find . -type f | sort | xargs sha256sum | sha256sum | cut -d' ' -f1)
  [ "$d" = "$TCL_DIGEST" ] || die "MT5889 machine headers: digest $d is not $TCL_DIGEST"
  docker image inspect lumen-kmod:clang11 > /dev/null 2>&1 || docker build -q -t lumen-kmod:clang11 -f "$PT/Dockerfile.clang11" "$PT"
  rm -rf "$KW/p6tree"; mkdir -p "$KW/p6tree"
  docker run --rm -e HOST_UID="$(id -u)" -v "$KW:/k" -v "$H:/t:ro" lumen-kmod:clang11 bash -c '
set -euo pipefail
cd /k/p6tree && tar -xf /k/dl/linux-4.19.116.tar.xz && cd linux-4.19.116
S=$(ls -d /k/prof/4.19.116+_* | head -1)
cp $S/config .config
export ARCH=arm CROSS_COMPILE=arm-linux-gnueabihf-
make -s CC=clang-11 HOSTCC=gcc LOCALVERSION=+ olddefconfig
make -s CC=clang-11 HOSTCC=gcc LOCALVERSION=+ modules_prepare
python3 - $S/kheaders.ko <<"PY"
import io, lzma, sys, tarfile
d = open(sys.argv[1], "rb").read()
i = d.find(b"\xfd7zXZ\x00")
assert i >= 0, "no xz in kheaders.ko"
raw = lzma.LZMADecompressor(format=lzma.FORMAT_XZ).decompress(d[i:])
tarfile.open(fileobj=io.BytesIO(raw)).extractall("/tmp/kh")
print("kheaders: %d bytes of tar" % len(raw))
PY
cp -a /tmp/kh/include/. include/
cp -a /tmp/kh/arch/arm/include/. arch/arm/include/
mkdir -p arch/arm/mach-mt5889/include && cp -a /k/dl/mt5889/. arch/arm/mach-mt5889/include/
grep -E "^CONFIG_" $S/config > include/config/auto.conf
patch -s arch/arm/Makefile < /t/kernel-arm-Makefile.patch
chown -R $HOST_UID:$HOST_UID /k/p6tree
cat include/config/kernel.release
'
  echo "P6TREE_OK $KW/p6tree/linux-4.19.116"
  ;;
*) die "unknown command $CMD (ack | stock | p6tree)" ;;
esac
