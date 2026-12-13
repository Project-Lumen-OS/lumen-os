#!/bin/sh
# SPDX-License-Identifier: GPL-2.0
# Host test of Lumen HDR's hub client (../lumen_hdr_main.c with ../lumen_hdr_curve.c, built from the exact files with
# test/client_shim.h in place of the kernel headers; the hub API header lumen_port.h from the tree's hub source): the
# handler on pq.tmo_lut as the hub's picture binding calls it (test/client_host.c). Needs a C compiler and the module's
# build tools (tools/kt/kt lumen-hdr tables). LH_MAIN: another copy of lumen_hdr_main.c (the mutation check,
# test/client_mutate.sh). Run by vendors/<vendor>/modules/lumen-hdr-mt9681/test/run.sh (suite lumen_hdr_mt9681).
#   sh kernel/test/client_test.sh (in the vendor module's folder)
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=$(cd "$HERE/../../../../.." && pwd)
API=$GSI/platform/kernel/lumen_port
T=$(mktemp -d "${TMPDIR:-/tmp}/lumen_hdr_client.XXXXXX")
: "${T:?}"
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/src/test" "$T/inc/linux"
cp "${LH_MAIN:-$HERE/lumen_hdr_main.c}" "$T/src/lumen_hdr_main.c"
cp "$HERE/lumen_hdr_curve.c" "$HERE/lumen_hdr_curve.h" "$T/src/"
cp "$HERE/test/client_host.c" "$HERE/test/client_shim.h" "$T/src/test/"
for h in module kernel mutex kobject sysfs jiffies string build_bug; do
  echo '#include "client_shim.h"' > "$T/inc/linux/$h.h"
done
sh "$GSI/tools/kt/kt" lumen-hdr tables "$T/src/lumen_hdr_tables.h" > /dev/null
${CC:-cc} -I"$T/inc" -I"$T/src/test" -I"$T/src" -I"$API" -O1 -Wall -Werror -Wno-unused-function -pthread \
  -o "$T/client_host" "$T/src/test/client_host.c" "$T/src/lumen_hdr_curve.c" -lm
"$T/client_host"
