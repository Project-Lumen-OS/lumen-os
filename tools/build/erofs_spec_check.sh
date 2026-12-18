#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# erofs_spec_check.sh: every member the member spec adds or replaces with a label (tools/build/engine.py tar_spec:
# lines 'A PATH MODE ...' and 'P PATH MODE LABEL') is in the erofs image owned by root and carries an xattr (its
# SELinux label). The content of each is read back by erofs_tar.sh.
#   erofs_spec_check.sh DUMP IMG SPEC      DUMP: a dump.erofs
set -euo pipefail
[ $# -eq 3 ] || { echo "usage: erofs_spec_check.sh DUMP IMG SPEC" >&2; exit 2; }
DUMP=$1 IMG=$2 SPEC=$3
n=0
while read -r k p _; do
  [ "$k" = A ] || [ "$k" = P ] || continue
  info=$("$DUMP" --path="/$p" "$IMG" 2>&1) || { echo "$info"; echo "dump.erofs $p failed" >&2; exit 1; }
  echo "$info" | grep -q 'Uid: 0' || { echo "$p: uid is not 0" >&2; exit 1; }
  echo "$info" | grep -qE 'Xattr size: [1-9]' || { echo "$p: no xattr (SELinux label)" >&2; exit 1; }
  n=$((n + 1))
done < "$SPEC"
echo "labels: $n added or replaced members owned by root with an xattr"
