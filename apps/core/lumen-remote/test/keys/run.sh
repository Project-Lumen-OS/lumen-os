#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# "Remote buttons" host tests (apps/core/lumen-remote keys, README.md), no device:
#   sh apps/core/lumen-remote/test/keys/run.sh [PNG_DIR]        (JDK 17+, python3; builder-llm)
#  1. gen_catalog --check: KeyTable.java is the tables (vendors/<vendor>/remotes/keys.tsv, fixed_keys.tsv)
#  2. check_keys.py: key codes against the platform headers, the tables against the Lumen key layouts, the global
#     keys of every framework overlay, the texts of every locale, the wiring in each projector app
#  3. KeysTest: the module's keys package on host stubs (which keys, saved choices, the handler, the keyboard filter,
#     the screen, the screens drawn by the real KeyBindView in Russian and English with pixel checks); PNG_DIR keeps
#     the PNGs for review
# Not called from ../run.sh: its mutate.py copies only the module, these checks read the apps too (mutate.py here).
set -eu
T=$(cd "$(dirname "$0")" && pwd)
M=$(cd "$T/../.." && pwd)
G=$(cd "$M/../../.." && pwd)
JAVAC=${JAVA_HOME:+$JAVA_HOME/bin/}javac
JAVA=${JAVA_HOME:+$JAVA_HOME/bin/}java
OUT=$(mktemp -d "${TMPDIR:-/tmp}/keys.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
G=$(python3 -B "$G/tools/devices/menu_layers.py" --view "$G" "$OUT/menu_view")   # menu profiles as readers see them (devices/README.md)
python3 -B "$G/tools/remotes/gen_catalog.py" --check
# key code values as the platform headers have them (constants are inlined: the probe runs without the jar)
python3 -B - "$G" "$OUT/probe" <<'EOF'
import os, sys
sys.path.insert(0, os.path.join(sys.argv[1], "tools", "remotes"))
import gen_catalog
os.makedirs(sys.argv[2])
body = "".join('        System.out.println("%s " + android.view.KeyEvent.KEYCODE_%s);\n' % (k, k) for k in gen_catalog.KEYCODES)
open(os.path.join(sys.argv[2], "KeyCodesProbe.java"), "w").write(
    "public final class KeyCodesProbe {\n    public static void main(String[] a) {\n" + body + "    }\n}\n")
EOF
"$JAVAC" -nowarn -cp "$G/apps/sdk/framework-full-headers.jar" -d "$OUT/probe" "$OUT/probe/KeyCodesProbe.java"
"$JAVA" -cp "$OUT/probe" KeyCodesProbe > "$OUT/probe.txt"
python3 -B "$T/check_keys.py" "$G" "$OUT/probe.txt"
# R of the module's texts and drawables and the lumen-icons drawables (ids only; FakeContext reads the texts of a
# locale and the vector icons from res/)
python3 -B - "$M" "$OUT/r/org/lumen/projector" "$G/apps/core/lumen-icons" <<'EOF'
import os, re, sys
names = set()
d = os.path.join(sys.argv[1], "res", "values")
for f in os.listdir(d):
    names |= set(re.findall(r'<string name="([a-z0-9_]+)"', open(os.path.join(d, f), encoding="utf-8").read()))
os.makedirs(sys.argv[2])
lines = ["package org.lumen.projector;", "", "public final class R {", "    public static final class string {"]
lines += ["        public static final int %s = 0x7f01%04x;" % (n, i) for i, n in enumerate(sorted(names))]
lines += ["    }", "    public static final class xml {", "        public static final int lumen_remote_key_filter = 0x7f020000;", "    }"]
icons = sorted(f[:-4] for m in (sys.argv[1], sys.argv[3]) for f in os.listdir(os.path.join(m, "res", "drawable"))
               if f.endswith(".xml"))
lines += ["    public static final class drawable {"]
lines += ["        public static final int %s = 0x7f03%04x;" % (n, i) for i, n in enumerate(icons)]
lines += ["    }", "}", ""]
open(os.path.join(sys.argv[2], "R.java"), "w").write("\n".join(lines))
EOF
U="$G/apps/core/lumen-ui/src/org/lumen/ui"   # the theme (plain Java) and the palette
find "$T/stubs" "$OUT/r" "$M/src/org/lumen/remote/keys" "$T/org" "$U/Palette.java" "$U/Grid.java" "$U/theme/Theme.java" \
  "$U/theme/TextStyle.java" "$U/theme/ThemeColor.java" "$U/theme/ThemeDimen.java" "$U/theme/ThemeAlpha.java" \
  "$U/theme/ThemeWeight.java" "$U/theme/ThemeMs.java" "$U/theme/ThemeScale.java" \
  "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java" -name '*.java' | sed 's/.*/"&"/' > "$OUT/src.txt"
mkdir -p "$OUT/c"
"$JAVAC" -encoding UTF-8 -nowarn -proc:none -d "$OUT/c" @"$OUT/src.txt"
"$JAVA" -Djava.awt.headless=true -Dfont.inter="$G/apps/core/lumen-menu/assets/fonts/InterVariable.ttf" \
  -Dlumen.gsi="$G" -cp "$OUT/c" org.lumen.remote.keys.KeysTest "$M" "${1:-$OUT/png}"
echo "remote buttons: all green"
