#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The zoom and shift screen (z9x-zoom-shift-1129), host only: ZoomStageTest (the dial scale of the stock
# CompositeDialView, the picture in the panel and the four way check) and zoom_wiring.py (the families' flags, the
# optical zoom panel on the shared ZoomStage with 118 / 186 / 141, the texts in every language).
#   sh apps/core/lumen-menu/test/zoomstage/run.sh
set -eu
T=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$T/../../../../.." && pwd)
M=$G/apps/core/lumen-menu
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/zoomstage.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$M/src/org/lumen/menu/ZoomDial.java" \
  "$M/src/org/lumen/menu/PictureSpot.java" "$T/ZoomStageTest.java"
bad=0
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.ZoomStageTest || bad=1
python3 -B "$T/zoom_wiring.py" "$G" || bad=1
[ "$bad" = 0 ] && echo "zoomstage: all passed" || { echo "zoomstage: RED"; exit 1; }
