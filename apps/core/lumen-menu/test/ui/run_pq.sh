#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The picture sliders, key walk on an EMULATOR (never a user's projector): builds the menu walk APK of one model of
# every family (test/ui/build.sh, MenuWalkActivity) and runs test/ui/pq_walk.py twice: the user's sequence (sharpness
# 50 -> 13, then the brightness: both reach the device, the sharpness stays 13; Z9X HB 2026-11-30) and a device that
# refuses the sharpness (the row shows the device's value at once). Any android-34 AVD.
#   sh apps/core/lumen-menu/test/ui/run_pq.sh SERIAL [OUT] [DEVICE:APP ...]
set -eu
SERIAL=${1:?serial}; shift
OUT=${1:-$(mktemp -d)}; [ $# -gt 0 ] && shift
: "${OUT:?}"
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
[ $# -gt 0 ] || set -- horse_popular:Z9xProjector goat_elegant:HbProjector dragon_healthy:Play6Projector \
  g0086:Z9xProjector g0111:X50Projector h0063:X50Projector g0155:X50Projector g0104:X50Projector
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null </dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null </dev/null
bad=0
for m in "$@"; do
  d=${m%%:*} a=${m#*:}
  bash "$HERE/build.sh" "$OUT/$d" "$d" "$a" >/dev/null
  "$ADB" -s "$SERIAL" install -r -g "$OUT/$d/walk.apk" >/dev/null </dev/null
  p=$(cat "$OUT/$d/package")
  "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales en >/dev/null </dev/null
  for r in "" --refuse; do
    echo "== $d ($a, $p) ${r:-taken}"
    python3 "$HERE/pq_walk.py" "$SERIAL" "$p" $r </dev/null || bad=1
  done
done
exit $bad
