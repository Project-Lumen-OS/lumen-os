#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# LumenEyeGuard host checks (plain Java, no android.jar): Device, NuiState, Armed (also the user's eye-protection
# switch), StockSwitch, Handshake with a fake Env, Enforce with a fake HAL and cover (also the blank), Guard with a fake
# clock, static checks of src/, res/ and the manifest (EyeGuardTest); the lumen-hal transport tests (no vendor call on
# the main thread); then tools/devices/check_aidl_hal.py on the
# sources and, with an APK (argument or $APK), on its dex: the Call list must equal
# devices/g0111/research/allowed_x50eyeguard.tsv and match the X50 code table, none BANNED or REVIEW.
# The app is two folders of one package (vendors/xgimi/platforms/mt9681/app/LumenEyeGuard.layers): this XGIMI half
# (vendors/xgimi/apps/eyeguard) and the generic half apps/eyeguard; the checks read the union of both as one app
# folder, apps/eyeguard of a scratch view whose apps/core and vendors/ are the tree's.
#   sh vendors/xgimi/apps/eyeguard/test/run.sh [APK]
set -eu
APK=${1:-${APK:-}}
VEN=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$VEN/../../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
: "${OUT:?}"
mkdir -p "$OUT/view/apps/eyeguard" "$OUT/classes"
ln -s "$G/apps/core" "$OUT/view/apps/core"; ln -s "$G/vendors" "$OUT/view/vendors"
(cd "$G/apps/eyeguard" && tar -cf - --exclude build --exclude .DS_Store .) | (cd "$OUT/view/apps/eyeguard" && tar -xf -)
(cd "$VEN" && tar -cf - --exclude build --exclude .DS_Store .) | (cd "$OUT/view/apps/eyeguard" && tar -xf -)
HERE=$OUT/view/apps/eyeguard
S=$HERE/src/org/lumen/x50/eyeguard
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/classes" \
  "$S/Device.java" "$S/Fit.java" "$S/NuiState.java" "$S/PersonCard.java" "$S/Enforce.java" "$S/Guard.java" "$S/Armed.java" "$S/Detector.java" "$S/Handshake.java" "$S/StockSwitch.java" "$S/LogPace.java" "$S/CoverCard.java" \
  "$S/ArmState.java" "$S/BlankCause.java" "$S/EnforceResult.java" "$S/GuardNotice.java" "$S/NuiKind.java" "$G/vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfModel.java" "$G/vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java" "$G/vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HalLog.java" "$G/vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HashRule.java" \
  "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java" "$HERE/test/org/lumen/x50/eyeguard/EyeGuardTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/classes" org.lumen.x50.eyeguard.EyeGuardTest "$HERE" "$G/devices"
# the shared transport this app sends through: no vendor call from the main thread
sh "$G/vendors/xgimi/modules/lumen-hal/test/run.sh"
set -- python3 -B "$G/tools/devices/check_aidl_hal.py" --app "$HERE" \
  --codes "$G/devices/g0111/research/aidl_codes.tsv" --codes "$G/devices/g0111/research/aidl_codes_v1254.tsv" \
  --codes "$G/devices/g0111/research/aidl_codes_v1338.tsv" --codes "$G/vendors/xgimi/lines/titan/research/aidl_codes_v1344.tsv" \
  --banned "$G/devices/g0130/research/banned.tsv" \
  --allowed "$G/devices/g0111/research/allowed_x50eyeguard.tsv" --module "$G/vendors/xgimi/modules/lumen-hal"
if [ -n "$APK" ]; then "$@" --dex "$APK"; else "$@"; echo "run.sh: no APK given, dex not checked"; fi
