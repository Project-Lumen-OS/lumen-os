#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Lumen AirPlay stands under the GPL, and its source is this repository (assets/licenses/SOURCE.txt). So NOTICE has to name the commits of the
# submodules that the app is really made of, and the app has to carry this NOTICE and this licence.
# sh apps/airplay/test/notice_test.sh ; exit 0 = all of it is so
set -eu
A=$(cd "$(dirname "$0")/.." && pwd)
bad=0 n=0
T=$(mktemp "${TMPDIR:-/tmp}/airplay_notice.XXXXXX") || exit 1
trap 'rm -f "$T"' EXIT
git -C "$A/../.." ls-tree HEAD apps/third_party/ > "$T"
while read -r _ kind commit path; do
  [ "$kind" = commit ] || continue
  n=$((n + 1))
  grep -q "commit $(printf '%.8s' "$commit")" "$A/NOTICE" || { echo "FAIL NOTICE does not name the commit $commit of $path"; bad=1; }
done < "$T"
[ "$n" -gt 0 ] || { echo "FAIL no submodule in apps/third_party"; bad=1; }
cmp "$A/NOTICE" "$A/assets/licenses/NOTICE.txt" || bad=1
cmp "$A/LICENSE" "$A/assets/licenses/GPL-3.0.txt" || bad=1
[ "$bad" = 0 ] && echo "notice_test: OK, $n submodules"
exit "$bad"
