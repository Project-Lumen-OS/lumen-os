#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Real-time game menu controller (Gm3dModel / Gm3dMotion / Gm3dGate are plain Java): sh test/gm3d/run.sh
# Gm3dTest reads the shipped models (assets/gm3d) and checks the reader, framing, motion and the model/strip gate.
set -eu
T=$(cd "$(dirname "$0")" && pwd)
M=$(cd "$T/../.." && pwd)                           # apps/core/lumen-gamemenu
P="$M/src/org/lumen/projector/panel"
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/gm3d_test.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$P/GmModel.java" "$M/../lumen-hdmiports/src/org/lumen/hdmiports/GameDevice.java" "$P/Gm3dModel.java" "$P/Gm3dMotion.java" "$P/Gm3dGate.java" "$T/Gm3dTest.java"
bad=0
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.panel.Gm3dTest "$M/assets/gm3d" || bad=1
fail() { echo "FAIL $1"; bad=1; }
# ---- assets: the shaders and every model in the APK when one is given
for f in model.vert model.frag env.lge ps.lgm xbox.lgm switch.lgm pad.lgm; do
  [ -s "$M/assets/gm3d/$f" ] || fail "assets/gm3d/$f missing"
done
if [ -n "${GM_APK:-}" ]; then
  for f in model.vert model.frag env.lge ps.lgm xbox.lgm switch.lgm pad.lgm; do
    unzip -p "$GM_APK" "assets/gm3d/$f" > "$OUT/apk_$f" 2>/dev/null || { fail "$GM_APK lacks assets/gm3d/$f"; continue; }
    cmp -s "$OUT/apk_$f" "$M/assets/gm3d/$f" || fail "assets/gm3d/$f in $GM_APK differs"
  done
fi
[ $bad = 0 ] && echo "gm3d: ok"
exit $bad
