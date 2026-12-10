#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# BACK on a remote key's place closes the menu at once, and the settings button opens the card, on an EMULATOR (never a
# user's projector): builds the quick menu walk APK of each model (test/ui/build.sh, WALK=QuickWalkActivity: the
# model's real assembled app) and runs test/ui/key_back_walk.py (TITAN Noir Max user, beta19).
#   sh apps/core/lumen-menu/test/ui/run_key_back.sh SERIAL [OUT] [DEVICE:APP[:LOCALE[:iris]] ...]
#   (iris: the model has an iris row, so the walk checks the iris action too: TITAN, X50 Ultra; not Z9X)
set -eu
SERIAL=${1:?serial}; shift
OUT=${1:-$(mktemp -d)}; [ $# -gt 0 ] && shift
: "${OUT:?}"
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
[ $# -gt 0 ] || set -- h0063:LumenProjector:en-US:iris h0063:LumenProjector:ru-RU:iris h0063:LumenProjector:ar:iris \
  g0111:LumenProjector:en-US:iris g0082:LumenProjector:en-US
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null </dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null </dev/null
bad=0
built=""
for m in "$@"; do
  d=${m%%:*} rest=${m#*:} loc=en-US flags=""
  case $rest in *:*) loc=${rest#*:} rest=${rest%%:*} ;; esac
  case $loc in *:iris) flags=--iris loc=${loc%:iris} ;; esac
  a=$rest
  case " $built " in *" $d "*) ;; *)
    WALK=QuickWalkActivity bash "$HERE/build.sh" "$OUT/$d" "$d" "$a" >/dev/null
    "$ADB" -s "$SERIAL" install -r -g "$OUT/$d/walk.apk" >/dev/null </dev/null
    built="$built $d" ;;
  esac
  p=$(cat "$OUT/$d/package")
  mkdir -p "$OUT/shots/$d-$loc"
  echo "== $d ($a, $p, $loc)"
  python3 "$HERE/key_back_walk.py" "$SERIAL" "$p" --locale "$loc" $flags --shots "$OUT/shots/$d-$loc" </dev/null || bad=1
done
exit $bad
