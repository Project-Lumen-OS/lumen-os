#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The Lumen option Turn off DBLE in 3D, key walk on an EMULATOR (never a user's projector): builds the menu walk APK of
# each model (test/ui/build.sh, MenuWalkActivity; DEVICE or DEVICE:APP, X50Projector by default) and runs
# test/ui/dble_off_3d_walk.py in every language given (the option under the 3D row with its note, OK on and off with the
# focus kept, BACK out). Two screenshots per model and language go to OUT (the option focused, then on with the focus
# moved to the 3D row).
#   sh apps/core/lumen-menu/test/ui/run_dble_off_3d.sh SERIAL [OUT] [DEVICE[:APP] ...]   LANGS="en ru ar" by default
set -eu
SERIAL=${1:?serial}; shift
OUT=${1:-$(mktemp -d)}; [ $# -gt 0 ] && shift
: "${OUT:?}"
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
[ $# -gt 0 ] || set -- g0111 h0063 g0155 g0109 horse_popular:Z9xProjector
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null </dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null </dev/null
bad=0
for m in "$@"; do
  d=${m%%:*}; a=X50Projector; [ "$d" = "$m" ] || a=${m#*:}
  bash "$HERE/build.sh" "$OUT/$d" "$d" "$a" >/dev/null
  "$ADB" -s "$SERIAL" install -r -g "$OUT/$d/walk.apk" >/dev/null </dev/null
  p=$(cat "$OUT/$d/package")
  for l in ${LANGS:-en ru ar}; do
    "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales "$l" >/dev/null </dev/null
    echo "== $d $l"
    python3 "$HERE/dble_off_3d_walk.py" "$SERIAL" "$p" "$OUT/$d/tree" --shot "$OUT/${d}_${l}.png" </dev/null || bad=1
  done
  "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales en >/dev/null </dev/null
done
exit $bad
