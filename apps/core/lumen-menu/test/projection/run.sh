#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The Projection hint picture (owner tester photo 2026-11-13: always the rear picture and text, whatever was chosen):
#   sh apps/core/lumen-menu/test/projection/run.sh [PNG_DIR]
#  1. ProjectionTipTest: the REAL QpdTip drawn offscreen (host stubs of android.graphics / android.text over Java2D):
#     each setup (table / ceiling / auto x front / rear) draws its picture and caption in every language, a changed
#     read-back redraws it, the same one does not, unknown hides it, the All settings copy follows. PNG_DIR: the review
#     renders (one per setup and a sheet).
#  2. AdjustStripTest: the strip of the picture adjustment, drawn the same way.
set -eu
T=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$T/../../../../.." && pwd)
M=$G/apps/core/lumen-menu
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/projection_tip.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
sh "$G/tools/apps/app" --root "$G" menu-view "$OUT/menu_view"; G=$OUT/menu_view   # the tree with the finished menu of each model
mkdir -p "$OUT/c"
find "$T/stubs" -name '*.java' | sed 's/.*/"&"/' > "$OUT/src.txt"   # paths with spaces
for f in "$M"/src/org/lumen/menu/*.java "$M"/src/org/lumen/menu/utils/*.java "$M/src/org/lumen/projector/panel/QpdTip.java" \
         "$M/src/org/lumen/projector/panel/HintPicture.java" "$T/ProjectionTipTest.java" \
         "$M/src/org/lumen/projector/panel/AdjustStrip.java" "$T/AdjustStripTest.java" \
         "$M/../lumen-ui/src/org/lumen/ui/theme/Theme.java" "$M/../lumen-ui/src/org/lumen/ui/theme/TextStyle.java" "$M/../lumen-ui/src/org/lumen/ui/Grid.java" "$M/../lumen-ui/src/org/lumen/ui/Palette.java" \
         "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeColor.java" "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeDimen.java" "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeAlpha.java" \
         "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeWeight.java" "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeMs.java" "$M/../lumen-ui/src/org/lumen/ui/theme/ThemeScale.java"; do
  printf '"%s"\n' "$f" >> "$OUT/src.txt"
done
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/c" @"$OUT/src.txt"
bad=0
"$JAVA_HOME/bin/java" -Djava.awt.headless=true -Dtip.scale=1.5 -Dfont.inter="$M/../lumen-ui/assets/fonts/InterVariable.ttf" \
  -cp "$OUT/c" org.lumen.projector.panel.ProjectionTipTest "$G" ${1:+"$1"} || bad=1
# the stock picture adjustment (4PDA: OK on a picture setting hides the menu, a three row strip at the bottom centre)
"$JAVA_HOME/bin/java" -Djava.awt.headless=true -Dtip.scale=1.5 -Dfont.inter="$M/../lumen-ui/assets/fonts/InterVariable.ttf" \
  -cp "$OUT/c" org.lumen.projector.panel.AdjustStripTest ${1:+"$1/adjust"} || bad=1
[ "$bad" = 0 ] && echo "projection tip: all green" || { echo "projection tip: RED"; exit 1; }
