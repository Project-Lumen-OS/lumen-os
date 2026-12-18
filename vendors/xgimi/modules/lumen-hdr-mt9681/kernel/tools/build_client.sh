#!/bin/bash
# SPDX-License-Identifier: GPL-2.0
# build_client.sh: builds Lumen HDR, the hub client (../lumen_hdr_main.c + ../lumen_hdr_curve.c), for one kernel profile
# of the hub (vendors/<vendor>/kernel/lumen_port/builds.tsv) on a build host: stages the folder with the generated
# tables (tools/kt/kt lumen-hdr tables: ST 2084 EOTF and gamma 2.2, public formulas) and hands it to the hub's build.sh
# as a client, which builds the hub and this module twice in fresh folders against that very hub and keeps both only
# when the two runs give the same bytes. Output OUT/<profile>/clients/lumen_hdr.ko (and the hub, its Module.symvers).
#   bash vendors/xgimi/modules/lumen-hdr-mt9681/kernel/tools/build_client.sh k192 OUT
# Then copy it to assets/lumen_kmod/lumen_hdr_<profile>.ko, its sha256 into assets/lumen_kmod/kmod.rows, and record its
# gate: tools/kt/kt kmod record-client --module vendors/<vendor>/modules/lumen-hdr-mt9681 --stock-root KW/prof
#   --cmdline KW/prof/cmdline_mt9681.txt --modsyms OUT/<profile>/lumen_port.symvers --commit <tree commit>
set -eu
P=${1:?profile}; OUT=${2:?out folder}
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../../../.." && pwd)
VENDOR=$(basename "$(cd "$HERE/../../.." && pwd)")
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
ST=$OUT/stage/lumen_hdr
rm -rf "$ST"; mkdir -p "$ST"
cp "$HERE"/Kbuild "$HERE"/*.c "$HERE"/*.h "$ST/"
if [ -z "${KT:-}" ] && [ ! -f "$G/tools/kt/kt" ]; then
  # a tree without the kt launcher (the public repository): the jar of tools/kt/src/main/kotlin/org/lumen/kt/hdr
  # (LumenHdr.kt, its header), and the hub's build.sh its KMOD_JAR
  java -cp "${HDR_JAR:?no tools/kt/kt here: HDR_JAR = the jar of tools/kt/src/main/kotlin/org/lumen/kt/hdr}" \
    org.lumen.kt.hdr.LumenHdrKt tables "$ST/lumen_hdr_tables.h"
else
  sh "${KT:-$G/tools/kt/kt}" lumen-hdr tables "$ST/lumen_hdr_tables.h"
fi
CLIENTS=$ST bash "$G/vendors/$VENDOR/kernel/lumen_port/build.sh" "$P" "$OUT"
