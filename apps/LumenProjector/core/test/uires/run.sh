#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Interface resolution, boot reason and AK 109 unit host checks (display/UiRes, sys/BootReason and
# ak/AkPatternSpec are plain Java): sh test/uires/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
BR=$HERE/src/org/lumen/projector/sys/BootReason.java   # an assembled tree, else the shared projector files
[ -f "$BR" ] || BR=$(cd "$HERE/../../.." && pwd)/apps/LumenProjector/core/src/org/lumen/projector/sys/BootReason.java
[ -f "$BR" ] || BR=${LUMEN_GSI:-.}/apps/LumenProjector/core/src/org/lumen/projector/sys/BootReason.java
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/display/UiRes.java" "$HERE/src/org/lumen/projector/display/UiResKeep.java" "$BR" \
  "$HERE/src/org/lumen/projector/ak/AkPatternSpec.java" "$HERE/src/org/lumen/projector/ak/AkLayout.java" \
  "$HERE/test/uires/UiResTest.java" "$HERE/test/uires/AkUnitsTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.display.UiResTest
# the screen shows a resolution only as a left to right isolate (right to left languages broke a bare "3840 × 2160")
if grep -n "UiRes\.size(" "$HERE/src/org/lumen/projector/display/UiResPanel.java"; then
  echo "FAIL UiResPanel shows a bare UiRes.size: use UiRes.sizeLtr"; exit 1; fi
echo "ok   UiResPanel: every resolution is a left to right isolate"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.ak.AkUnitsTest
