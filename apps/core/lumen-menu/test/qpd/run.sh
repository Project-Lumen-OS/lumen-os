#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Quick panel layout D logic (panel/QpdLayout is plain Java) and the frames of every animated icon: sh test/qpd/run.sh
set -eu
T=$(cd "$(dirname "$0")" && pwd)                 # this suite (apps/core/lumen-menu/test/<suite>)
G=$(cd "$T/../../../../.." && pwd)                 # the source tree
# the suite runs against the ASSEMBLED app: lumen-menu + the device app (default the Z9X)
TREE=$(mktemp -d "${TMPDIR:-/tmp}/lumen_menu_tree.XXXXXX")
sh "$G/tools/apps/app" --root "$G" tree "${MENU_DEVICE:-g0082}" "${MENU_APP:-LumenProjector}" "$TREE/app" || { echo "FAIL: the app does not assemble"; rm -rf "$TREE"; exit 1; }
HERE=$TREE/app
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT" "$TREE"' EXIT
sh "$G/tools/apps/app" --root "$G" menu-view "$OUT/menu_view"; G=$OUT/menu_view   # the tree with the finished menu of each model
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/panel/QpdLayout.java" "$HERE/src/org/lumen/ui/Palette.java" "$T/QpdLayoutTest.java" \
  "$HERE/src/org/lumen/ui/theme/Theme.java" "$HERE/src/org/lumen/ui/theme/TextStyle.java" "$HERE/src/org/lumen/ui/Grid.java" \
  "$HERE"/src/org/lumen/ui/theme/Theme[A-Z]*.java "$HERE"/src/org/lumen/menu/quick/*.java "$HERE"/src/org/lumen/menu/*.java \
  "$HERE"/src/org/lumen/menu/utils/*.java
# the light range of every profile (min, max, Boost level or -1): the slider spans exactly that range
RANGES=$(python3 - "$G/devices" <<'EOF'
import glob, json, os, sys
out = []
for p in sorted(glob.glob(os.path.join(sys.argv[1], "*", "menu.json"))):
    f = json.load(open(p))["features"]
    if "lamp" in f:
        out.append("%s:%d:%d:%d" % (os.path.basename(os.path.dirname(p)), f["lamp"]["min"], f["lamp"]["max"],
                                    f.get("boost", {}).get("level", -1)))
print(",".join(out))
EOF
)
"$JAVA_HOME/bin/java" -Dlamp.ranges="$RANGES" -cp "$OUT" org.lumen.projector.panel.QpdLayoutTest
# All settings pages of every profile as list models: greyed rows at the end come into view, headers never alone
FP=$(mktemp -d)
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$FP" "$HERE/src/org/lumen/projector/panel/QpdLayout.java" \
  "$HERE"/src/org/lumen/menu/*.java "$HERE"/src/org/lumen/menu/utils/*.java "$HERE"/src/org/lumen/menu/quick/*.java "$T/FullPageTest.java"
"$JAVA_HOME/bin/java" -cp "$FP" org.lumen.projector.panel.FullPageTest "$G" || { rm -rf "$FP"; exit 1; }
rm -rf "$FP"
# every animated icon stays inside its own box at every frame (the 3D icon's screens were cut while the tile took the focus)
python3 -B "$T/icon_bounds.py" "$HERE/res"
