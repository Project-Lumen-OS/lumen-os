#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen game menu, design A (panel/GmModel is plain Java): sh test/gamemenu/run.sh
# GmModelTest covers the focus map, presets, stock mutex rules, console mapping, frame player timing, capability
# gating and timers, GmControllerTest the keys, redraws and the device picture; then the controller frames and the texts.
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
  "$HERE/src/org/lumen/projector/panel/GmModel.java" "$HERE/src/org/lumen/hdmiports/GameDevice.java" "$T/GmModelTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.panel.GmModelTest
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/layers" \
  "$HERE/src/org/lumen/projector/ui/LayerSet.java" "$T/LayerSetTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/layers" org.lumen.projector.ui.LayerSetTest
# GmController (keys, redraws, device picture) on host stubs of android.* and of its panel neighbours; R from res/
mkdir -p "$OUT/ctl/gen/org/lumen/projector" "$OUT/ctl/classes"
python3 - "$HERE/res" "$OUT/ctl/gen/org/lumen/projector/R.java" <<'EOF'
import glob, os, sys, xml.etree.ElementTree as ET
names = sorted({e.get('name') for f in glob.glob(os.path.join(sys.argv[1], 'values', '*.xml'))
                for e in ET.parse(f).getroot().iter('string')})
body = ''.join('        public static final int %s = %d;\n' % (n, 0x7f100000 + i) for i, n in enumerate(names))
open(sys.argv[2], 'w').write('package org.lumen.projector;\npublic final class R {\n    public static final class string {\n'
                             + body + '    }\n}\n')
EOF
find "$T/stubs" -name '*.java' | sed 's/.*/"&"/' > "$OUT/ctl/stubs.txt"   # paths with spaces
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/ctl/classes" @"$OUT/ctl/stubs.txt" \
  "$OUT/ctl/gen/org/lumen/projector/R.java" \
  "$HERE/src/org/lumen/projector/panel/GmModel.java" "$HERE/src/org/lumen/projector/panel/GmController.java" "$HERE/src/org/lumen/hdmiports/GameDevice.java" \
  "$T/GmControllerTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/ctl/classes" org.lumen.projector.panel.GmControllerTest
bad=0
fail() { echo "FAIL $1"; bad=1; }
# every frame of every theme: 30 turn + 24 sway, a static WebP (VP8X with alpha, no animation) of 600 x 360, and
# decoded (Pillow, when installed) with a visible controller in it; the same check runs on a built APK (apk_frames.py)
python3 "$T/apk_frames.py" --assets "$HERE/assets/gamemenu" || fail "controller frames"
if [ -n "${GM_APK:-}" ]; then python3 "$T/apk_frames.py" --assets "$HERE/assets/gamemenu" --apk "$GM_APK" || fail "frames in $GM_APK"; fi
# ---- strings: 17 locales + base, same keys, plain words (no em or en dash, no semicolon), same placeholders
python3 - "$HERE/res" <<'EOF' || bad=1
import os, re, sys, xml.etree.ElementTree as ET
res = sys.argv[1]
for d in (os.path.abspath(res), os.getcwd()):         # the tree of res, else the tree the test runs in
    while d != os.path.dirname(d) and not os.path.isfile(os.path.join(d, "tools/i18n/res_strings.py")):
        d = os.path.dirname(d)
    if os.path.isfile(os.path.join(d, "tools/i18n/res_strings.py")):
        break
sys.path.insert(0, os.path.join(d, "tools/i18n"))
import res_strings  # strings files as the APK resolves them (aliases of lumen-common-strings)
def load(p, all_=False):
    return {e.get('name'): ''.join(e.itertext()) for e in ET.fromstring(res_strings.text(p)).iter('string')
            if all_ or e.get('translatable') != 'false'}
base = load(os.path.join(res, 'values/lumen_strings_gm.xml'))
dirs = sorted(d for d in os.listdir(res) if d.startswith('values-') and os.path.isdir(os.path.join(res, d))
              and os.path.exists(os.path.join(res, d, 'strings.xml')))
bad = 0
if len(dirs) != 17:
    print('FAIL strings: %d locale dirs (want 17): %s' % (len(dirs), dirs)); bad = 1
for d in ['values'] + dirs:
    p = os.path.join(res, d, 'lumen_strings_gm.xml')
    if not os.path.exists(p):
        print('FAIL strings: no %s' % p); bad = 1; continue
    s = load(p, d == 'values')
    if d != 'values' and set(s) != set(base):
        print('FAIL strings: %s keys differ: %s' % (d, sorted(set(s) ^ set(base)))); bad = 1
    for k, v in s.items():
        if re.search('[\u2013\u2014;]', v) or ' - ' in v:
            print('FAIL strings: %s %s has a dash or a semicolon: %r' % (d, k, v)); bad = 1
        if k in base and sorted(re.findall(r'%\d\$[sd]', v)) != sorted(re.findall(r'%\d\$[sd]', base[k])):
            print('FAIL strings: %s %s placeholders differ' % (d, k)); bad = 1
        if not v.strip():
            print('FAIL strings: %s %s empty' % (d, k)); bad = 1
sys.exit(bad)
EOF

# the real-time controller (test/gm3d: reader, framing, motion, the model/strip gate; GM_APK: its assets in the APK)
sh "$T/../gm3d/run.sh" || fail "gm3d"
[ $bad = 0 ] && echo "game menu: ok"
exit $bad
