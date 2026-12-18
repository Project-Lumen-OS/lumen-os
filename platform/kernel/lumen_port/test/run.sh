#!/bin/sh
# SPDX-License-Identifier: GPL-2.0
# Host test of the Lumen kernel hub's registry and chain (platform/kernel/lumen_port: lumen_port_core.c with LP_HOST,
# test/host_chain.c), suite lumen_port of tools/arch/suites.sh. CC (default cc), LP_CORE (default the tree's
# lumen_port_core.c; the mutation check hands in an edited copy).   sh platform/kernel/lumen_port/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
CORE=${LP_CORE:-$HERE/lumen_port_core.c}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_port_host.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
mkdir -p "$OUT/src"
cp "$CORE" "$OUT/src/lumen_port_core.c"
${CC:-cc} -DLP_HOST -I"$HERE" -O1 -Wall -Werror -Wno-unused-parameter -pthread -o "$OUT/host_chain" \
  "$HERE/test/host_chain.c" "$OUT/src/lumen_port_core.c"
"$OUT/host_chain"
