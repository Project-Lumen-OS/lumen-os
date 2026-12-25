#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-wallcolor host tests: sh apps/core/lumen-wallcolor/test/run.sh
#  1. WallColorTest: the vendor's 11001 messages, the stock flow and its HAL order, the pattern geometry and timing,
#     every model file (devices/*/wallcolor.conf: card text variant, pattern type);
#  2. every message has a text and every text key is in all 18 locale files of the module;
#  3. the module never names a vendor call: the HAL is the app's (WallColorHal), the codes live in hal/codes.tsv;
#  4. no model sends a factory calibration call (startAutoColorCalibration, its check, its data) anywhere in the apps;
#  5. the log: every vendor call, answer, message and what the user is shown is logged under LumenWallColor, both
#     projector parts log every vendor answer, and a problem report keeps the tag (log keeper IMP, org.lumen apps).
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
. "$G/tools/devices/descriptor.sh"   # the descriptors: a file, else its table in the folder's TOML
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_wallcolor.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
bad=0
S=$HERE/src/org/lumen/wallcolor
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$S/WallColorStep.java" "$S/WallColorHal.java" \
  "$S/WallColorEvent.java" "$S/WallColorMessage.java" "$S/WallColorView.java" "$S/WallColorFlow.java" \
  "$S/WallColorPattern.java" "$S/WallColorModel.java" "$S/WallColorLog.java" "$HERE/test/WallColorTest.java"
# each model's wall colour data as the app gets it (its text: devices/<c>/wallcolor.conf, its table in model.toml)
for c in g0082 g0130 g0111 g0100 g0155 h0061 h0062 h0063; do desc_text "$G/devices/$c/wallcolor.conf" > "$OUT/$c.wallcolor.conf"; done
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.wallcolor.WallColorTest \
  "$OUT/g0082.wallcolor.conf" false 3 "$OUT/g0130.wallcolor.conf" false 3 \
  "$OUT/g0111.wallcolor.conf" true 3 "$OUT/g0100.wallcolor.conf" true 3 \
  "$OUT/g0155.wallcolor.conf" true 5 "$OUT/h0061.wallcolor.conf" true 3 \
  "$OUT/h0062.wallcolor.conf" true 3 \
  "$OUT/h0063.wallcolor.conf" true 3 || bad=1
python3 - "$HERE" <<'PY' || bad=1
import os, re, sys
here = sys.argv[1]
win = open(os.path.join(here, "src/org/lumen/wallcolor/WallColorWindows.java")).read()
msg = open(os.path.join(here, "src/org/lumen/wallcolor/WallColorMessage.java")).read()
names = re.findall(r"^    ([A-Z_0-9]+)\(-?\d+\)", msg, re.M)
ok = True
for n in names:
    if n != "OUT_OF_RANGE" and ("case %s:" % n) not in win:
        print("FAIL message %s has no text" % n); ok = False
used = set(re.findall(r"R\.string\.(lumen_wallcolor_[a-z0-9_]+)", win))
base = set(re.findall(r'name="(lumen_wallcolor_[a-z0-9_]+)"', open(os.path.join(here, "res/values/lumen_strings_wallcolor.xml")).read()))
for u in sorted(used - base): print("FAIL string %s missing" % u); ok = False
dirs = sorted(d for d in os.listdir(os.path.join(here, "res")) if d.startswith("values-"))
if len(dirs) != 17: print("FAIL %d locales, want 17" % len(dirs)); ok = False
for d in dirs:
    p = os.path.join(here, "res", d, "lumen_strings_wallcolor.xml")
    have = set(re.findall(r'name="(lumen_wallcolor_[a-z0-9_]+)"', open(p).read())) if os.path.exists(p) else set()
    if have != base: print("FAIL %s: %s" % (d, sorted(base ^ have))); ok = False
    if re.search(r"[;\u2013\u2014]", open(p).read()): print("FAIL %s: semicolon or dash" % d); ok = False
print(("ok  " if ok else "FAIL") + " texts: %d messages, %d strings, %d locales" % (len(names), len(base), len(dirs)))
sys.exit(0 if ok else 1)
PY
[ $bad = 0 ] && echo "PASS lumen-wallcolor" || echo "FAIL lumen-wallcolor"
exit $bad
