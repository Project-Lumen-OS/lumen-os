#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# X50 quick menu key walks on an EMULATOR (never a user's projector): builds the test APK (test/ui/build.sh), installs
# it, runs test/ui/eye_ui_test.py (eye protection), dv_ui_test.py (the picture mode list with Dolby Vision), theme_ui_test.py,
# bt_ui_test.py and allsettings_ui_test.py (the X50 live audit of 2026-11-24), then the lens memory page over the stock
# v1.3.38 vendor texts (build_lens.sh, lens_ui_test.py; its APK takes the package last).
#   sh apps/LumenProjector/host/activity/test/ui/run.sh SERIAL [OUT]
set -eu
SERIAL=${1:?serial}
OUT=${2:-$(mktemp -d)}
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
bash "$HERE/build.sh" "$OUT" >/dev/null
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null
"$ADB" -s "$SERIAL" install -r -g "$OUT/x50walk.apk" >/dev/null
bad=0
python3 "$HERE/eye_ui_test.py" "$SERIAL" || bad=1
python3 "$HERE/dv_ui_test.py" "$SERIAL" || bad=1
# the X50 live audit of 2026-11-24: the theme button, the Bluetooth tile, the All settings rail as stock
python3 "$HERE/theme_ui_test.py" "$SERIAL" || bad=1
python3 "$HERE/bt_ui_test.py" "$SERIAL" || bad=1
python3 "$HERE/allsettings_ui_test.py" "$SERIAL" || bad=1
bash "$HERE/build_lens.sh" "$OUT/lens" >/dev/null
"$ADB" -s "$SERIAL" install -r -g "$OUT/lens/lenswalk.apk" >/dev/null
python3 "$HERE/lens_ui_test.py" "$SERIAL" en ru ar || bad=1
exit $bad
