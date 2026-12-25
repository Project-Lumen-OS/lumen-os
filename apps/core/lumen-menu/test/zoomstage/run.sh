#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The zoom and shift screen, host only: ZoomStageTest (the dial scale of the stock
# CompositeDialView, the picture in the panel and the four way check).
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
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.ZoomStageTest
echo "zoomstage: all passed"
