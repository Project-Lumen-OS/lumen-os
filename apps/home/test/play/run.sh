#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Home and Google Play without a Google account (PlayGate): Play's TV build crashes then on a projector that is
# not Play Protect certified ("GMS compliance not supported on this form factor"), so Home opens the Google sign-in
# first. sh test/play/run.sh (plain JDK, no R.java)
# PlayGateTest: the rule. The python part: the permission in the manifest and in both privapp lists of the tree.
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
AJ=${ANDROID_SDK:-$HOME/Library/Android/sdk}/platforms/android-34/android.jar
HJ=${HEADERS_JAR:-$ROOT/apps/sdk/framework-full-headers.jar}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -cp "$HJ:$AJ" -d "$OUT" \
  "$HERE/src/org/lumen/home/PlayGate.java" "$HERE/test/play/PlayGateTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT:$HJ:$AJ" org.lumen.home.PlayGateTest
python3 - "$HERE" "$ROOT" <<'EOF'
import os, sys
import xml.etree.ElementTree as ET
app, root = sys.argv[1], sys.argv[2]
bad = 0
n = 0

def ok(cond, what):
    global bad, n
    n += 1
    if not cond:
        bad += 1
        print("FAIL home play permission: " + what)

A = "{http://schemas.android.com/apk/res/android}"
man = ET.parse(os.path.join(app, "AndroidManifest.xml")).getroot()
perm = "android.permission.GET_ACCOUNTS_PRIVILEGED"
ok(perm in [u.get(A + "name") for u in man.findall("uses-permission")], "the manifest asks for " + perm)
lists = [os.path.join(app, "image/privapp-permissions-z9xhome.xml"), os.path.join(root, "platform/image/etc/privapp-permissions-home.xml")]
for f in lists:
    if not os.path.isfile(f):
        print("home play permission: no %s in this tree, skipped" % os.path.relpath(f, root))
        continue
    pp = [e for e in ET.parse(f).getroot().findall("privapp-permissions") if e.get("package") == "org.lumen.home"]
    ok(pp and perm in [p.get("name") for p in pp[0].findall("permission")], "%s lists %s" % (os.path.relpath(f, root), perm))
if all(os.path.isfile(f) for f in lists):
    ok(open(lists[0], "rb").read() == open(lists[1], "rb").read(), "the image copy in platform/image/etc equals apps/home/image")
print("home play permission: %d checks, %d failed" % (n, bad))
sys.exit(1 if bad else 0)
EOF
echo "home play gate: ok"
