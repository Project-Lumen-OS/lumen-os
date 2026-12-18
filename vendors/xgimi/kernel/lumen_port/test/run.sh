#!/bin/sh
# SPDX-License-Identifier: GPL-2.0
# Host test of the MT9681 picture binding of the Lumen kernel hub (vendors/xgimi/kernel/lumen_port: bind_mt9681.c and
# bind_mt9681_pq.c built with LP_HOST next to the hub's registry and chain, platform/kernel/lumen_port, against
# stand-ins of the stock display drivers: test/host_mt9681.c), suite lumen_port_bind of tools/arch/suites.sh. CC
# (default cc); LP_BIND (default the tree's bind_mt9681.c: the mutation check hands in an edited copy).
#   sh vendors/xgimi/kernel/lumen_port/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../../.." && pwd)
CORE=$G/platform/kernel/lumen_port
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_port_bind.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
mkdir -p "$OUT/src/test"
cp "$HERE"/bind_mt9681_pq.c "$HERE"/bind_mt9681_pq.h "$HERE"/bind_mt9681_os.h "$OUT/src/"
cp "${LP_BIND:-$HERE/bind_mt9681.c}" "$OUT/src/bind_mt9681.c"
cp "$HERE"/test/host_mt9681.c "$HERE"/test/host_kernel.h "$OUT/src/test/"
${CC:-cc} -DLP_HOST -I"$OUT/src/test" -I"$OUT/src" -I"$CORE" -O1 -Wall -Werror -Wno-unused-parameter -Wno-unused-function \
  -pthread -o "$OUT/host_mt9681" "$OUT/src/test/host_mt9681.c" "$CORE/lumen_port_core.c"
"$OUT/host_mt9681"
