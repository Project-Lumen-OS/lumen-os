#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# hb-t7 sleep decision host check (power/StrGate with stubs for the few Android classes it uses) against the image
# props devices/g0130/image/hb_lumen_prop.txt, then the stock STR prepare (power/StrPrepare, StrPrepareTest):
#   sh vendors/xgimi/hal/gmpf/test/power/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
GSI=$(cd "$HERE/../../../.." && pwd)
T=$HERE/test/power
PARTS=$GSI/apps/LumenProjector/parts
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/gate" \
  "$HERE/src/org/lumen/projector/power/StrGate.java" "$PARTS/power-key/src/org/lumen/projector/power/UpdateBusy.java" \
  "$T/stubs/android/content/Context.java" "$T/stubs/android/content/BroadcastReceiver.java" \
  "$T/stubs/android/content/Intent.java" "$T/stubs/android/content/IntentFilter.java" \
  "$T/stubs/android/os/SystemProperties.java" "$T/stubs/android/os/SystemClock.java" \
  "$T/stubs/android/util/Log.java" "$T/StrGateTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/gate" org.lumen.projector.power.StrGateTest "$GSI/devices/g0130/image/hb_lumen_prop.txt"
# an earlier change (GitHub issue 5): the stock STR prepare of the gmpf families, the issue's replay and the wiring
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/prepare" "$PARTS/deep-sleep/src/org/lumen/projector/power/StrPrepare.java" "$T/StrPrepareTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/prepare" org.lumen.projector.power.StrPrepareTest "$GSI"
