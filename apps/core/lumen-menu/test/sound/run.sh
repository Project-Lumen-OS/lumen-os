#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Sound page state and audio port rules (a test Z9X trial 2026-11-11): sh test/sound/run.sh
# SoundStateTest: the Sound enhancement row shows the STORED process as stock does (DTS stays DTS before the output
# path is reported, so Harman Kardon is always a way out), hints and the equalizer agree with it; AudioPortRules:
# probes with back-off, never the framework's 100 ms loop, the trial notice condition.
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
SRC="$HERE/src/org/lumen/projector"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$SRC/panel/SoundState.java" "$SRC/audio/AudioPortRules.java" \
  "$SRC/audio/EqWrite.java" "$SRC/audio/WakeReapply.java" "$SRC/hal/AudioPath.java" "$SRC/panel/RepaintGate.java" \
  "$T/AudioPortRulesProbe.java" "$T/EqWriteProbe.java" "$T/WakeReapplyProbe.java" "$T/SoundStateTest.java" "$T/RepaintGateTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.panel.SoundStateTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.panel.RepaintGateTest
bad=0
python3 - "$HERE/res" <<'EOF' || bad=1
import os, re, sys, xml.etree.ElementTree as ET
res = sys.argv[1]; bad = 0
dirs = sorted(d for d in os.listdir(res) if d.startswith('values-') and os.path.exists(os.path.join(res, d, 'strings.xml')))
for d in ['values'] + dirs:
    p = os.path.join(res, d, 'strings_trial.xml')
    if not os.path.exists(p):
        print('FAIL strings: no %s' % p); bad = 1; continue
    s = {e.get('name'): ''.join(e.itertext()) for e in ET.parse(p).getroot().iter('string')}
    if set(s) != {'trial_no_sound_title', 'trial_no_sound_text'}:
        print('FAIL strings: %s keys %s' % (d, sorted(s))); bad = 1
    for k, v in s.items():
        if not v.strip() or re.search('[\u2013\u2014;]', v) or ' - ' in v:
            print('FAIL strings: %s %s %r' % (d, k, v)); bad = 1
        if k == 'trial_no_sound_text' and 'Lumen OS' not in v:
            print('FAIL strings: %s does not name Lumen OS' % d); bad = 1
print('trial strings: %d dirs' % (len(dirs) + 1)) if not bad else None
sys.exit(bad)
EOF
[ $bad = 0 ] && echo "sound: ok"
exit $bad
