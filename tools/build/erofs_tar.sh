#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The erofs image of a system tar (--tar=f), then fsck, a full extract and the read back of every member named in
# PATHS (sha256 in the tar = sha256 in the image). Runs where the LineageOS host tools are (TOOLS).
#   erofs_tar.sh TOOLS IMG TAR PATHS MIN_PATHS FLAGS...
set -euo pipefail
B=$1 IMG=$2 TAR=$3 PATHS=$4 MIN=$5; shift 5
export LD_LIBRARY_PATH=$B/../lib64
rm -f "$IMG"
"$B/mkfs.erofs" "$@" --tar=f "$IMG" "$TAR" > "$IMG.log" 2>&1 || { tail "$IMG.log"; exit 1; }
tail -3 "$IMG.log"
"$B/fsck.erofs" "$IMG" && echo FSCK_OK
X=$(mktemp -d); "$B/fsck.erofs" --extract="$X/x" "$IMG" > /dev/null && echo EXTRACT_OK
bad=0; n=0
while read -r p; do
  a=$(tar -xOf "$TAR" "$p" | sha256sum | cut -c1-64); f=$X/x/${p#system/}; [ -e "$f" ] || f=$X/x/$p
  b=$(sha256sum "$f" | cut -c1-64); n=$((n + 1)); [ "$a" = "$b" ] || { echo "MISMATCH $p"; bad=$((bad + 1)); }
done < "$PATHS"
rm -rf "$X"
echo "readback: $n files, $bad mismatches"; [ $bad = 0 ] && [ $n -ge "$MIN" ]
