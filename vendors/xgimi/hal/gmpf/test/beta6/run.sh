#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# HB beta6 host checks: BoostRules (vendor-held Boost in Performance / Office), StrNoticeRules with the real StrGate over the stubs of test/power.
#   sh vendors/xgimi/hal/gmpf/test/beta6/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
T=$HERE/test/beta6
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17 2>/dev/null || /usr/libexec/java_home)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
P=$HERE/src/org/lumen/projector
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/boost" \
  "$P/panel/BoostRules.java" "$P/panel/BoostLeave.java" "$P/panel/BoostOutcome.java" "$T/BoostRulesTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/boost" org.lumen.projector.panel.BoostRulesTest
PS=$HERE/test/power/stubs
SHARED=$HERE/../../../../apps/LumenProjector/parts/power-key/src/org/lumen/projector/power
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/notice" \
  "$P/power/StrGate.java" "$SHARED/UpdateBusy.java" "$P/power/StrNoticeRules.java" "$P/power/StrNoticeKind.java" "$T/StrNoticeTest.java" \
  "$PS/android/content/Context.java" "$PS/android/content/BroadcastReceiver.java" "$PS/android/content/Intent.java" \
  "$PS/android/content/IntentFilter.java" "$PS/android/os/SystemProperties.java" "$PS/android/os/SystemClock.java" \
  "$PS/android/util/Log.java"
"$JAVA_HOME/bin/java" -cp "$OUT/notice" org.lumen.projector.power.StrNoticeTest
echo "beta6: all passed"
