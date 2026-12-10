#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The Lumen option Allow original frame rate in game mode, key walk on an EMULATOR (never a user's projector): builds
# the menu walk APK of each model (test/ui/build.sh, MenuWalkActivity; DEVICE or DEVICE:APP, LumenProjector by default;
# a trailing ! = a model without the row) and runs test/ui/game_native_fps_walk.py in every language given (the option
# under Allow picture mode in game mode, OK on and off with the focus kept, BACK out). Two screenshots per model and
# language go to OUT (the option focused, then on with the focus moved up); one for a model without the row.
#   sh apps/core/lumen-menu/test/ui/run_game_native_fps.sh SERIAL [OUT] [DEVICE[:APP][!] ...]   LANGS="en ru ar"
set -eu
SERIAL=${1:?serial}; shift
OUT=${1:-$(mktemp -d)}; [ $# -gt 0 ] && shift
: "${OUT:?}"
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
[ $# -gt 0 ] || set -- g0111 h0063 g0155 'g0082:LumenProjector!' 'g0109!'
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null </dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null </dev/null
bad=0
for m in "$@"; do
  absent=; case $m in *!) absent=--absent; m=${m%!} ;; esac
  d=${m%%:*}; a=LumenProjector; [ "$d" = "$m" ] || a=${m#*:}
  bash "$HERE/build.sh" "$OUT/$d" "$d" "$a" >/dev/null
  "$ADB" -s "$SERIAL" install -r -g "$OUT/$d/walk.apk" >/dev/null </dev/null
  p=$(cat "$OUT/$d/package")
  for l in ${LANGS:-en ru ar}; do
    "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales "$l" >/dev/null </dev/null
    echo "== $d $l"
    python3 "$HERE/game_native_fps_walk.py" "$SERIAL" "$p" "$OUT/$d/tree" $absent --shot "$OUT/${d}_${l}.png" </dev/null \
      || bad=1
  done
  "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales en >/dev/null </dev/null
done
exit $bad
