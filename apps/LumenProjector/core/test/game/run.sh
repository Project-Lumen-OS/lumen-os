#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Game mode host checks: NonGameClose (stock's game mode close for a non game source under Auto) and its wiring in
# GameProfile. sh test/game/run.sh (from apps/LumenProjector/core); mutants: python3 test/game/mutate.py
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/game/NonGameClose.java" "$HERE/test/game/NonGameCloseTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.game.NonGameCloseTest
python3 "$HERE/test/game/check_wiring.py"
