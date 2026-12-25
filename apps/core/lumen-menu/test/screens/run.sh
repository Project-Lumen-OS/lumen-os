#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# x50-feedback1 screens on host stubs (no device): sh apps/core/lumen-menu/test/screens/run.sh [PNG_DIR]
# ScreensTest: the REAL QpdTip (focus page remote picture per remote kind), CornerView (four-corner keystone page,
#     stock KeyStoneWind look) and ShiftRangeView over ShiftRange (lens shift range, stock DisplacementCell), drawn
#     offscreen over the projection test's android.graphics stubs; pixel checks, the stock position rule, the texts in
#     every language. PNG_DIR: the review renders (English and Russian).
set -eu
T=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$T/../../../../.." && pwd)
M=$G/apps/core/lumen-menu
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/screens.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
mkdir -p "$OUT/c"
find "$M/test/projection/stubs" -name '*.java' | sed 's/.*/"&"/' > "$OUT/src.txt"
for f in "$M"/src/org/lumen/menu/*.java "$M"/src/org/lumen/menu/utils/*.java "$M/src/org/lumen/projector/panel/QpdTip.java" \
         "$M/src/org/lumen/projector/panel/HintPicture.java" "$M/src/org/lumen/projector/panel/CornerView.java" \
         "$M/src/org/lumen/projector/panel/ShiftRangeView.java" "$T/VectorXml.java" "$T/ScreensTest.java" \
         "$M/../lumen-testkit/src/org/lumen/testkit/Check.java" \
         "$M/../lumen-ui/src/org/lumen/ui/theme/Theme.java" "$M/../lumen-ui/src/org/lumen/ui/theme/TextStyle.java" "$M/../lumen-ui/src/org/lumen/ui/Grid.java" "$M/../lumen-ui/src/org/lumen/ui/Palette.java" \
         "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeColor.java" "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeDimen.java" "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeAlpha.java" \
         "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeWeight.java" "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeMs.java" "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeScale.java"; do
  printf '"%s"\n' "$f" >> "$OUT/src.txt"
done
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/c" @"$OUT/src.txt"
"$JAVA_HOME/bin/java" -Djava.awt.headless=true -Dtip.scale=1.5 -Dfont.inter="$M/../lumen-ui/assets/fonts/InterVariable.ttf" \
  -cp "$OUT/c" org.lumen.projector.panel.ScreensTest "$G" ${1:+"$1"}
