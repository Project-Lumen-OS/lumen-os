#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# source_gate.sh KIT [TREE]: the source gate of one release (2026-12-16: every image names the public commit it
# was built from, the release is tagged on that commit, nothing is published on drift). Run by publish.sh before
# anything is uploaded, on the build host; exit 0 = SOURCE_GATE_OK <commit>, 1 = SOURCE_GATE_RED <why>.
#   1. KIT/BUILD_INFO.txt names source_commit=P, a full commit id: the build ran with LUMEN_SOURCE_COMMIT=P, which
#      build-logic/image/props.py writes into the image as ro.lumen.source_commit next to ro.lumen.build_id
#   2. P is a commit of the public repository (PUBLIC_GIT, default its GitHub URL) and main there contains it
#   3. nothing is held back: TREE (default: the tree of this script) has no docs/repo/hold/ (docs/repo/README.md)
#   4. KIT/BUILD_INFO.public.txt: the release asset BUILD_INFO.txt, only the keys of PUBLIC_KEYS (no host path, no
#      build host name); a value with a home or temp path is refused
# The export of the image's private source commit to P (the wave kit, docs/repo/README.md "Export") comes first.
set -u
K=${1:?usage: source_gate.sh KIT [TREE]}
H=$(cd "$(dirname "$0")" && pwd)
T=${2:-$(cd "$H/../.." && pwd)}
PUBLIC_GIT=${PUBLIC_GIT:-https://github.com/Project-Lumen-OS/lumen-os.git}
CACHE=${SOURCE_GATE_CACHE:-${XDG_CACHE_HOME:-$HOME/.cache}/lumen-source-gate.git}
PUBLIC_KEYS="tag bid build_id version version_code ota_channel codename model source_commit base_sha256 base_build_id
stock_model_sha256 inputs_sha256 image size sha256 source_date_epoch uuid"
red() { echo "SOURCE_GATE_RED $*"; exit 1; }
I=$K/BUILD_INFO.txt
[ -f "$I" ] || red "no $I"
P=$(sed -n 's/^source_commit=//p' "$I")
[ "$(printf '%s\n' "$P" | grep -c .)" = 1 ] || red "$I names no source_commit or more than one (build with LUMEN_SOURCE_COMMIT)"
printf '%s' "$P" | grep -qE '^[0-9a-f]{40}$' || red "source_commit $P is not a full commit id"
[ ! -d "$T/docs/repo/hold" ] || [ -z "$(ls -A "$T/docs/repo/hold")" ] || red "files are held back ($T/docs/repo/hold)"
if [ ! -d "$CACHE" ]; then git init -q --bare "$CACHE" || red "cannot make $CACHE"; fi
git -C "$CACHE" fetch -q --filter=blob:none "$PUBLIC_GIT" "+refs/heads/main:refs/heads/main" 2> /dev/null \
  || git -C "$CACHE" fetch -q "$PUBLIC_GIT" "+refs/heads/main:refs/heads/main" || red "cannot fetch main of $PUBLIC_GIT"
git -C "$CACHE" cat-file -e "$P^{commit}" 2> /dev/null || red "$P is not a commit of $PUBLIC_GIT main"
git -C "$CACHE" merge-base --is-ancestor "$P" refs/heads/main || red "$P is not on main of $PUBLIC_GIT"
O=$K/BUILD_INFO.public.txt; : > "$O"
for k in $PUBLIC_KEYS; do
  v=$(sed -n "s/^$k=//p" "$I" | head -1)
  [ -n "$v" ] || continue
  case $v in */home/*|*/Users/*|*/tmp/*|*/root/*|*@*) red "BUILD_INFO $k holds a path or an address" ;; esac
  printf '%s=%s\n' "$k" "$v" >> "$O"
done
echo "SOURCE_GATE_OK $P"
