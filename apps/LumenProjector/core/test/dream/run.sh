#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Screensaver default host checks (dream/DreamDefaults is plain Java): sh test/dream/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
# lumen-system's Show list: in an assembled app tree (tools/devices/test_build.sh) the module sources sit in its src/
SHOW=$HERE/src/org/lumen/system/ScreensaverShow.java
[ -f "$SHOW" ] || SHOW=$HERE/../../core/lumen-system/src/org/lumen/system/ScreensaverShow.java
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/dream/DreamDefaults.java" "$HERE/src/org/lumen/projector/dream/DreamActive.java" \
  "$HERE/src/org/lumen/projector/dream/DreamShown.java" "$HERE/test/dream/DreamDefaultsTest.java" \
  "$SHOW"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.dream.DreamDefaultsTest
