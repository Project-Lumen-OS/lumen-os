#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Game mode host checks: NonGameClose (stock's game mode close for a non game source under Auto), AllmGame (stock's
# start from the ALLM events, the game picture re-send), GameHdr (the HDR pick in game), GamePicture (the held levels of the removed option come back), GameTypeAuto (an old build's
# game mode Manual back to Auto once per input) and their wiring in GameProfile / X50NonGameClose / X50GameAuto. sh test/game/run.sh (from apps/LumenProjector/core); mutants: python3 test/game/mutate.py
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/game/NonGameClose.java" "$HERE/test/game/NonGameCloseTest.java" \
  "$HERE/src/org/lumen/projector/game/AllmGame.java" "$HERE/test/game/AllmGameTest.java" \
  "$HERE/src/org/lumen/projector/game/GameHdr.java" "$HERE/test/game/GameHdrTest.java" \
  "$HERE/src/org/lumen/projector/game/GameTypeAuto.java" "$HERE/test/game/GameTypeAutoTest.java" \
  "$HERE/src/org/lumen/projector/game/GamePicture.java" "$HERE/test/game/GamePictureTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.game.NonGameCloseTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.game.AllmGameTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.game.GameHdrTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.game.GameTypeAutoTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.game.GamePictureTest
python3 "$HERE/test/game/check_wiring.py"
