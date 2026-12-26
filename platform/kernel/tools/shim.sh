#!/bin/bash
# SPDX-License-Identifier: GPL-2.0
# shim.sh SRC STOCKCFG [NAME,NAME]: olddefconfig drops every option of the stock config that nothing in the public kernel SRC selects. So this
# adds an option to its Kconfig that selects all of them that SRC knows and STOCKCFG has as =y, but for the named ones.
set -euo pipefail
SRC=${1:?kernel tree}; CFG=${2:?stock config}; SKIP=${3:-}
grep -rhE --include='Kconfig*' --exclude=Kconfig.lumenshim --exclude-dir='.git*' '^[[:space:]]*(menu)?config[[:space:]]+[A-Za-z0-9_]+[[:space:]]*$' "$SRC" |
  awk -v skip="$SKIP" 'BEGIN { print "config LUMEN_STOCK_SELECTS\n\tdef_bool y"; n = split(skip, s, ","); for (i = 1; i <= n; i++) no[s[i]] }
    NR == FNR { known[$2]; next }
    /^CONFIG_[A-Za-z0-9_]+=y$/ { name = substr($0, 8, length($0) - 9); if (name in known && !(name in no)) print "\tselect " name }' - "$CFG" > "$SRC/Kconfig.lumenshim"
grep -q Kconfig.lumenshim "$SRC/Kconfig" || printf '\nsource "Kconfig.lumenshim"\n' >> "$SRC/Kconfig"
echo "shim selects $(grep -c select "$SRC/Kconfig.lumenshim")"
