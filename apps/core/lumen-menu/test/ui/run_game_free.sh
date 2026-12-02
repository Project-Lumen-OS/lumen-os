#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The option Allow picture mode in game mode, key walk on an EMULATOR (never a user's projector): builds the menu walk
# APK of each model (test/ui/build.sh, MenuWalkActivity) and runs test/ui/game_free_walk.py in every language given
# (the option off: the picture mode row closed in game mode as stock; on: open, its list opens and a pick is written,
# motion compensation still closed). Two screenshots per model and language go to OUT. Any android-34 AVD.
#   sh apps/core/lumen-menu/test/ui/run_game_free.sh SERIAL [OUT] [DEVICE ...]   LANGS="en ru ar" by default
set -eu
SERIAL=${1:?serial}; shift
OUT=${1:-$(mktemp -d)}; [ $# -gt 0 ] && shift
: "${OUT:?}"
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
[ $# -gt 0 ] || set -- g0111:X50Projector h0063:X50Projector goat_elegant:HbProjector horse_popular:Z9xProjector
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null </dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null </dev/null
bad=0
for da in "$@"; do
  d=${da%%:*}; app=${da#*:}
  bash "$HERE/build.sh" "$OUT/$d" "$d" "$app" >/dev/null
  p=$(cat "$OUT/$d/package")
  "$ADB" -s "$SERIAL" uninstall "$p" >/dev/null 2>&1 </dev/null || true     # a fresh install: the option's default
  "$ADB" -s "$SERIAL" install -r -g "$OUT/$d/walk.apk" >/dev/null </dev/null
  for l in ${LANGS:-en ru ar}; do
    "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales "$l" >/dev/null </dev/null
    echo "== $d $l"
    python3 "$HERE/game_free_walk.py" "$SERIAL" "$p" --shot "$OUT/${d}_${l}" </dev/null || bad=1
  done
  "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales en >/dev/null </dev/null
done
[ $bad = 0 ] && echo "game free walk: all green" || { echo "game free walk: RED"; exit 1; }
