#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The screensaver light (core dream/DreamLamp) and the sleep-timer fade (core power/TimerLamp) of the gmpf families
# (Z9X and every RS 20: hidl-gmpf, the three HB: aidl-gmpf) and their way back (core power/LampRules): scenarios over a
# fake gmpf client in virtual time (shim/: the rules of the core Hal), one JVM per scenario so the static state is
# fresh. In the repository it reads the core classes, in an assembled app (tools/devices/test_build.sh) the app's own.
#   sh vendors/xgimi/hal/gmpf/test/lamp/run.sh [-k substring]
# LAMP_FAIL_FAST=1 stops at the first red scenario (the mutants of mutate.py). Exit 3: it does not compile.
set -eu
T=$(cd "$(dirname "$0")" && pwd)
P=$(cd "$T/../.." && pwd)/src/org/lumen/projector
[ -f "$P/dream/DreamLamp.java" ] || P=${LUMEN_GSI:-$(cd "$T/../../../../../.." && pwd)}/apps/LumenProjector/core/src/org/lumen/projector
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
KEY=""
if [ "${1:-}" = "-k" ]; then KEY=$2; fi
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumenlamp.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
# quoted: the checkout path may hold spaces
GF="$P/GmpfFeatureList.java"; [ -f "$GF" ] || GF="$T/../../src/org/lumen/projector/GmpfFeatureList.java"
{ for f in "$GF" "$T/BoostStepTest.java" "$P/dream/DreamLamp.java" "$P/power/TimerLamp.java" "$P/power/LampRules.java" "$T/LampTest.java" "$T/DreamDrive.java"; do
    echo "\"$f\""
  done
  find "$T/shim" "$T/stubs" -name '*.java' | sed 's/.*/"&"/'
} > "$OUT/files"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/c" @"$OUT/files" || { echo "lamp: does not compile"; exit 3; }
"$JAVA_HOME/bin/java" -cp "$OUT/c" org.lumen.projector.BoostStepTest || { echo "lamp: BoostStepTest red"; exit 1; }
fail=0
n=0
"$JAVA_HOME/bin/java" -cp "$OUT/c" org.lumen.projector.power.LampTest > "$OUT/names"
while IFS= read -r name; do
  case "$name" in *"$KEY"*) ;; *) continue ;; esac
  n=$((n + 1))
  "$JAVA_HOME/bin/java" -cp "$OUT/c" org.lumen.projector.power.LampTest "$name" || {
    fail=$((fail + 1))
    [ "${LAMP_FAIL_FAST:-0}" = 1 ] && break
  }
done < "$OUT/names"
[ "$n" -gt 0 ] || { echo "lamp: no scenario matches '$KEY'"; exit 1; }
[ $fail -eq 0 ] || { echo "lamp: FAILED, $fail of $n scenarios red"; exit 1; }
echo "lamp: $n scenarios green"
