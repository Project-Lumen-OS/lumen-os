#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Turn off light on black frames module host test (apps/modules/black-frame): the rule as the module runs it on Lumen
# Core makes the same light calls as the projector app's wiring did (BlackFrameParityTest, golden/black_frame_hal.txt),
# plus Core's kill switch, lease and the user's own light off. LUMEN_UPDATE=1 rewrites the golden.
#   sh apps/modules/black-frame/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/blackframe.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
A=$G/apps/core/lumen-light-rules/src/org/lumen/aipq
C=$G/apps/core/lumen-core/src/org/lumen/core
M=$G/apps/core/lumen-module-api/src/org/lumen/moduleapi
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$A/BlackFrame.java" "$A/BlackFrameRun.java" \
  "$A/OptionStore.java" "$C/CoreCalls.java" "$C/LightGovernor.java" "$C/CoreEvents.java" \
  "$G/apps/core/lumen-netapi/src/org/lumen/netapi/Projector.java" "$M/CoreProtocol.java" "$M/CorePort.java" \
  "$M/ModuleLink.java" "$HERE/src/org/lumen/module/blackframe/CoreBlackFrame.java" "$HERE/test/BlackFrameParityTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.aipq.BlackFrameParityTest "$HERE/test/golden/black_frame_hal.txt"
