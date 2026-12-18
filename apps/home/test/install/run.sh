#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Home while the Lumen OS installer writes its final install (2026-11-11): no key, the installer's locked
# screen comes back at once. sh test/install/run.sh (plain JDK, no R.java)
# InstallGuardTest: the rule and the hand-back gap. The python part pins the wiring: the gate is the first statement
# of HomeActivity.dispatchKeyEvent (returns true) and of onResume after super; the action and the package are the
# installer's exported entry (when that app is in the tree). Mutants: test/install/mutate.py.
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
AJ=${ANDROID_SDK:-$HOME/Library/Android/sdk}/platforms/android-34/android.jar
HJ=${HEADERS_JAR:-$ROOT/apps/sdk/framework-full-headers.jar}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -cp "$HJ:$AJ" -d "$OUT" \
  "$HERE/src/org/lumen/home/InstallGuard.java" "$HERE/test/install/InstallGuardTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT:$HJ:$AJ" org.lumen.home.InstallGuardTest
python3 - "$HERE" "$ROOT" <<'EOF'
import os, re, sys
import xml.etree.ElementTree as ET
app, root = sys.argv[1], sys.argv[2]
bad = 0
n = 0

def ok(cond, what):
    global bad, n
    n += 1
    if not cond:
        bad += 1
        print("FAIL home install wiring: " + what)

def body(text, head):
    i = text.find(head)
    if i < 0:
        return []
    j = text.index("{", i)
    depth, k = 0, j
    while True:
        c = text[k]
        depth += c == "{"
        depth -= c == "}"
        if depth == 0:
            break
        k += 1
    return [l.strip() for l in text[j + 1:k].split("\n") if l.strip() and not l.strip().startswith("//")]

ha = open(os.path.join(app, "src/org/lumen/home/HomeActivity.java"), encoding="utf-8").read()
dk = body(ha, "public boolean dispatchKeyEvent(KeyEvent e)")
ok(dk[:4] == ["if (InstallGuard.active()) {", "InstallGuard.handBack(this);", "return true;", "}"],
   "dispatchKeyEvent: the guard first, every key eaten while it writes: %s" % dk[:4])
rs = body(ha, "protected void onResume()")
ok(rs[:2] == ["super.onResume();", "if (InstallGuard.active()) InstallGuard.handBack(this);"],
   "onResume: the installer comes back before anything else (also in safe mode): %s" % rs[:2])
ig = open(os.path.join(app, "src/org/lumen/home/InstallGuard.java"), encoding="utf-8").read()
ok(body(ig, "public static boolean active()") == ["try {", 'return writing(k -> SystemProperties.get(k, ""));',
                                                  "} catch (Throwable t) {", "return false;", "}"], "active() reads the live properties")
hb = body(ig, "public static void handBack(Activity a)")
ok(hb[:4] == ["long now = SystemClock.uptimeMillis();", "if (!mayHandBack(now, sLastBack)) return;", "sLastBack = now;", "try {"]
   and "a.startActivity(installerIntent());" in hb, "handBack: one start of the installer per gap")
ok(body(ig, "static Intent installerIntent()") == ["return new Intent(ACTION_INSTALL).setPackage(INSTALLER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);"],
   "the intent: the installer's action, its package only, a new task")
def const(text, name):
    m = re.search(r'static final String %s = "([^"]*)";' % name, text)
    return m.group(1) if m else None
inst = os.path.join(root, "apps/live-installer")
if os.path.isdir(inst):
    A = "{http://schemas.android.com/apk/res/android}"
    man = ET.parse(os.path.join(inst, "AndroidManifest.xml")).getroot()
    ok(man.get("package") == const(ig, "INSTALLER"), "INSTALLER is the installer's package")
    entry = [a for a in man.iter("activity") if a.get(A + "name") == ".InstallActivity"]
    acts = [x.get(A + "name") for a in entry for f in a.iter("intent-filter") for x in f.iter("action")]
    ok(entry and entry[0].get(A + "exported") == "true" and const(ig, "ACTION_INSTALL") in acts,
       "ACTION_INSTALL is the exported InstallActivity's action (%s)" % acts)
    il = open(os.path.join(inst, "src/org/lumen/dsuinstall/InstallLock.java"), encoding="utf-8").read()
    ok(const(ig, "PROP_STATE") == const(il, "STATE_PROP") is not None, "state property equals the installer's")
    ok(const(ig, "WRITING") == const(il, "WRITING") is not None, "writing state equals the installer's")
    ok(const(ig, "PROP_RUNNING") == "ro.gsid.image_running" and '"1".equals(imageRunning) && WRITING.equals(state)' in il,
       "the trial property is the installer's")
else:
    print("home install wiring: no apps/live-installer in this tree, the cross-check with the installer is skipped")
print("home install wiring: %d checks, %d failed" % (n, bad))
sys.exit(1 if bad else 0)
EOF
echo "home install guard: ok"
