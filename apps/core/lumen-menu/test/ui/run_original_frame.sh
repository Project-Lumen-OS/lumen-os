#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Original frame of motion compensation on a TITAN, key walk on an EMULATOR (never a user's projector): builds the menu
# walk APK of each model (test/ui/build.sh, MenuWalkActivity; DEVICE or DEVICE:APP, LumenProjector by default) and runs
# test/ui/original_frame_walk.py in every language given, once per firmware answer of the X50 family adapter: v1.3.38
# (real_cinema_mode 1, 160 alone), v1.2.99 with the stock timing step taken, v1.2.99 with it refused (the IMAX toast,
# the video toast). One screenshot per model, language and answer goes to OUT (the Original frame on, after the toast).
#   sh apps/core/lumen-menu/test/ui/run_original_frame.sh SERIAL [OUT] [DEVICE[:APP] ...]   LANGS="en ru ar"
set -eu
SERIAL=${1:?serial}; shift
OUT=${1:-$(mktemp -d)}; [ $# -gt 0 ] && shift
: "${OUT:?}"
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
[ $# -gt 0 ] || set -- h0063
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null </dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null </dev/null
bad=0
for m in "$@"; do
  d=${m%%:*}; a=LumenProjector; [ "$d" = "$m" ] || a=${m#*:}
  bash "$HERE/build.sh" "$OUT/$d" "$d" "$a" >/dev/null
  "$ADB" -s "$SERIAL" install -r -g "$OUT/$d/walk.apk" >/dev/null </dev/null
  p=$(cat "$OUT/$d/package")
  for l in ${LANGS:-en ru ar}; do
    "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales "$l" >/dev/null </dev/null
    for f in "v1.3.38" "v1.2.99" "v1.2.99 imax" "v1.2.99 video"; do
      fw=${f%% *}; r=; [ "$fw" = "$f" ] || r="--refused ${f#* }"
      echo "== $d $l $f"
      # shellcheck disable=SC2086
      python3 "$HERE/original_frame_walk.py" "$SERIAL" "$p" "$OUT/$d/tree" --firmware "$fw" $r \
        --shot "$OUT/${d}_${l}_$(echo "$f" | tr ' .' '__').png" </dev/null || bad=1
    done
  done
  "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$p" --locales en >/dev/null </dev/null
done
exit $bad
