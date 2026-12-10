#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The TITAN rainbow reduction mode, key walk on an EMULATOR (never a user's projector): builds the menu walk APK of
# each TITAN model (test/ui/build.sh, MenuWalkActivity) and runs test/ui/rbe_mode_walk.py in every language given,
# without and with Boost (the switch, then Standard and Enhanced shown only while it is on, Enhanced grey in Boost).
# One screenshot per model, language and Boost state goes to OUT. Any android-34 AVD.
#   sh apps/core/lumen-menu/test/ui/run_rbe_mode.sh SERIAL [OUT] [DEVICE ...]   LANGS="en ru ar" by default
set -eu
SERIAL=${1:?serial}; shift
OUT=${1:-$(mktemp -d)}; [ $# -gt 0 ] && shift
: "${OUT:?}"
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
[ $# -gt 0 ] || set -- h0061 h0062 h0063
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null </dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null </dev/null
bad=0
for d in "$@"; do
  bash "$HERE/build.sh" "$OUT/$d" "$d" LumenProjector >/dev/null
  "$ADB" -s "$SERIAL" install -r -g "$OUT/$d/walk.apk" >/dev/null </dev/null
  p=$(cat "$OUT/$d/package")
  for l in ${LANGS:-en ru ar}; do
    "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales "$l" >/dev/null </dev/null
    for b in "" --boost; do
      echo "== $d $l ${b:-no Boost}"
      python3 "$HERE/rbe_mode_walk.py" "$SERIAL" "$p" "$OUT/$d/tree" $b --shot "$OUT/${d}_${l}${b:+_boost}.png" </dev/null || bad=1
    done
  done
  "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales en >/dev/null </dev/null
done
exit $bad
