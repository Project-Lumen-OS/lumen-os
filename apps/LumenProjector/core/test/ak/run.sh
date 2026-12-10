#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Auto keystone screen host checks (ak/AkSteps, AkBoards, AkLayout and AkPatternSpec are plain Java): sh test/ak/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
A=$HERE/src/org/lumen/projector/ak
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$A/AkSteps.java" "$A/AkBoards.java" "$A/AkLayout.java" "$A/AkPatternSpec.java" \
  "$HERE/test/ak/AkStepsTest.java" "$HERE/test/ak/AkBoardsTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.ak.AkStepsTest
