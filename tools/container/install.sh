#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# install.sh USE...: install the programs of programs.tsv for these uses (image, inputs, sdk, check, airplay, tests, release, base) on a computer with Ubuntu 26.04,
# in the versions that its archive has today. The container beside it has exactly those of the table. ./gradlew doctor says what is still missing.
#   bash tools/container/install.sh image inputs sdk check
set -euo pipefail
[ $# -gt 0 ] || { sed -n '3,5p' "$0"; exit 2; }
root=(); [ "$(id -u)" = 0 ] || root=(sudo)
mapfile -t packages < <(awk -F '\t' -v uses="$*" 'BEGIN { n = split(uses, u, " "); for (i = 1; i <= n; i++) want[u[i]] = 1 }
  !/^#/ { n = split($5, u, ","); for (i = 1; i <= n; i++) if (u[i] in want) { print $2; break } }' "$(dirname "$0")/programs.tsv" | sort -u)
[ ${#packages[@]} -gt 0 ] || { echo "install.sh: no program is for $*"; exit 2; }
"${root[@]}" apt-get update --quiet
"${root[@]}" env DEBIAN_FRONTEND=noninteractive apt-get install --quiet --yes --no-install-recommends "${packages[@]}"
