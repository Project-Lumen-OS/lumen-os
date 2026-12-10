#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The quick menu and choice rows of the TITAN Noir Max user's requests (2026-12-01), key walks on an EMULATOR (never a
# user's projector), one model of every family, en / ru / ar:
#   two_wide_walk.py     two wide tiles side by side on one line of the card and in the pencil editor (QuickPacker)
#   choice_wrap_walk.py  a list of named modes goes round at its ends, levels stop (menu.json "ordered", ChoiceStep)
#   sh apps/core/lumen-menu/test/ui/run_wrap.sh SERIAL [OUT [SHOTS]] [DEVICE:APP:NAMED:ORDERED[:VIA] ...]
set -eu
[ -n "${1:-}" ] || { echo "SKIP: an emulator walk, give the serial of an emulator: sh $0 SERIAL [OUT [SHOTS]]"; exit 77; }
SERIAL=$1; shift
OUT=${1:-$(mktemp -d)}; [ $# -gt 0 ] && shift
SHOTS=${1:-$OUT/shots}; [ $# -gt 0 ] && shift
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
LOCALES=${LOCALES:-en ru ar}
[ $# -gt 0 ] || set -- h0063:LumenProjector:picture.gamut:picture.memc:via g0111:LumenProjector:picture.gamut:picture.memc:via \
  g0082:LumenProjector:picture.mode:picture.memc g0130:LumenProjector:picture.mode:picture.memc
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null </dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null </dev/null
bad=0
for m in "$@"; do
  IFS=: read -r d a named ordered via <<EOF
$m
EOF
  for w in QuickWalkActivity MenuWalkActivity; do
    WALK=$w bash "$HERE/build.sh" "$OUT/$d.$w" "$d" "$a" >/dev/null
  done
  for loc in $LOCALES; do
    for w in QuickWalkActivity MenuWalkActivity; do
      p=$(cat "$OUT/$d.$w/package")
      "$ADB" -s "$SERIAL" install -r -g "$OUT/$d.$w/walk.apk" >/dev/null </dev/null
      "$ADB" -s "$SERIAL" shell pm clear "$p" >/dev/null </dev/null
      mkdir -p "$SHOTS/$d/$loc"
      echo "== $d ($a, $p) $loc $w"
      if [ $w = QuickWalkActivity ]; then
        python3 "$HERE/two_wide_walk.py" "$SERIAL" "$p" --locale "$loc" --shots "$SHOTS/$d/$loc" </dev/null || bad=1
      else
        python3 "$HERE/choice_wrap_walk.py" "$SERIAL" "$p" "$named" "$ordered" ${via:+--via x} --locale "$loc" \
          --shots "$SHOTS/$d/$loc" </dev/null || bad=1
      fi
    done
  done
done
exit $bad
