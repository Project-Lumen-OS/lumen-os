#!/bin/bash
# SPDX-License-Identifier: GPL-2.0
# build.sh: builds the Lumen kernel hub lumen_port.ko of one kernel profile from this tree (source
# platform/kernel/lumen_port + the profile's bindings), twice in fresh folders, and keeps it only when both builds give
# the same bytes. On a build host with docker, KW = the kernel build work folder (the trees, stock
# configs and Module.symvers of builds.tsv, shim.py of platform/kernel/tools; made by vendors/xgimi/kernel/tools/prep_kw.sh), LB = the LineageOS 21
# prebuilts folder. Output OUT/<profile>/lumen_port.ko (+ its Module.symvers for clients, build.log, SHA256).
# A profile with bindings imports from the vendor modules its image loads before the hub: their exports (KW/prof/
# <stock>/vendor/*.ko of the builds.tsv row, tools/kt/kt kmod symvers; KT = another kt; in a tree without tools/kt/kt,
# KMOD_JAR = the jar of tools/kt/src/main/kotlin/org/lumen/kt/kmod/{Ko,Symvers}.kt, README.md) are the hub's
# KBUILD_EXTRA_SYMBOLS, and the gate record of every build checks them against that build's own vendor modules.
# CLIENTS = folders of client kernel modules (a Kbuild and their sources, complete): each is built against this very
# hub (the hub's lumen_port.h copied in, KBUILD_EXTRA_SYMBOLS = its Module.symvers) in the same two runs and kept as
# OUT/<profile>/clients/<module>.ko only when both runs give the same bytes.
#   [CLIENTS="DIR..."] bash vendors/xgimi/kernel/lumen_port/build.sh PROFILE OUT
# Then: copy OUT/<profile>/lumen_port.ko to prebuilt/lumen_port_<profile>.ko and record its gate
# (tools/kt/kt kmod accept ..., README.md "Gate").
set -eu
P=${1:?profile}; OUT=${2:?out folder}
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../../.." && pwd)
KW=${KW:?KW = the kernel work folder (vendors/xgimi/kernel/tools/prep_kw.sh)}
LB=${LB:-$HOME/lumen-base/lineage21/prebuilts}
row=$(awk -F'\t' -v p="$P" '$1 == p' "$HERE/builds.tsv")
[ -n "$row" ] || { echo "build.sh: no profile $P in builds.tsv" >&2; exit 2; }
IFS=$'\t' read -r _ A IMG CL TREE STOCK KREL SKIP BIND <<< "$row"
[ "${BIND:--}" = - ] && BIND=
VSYM=
[ "$IMG" = lineage ] && IMG=$(docker images --format '{{.Repository}}:{{.Tag}}' | grep '^lineage-' | grep -v sync | head -1)
mkdir -p "$OUT/$P"
OUT=$(cd "$OUT" && pwd)
# the source of this profile's hub: the generic core and the binding objects of its builds.tsv row (with every header
# of this folder; none: lp_bind_none.c)
SRC=$OUT/$P/src
rm -rf "$SRC"; mkdir -p "$SRC"
cp "$G"/platform/kernel/lumen_port/{Kbuild,lumen_port.h,lumen_port_core.c,lumen_port_core.h,lumen_port_main.c,lp_os.h,lp_bind_none.c} "$SRC/"
if [ -n "$BIND" ]; then
  for o in $BIND; do cp "$HERE/${o%.o}.c" "$SRC/"; done
  cp "$HERE"/*.h "$SRC/"
  V=$KW/prof/$STOCK/vendor
  ls "$V"/*.ko >/dev/null 2>&1 || { echo "build.sh: $P: the bindings need the vendor modules of $STOCK ($V)" >&2; exit 2; }
  if [ -z "${KT:-}" ] && [ ! -f "$G/tools/kt/kt" ]; then
    java -cp "${KMOD_JAR:?no tools/kt/kt here: KMOD_JAR = the jar of tools/kt/src/main/kotlin/org/lumen/kt/kmod/Ko.kt and Symvers.kt}" \
      org.lumen.kt.kmod.SymversKt --out "$OUT/$P/vendor.symvers" "$V"/*.ko
  else
    sh "${KT:-$G/tools/kt/kt}" kmod symvers --out "$OUT/$P/vendor.symvers" "$V"/*.ko
  fi
  VSYM=/o/vendor.symvers
fi
# the clients: complete folders, staged with the hub's API header
CS=$OUT/$P/clients_src
rm -rf "$CS" "$OUT/$P/clients"; mkdir -p "$CS" "$OUT/$P/clients"
for c in ${CLIENTS:-}; do
  n=$(sed -n 's/^obj-m[[:space:]]*:=[[:space:]]*\([a-z0-9_]*\)\.o.*/\1/p' "$c/Kbuild" | head -1)
  [ -n "$n" ] || { echo "build.sh: no obj-m module in $c/Kbuild" >&2; exit 2; }
  mkdir -p "$CS/$n"; cp "$c"/Kbuild "$c"/*.c "$c"/*.h "$CS/$n/"; cp "$G"/platform/kernel/lumen_port/lumen_port.h "$CS/$n/"
done
mounts=(-v "$KW:/k" -v "$SRC:/src:ro" -v "$CS:/cs:ro" -v "$OUT/$P:/o")
[ "$CL" != - ] && mounts+=(-v "$LB/clang/host/linux-x86/$CL:/tc/clang:ro" -v "$LB/kernel-build-tools/linux-x86:/tc/kbt:ro")
# shellcheck disable=SC2016
docker run --rm --name "lumen_port_$P" -e P="$P" -e A="$A" -e TREE="$TREE" -e STOCK="$STOCK" -e KREL="$KREL" \
  -e SKIP="$SKIP" -e LP_BINDINGS="$BIND" -e VSYM="$VSYM" -e HOST_UID="$(id -u)" -e J="${J:-8}" "${mounts[@]}" "$IMG" bash -c '
set -eu
L=/o/build.log; : > $L
if [ "$TREE" = "${TREE#p6tree}" ]; then
  # 5.15: ACK + the shim of the stock config, prepared once per profile (/k/kout_hub_<profile>)
  export PATH=/tc/clang/bin:/tc/kbt/bin:$PATH LD_LIBRARY_PATH=/tc/kbt/lib64
  [ -e /usr/include/openssl/ssl.h ] || (apt-get -qq update >/dev/null && DEBIAN_FRONTEND=noninteractive apt-get -qq install -y libssl-dev >/dev/null)
  K=/k/$TREE; O=/k/kout_hub_$P
  X=; [ "$A" = arm ] && X=CROSS_COMPILE=arm-linux-gnueabi-
  if [ ! -f $O/.prepared ] || ! cmp -s /k/prof/$STOCK/config $O/.stock_config; then
    rm -rf $O; mkdir -p $O; cp /k/prof/$STOCK/config $O/.config
    (cd $K && python3 /k/tools/shim.py $K /k/prof/$STOCK/config $([ "$SKIP" != - ] && echo $SKIP)) >> $L
    make -C $K O=$O ARCH=$A LLVM=1 LLVM_IAS=1 $X olddefconfig >> $L 2>&1
    make -C $K O=$O ARCH=$A LLVM=1 LLVM_IAS=1 $X -j$J modules_prepare >> $L 2>&1
    echo "$KREL" > $O/include/config/kernel.release
    echo "#define UTS_RELEASE \"$KREL\"" > $O/include/generated/utsrelease.h
    cp /k/prof/$STOCK/config $O/.stock_config; touch $O/.prepared
  fi
  cp /k/prof/$STOCK/Module.symvers $O/Module.symvers
  MK="make -C $K O=$O ARCH=$A LLVM=1 LLVM_IAS=1 $X"
else
  # 4.19: kernel.org 4.19.116 + the stock kheaders (the tree is prepared once, the Play 6 recipe)
  K=/k/$TREE
  cp /k/prof/$STOCK/Module.symvers $K/Module.symvers
  MK="make -C $K ARCH=arm CROSS_COMPILE=arm-linux-gnueabihf- CC=clang-11 HOSTCC=gcc LOCALVERSION=+"
fi
for n in 1 2; do
  rm -rf /b; mkdir -p /b/lumen_port; cp -a /src/. /b/lumen_port/
  $MK M=/b/lumen_port ${VSYM:+KBUILD_EXTRA_SYMBOLS=$VSYM} modules >> $L 2>&1 || { tail -20 $L; exit 1; }
  cp /b/lumen_port/lumen_port.ko /o/lumen_port.ko.$n
  cp /b/lumen_port/Module.symvers /o/lumen_port.symvers
  for c in $(ls /cs); do
    rm -rf /c; mkdir -p /c; cp -a /cs/$c /c/$c
    $MK M=/c/$c KBUILD_EXTRA_SYMBOLS=/b/lumen_port/Module.symvers modules >> $L 2>&1 || { tail -20 $L; exit 1; }
    cp /c/$c/$c.ko /o/clients/$c.ko.$n
  done
done
chown -R $HOST_UID:$HOST_UID /o 2>/dev/null || true
'
cd "$OUT/$P"
a=$(sha256sum lumen_port.ko.1 | cut -d" " -f1); b=$(sha256sum lumen_port.ko.2 | cut -d" " -f1)
[ "$a" = "$b" ] || { echo "build.sh: $P: two builds differ ($a $b)" >&2; exit 1; }
mv lumen_port.ko.1 lumen_port.ko; rm -f lumen_port.ko.2
echo "$a  lumen_port.ko" > SHA256
echo "BUILD_OK $P $a $(strings -a lumen_port.ko | grep -m1 '^vermagic=')"
for k in clients/*.ko.1; do
  [ -f "$k" ] || continue
  c=${k%.1}; x=$(sha256sum "$c.1" | cut -d" " -f1); y=$(sha256sum "$c.2" | cut -d" " -f1)
  [ "$x" = "$y" ] || { echo "build.sh: $P: two builds of $(basename "$c") differ ($x $y)" >&2; exit 1; }
  mv "$c.1" "$c"; rm -f "$c.2"
  echo "$x  $c" >> SHA256
  echo "CLIENT_OK $P $(basename "$c") $x"
done
