#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Dynamic laser module host test (apps/modules/dynamic-light): the rule as the module runs it on Lumen
# Core makes the same light calls as the projector app's wiring did (DynamicLightParityTest, golden/dynamic_light_hal.txt),
# plus Core's clamps, write limit, kill switch and lease. LUMEN_UPDATE=1 rewrites the golden.
#   sh apps/modules/dynamic-light/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/dynamiclight.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
A=$G/apps/core/lumen-light-rules/src/org/lumen/aipq
C=$G/apps/core/lumen-core/src/org/lumen/core
M=$G/apps/core/lumen-module-api/src/org/lumen/moduleapi
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$A/DynamicLight.java" "$A/DynamicLightRun.java" \
  "$A/FrameStats.java" "$A/BlackFrame.java" "$A/BlackFrameRun.java" "$A/OptionStore.java" "$C/CoreCalls.java" \
  "$C/LightGovernor.java" "$C/CoreEvents.java" "$C/ModuleRowValues.java" "$C/ModuleSettings.java" "$M/ModuleRows.java" \
  "$G/apps/core/lumen-netapi/src/org/lumen/netapi/Projector.java" "$M/CoreProtocol.java" "$M/CorePort.java" \
  "$M/ModuleLink.java" "$HERE/src/org/lumen/module/dynamiclight/CoreDynamicLight.java" "$HERE/test/DynamicLightParityTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.aipq.DynamicLightParityTest "$HERE/test/golden/dynamic_light_hal.txt"
# the module's service (Android, read from the source): it ticks the DBLE hold with the rule's active state
grep -q 'if (h != null) h.tick(r != null && r.active(), android.os.SystemClock.uptimeMillis());' \
  "$HERE/src/org/lumen/module/dynamiclight/LumenDynamicLightService.java" \
  && echo "ok   the service holds DBLE only while the rule is active" \
  || { echo "FAIL the service does not hold DBLE by DynamicLightRun.active"; exit 1; }
