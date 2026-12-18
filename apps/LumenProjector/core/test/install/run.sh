#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS installer, final install (2026-11-11): while it writes, KeyReceiver ignores every global key (quick
# panel, game menu, source chooser, assistant, screensaver, app keys, power), so nothing opens over the installer's
# locked screen. sh test/install/run.sh
# InstallGuardTest: the rule (a trial and the state "installing", nothing else). The python part pins the wiring:
# the gate in KeyReceiver.handle right after the motor stop and before the power key, its only exit the
# eye-protection mask (the family's eyeKey), its return; the property names and the state equal the installer's own (InstallLock) when
# that app is in the tree (the one KeyReceiver of every gmpf family); the HB recipe leaves out only its host test (feature install-test). Mutants: test/install/mutate.py.
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
HJ=${HEADERS_JAR:-$ROOT/apps/sdk/framework-full-headers.jar}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
SRC="$HERE/src/org/lumen/projector"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -cp "$HJ" -d "$OUT" \
  "$SRC/sys/InstallGuard.java" "$HERE/test/install/InstallGuardTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT:$HJ" org.lumen.projector.sys.InstallGuardTest
python3 - "$HERE" "$ROOT" <<'EOF'
import os, re, sys
app, root = sys.argv[1], sys.argv[2]
src = os.path.join(app, "src/org/lumen/projector")
bad = 0
n = 0

def ok(cond, what):
    global bad, n
    n += 1
    if not cond:
        bad += 1
        print("FAIL install wiring: " + what)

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

kr = open(os.path.join(src, "KeyReceiver.java"), encoding="utf-8").read()
h = body(kr, "private static void handle(Context ctx, Intent intent)")
gate = "if (Family.installing()) {"
stop = "Family.motorStop(ctx);                                   // posts; sends 2 only if moving"
power = "if (Family.powerKey(ctx, intent, ev)) return;"
ok(h.count(gate) == 1, "KeyReceiver.handle checks the install once")
if gate in h and stop in h and power in h:
    g = h.index(gate)
    ok(h.index(stop) < g, "the motor stop still runs first (a moving lens always stops)")
    ok(g < h.index(power), "the gate comes before the power key (no sleep, no power menu while it writes)")
    ok(h[g + 1:g + 4] == ['if (!Family.eyeKey(ev) && firstDown) Log.i(TAG, "installing Lumen OS: key " + code + " ignored");',
                          "return;", "}"], "the gate: only the eye-protection mask may take the key, then return: %s" % h[g + 1:g + 4])
    later = h[g + 4:]
    for call in ("Family.eyeKey(ev)", "AkOverlay.isActive()", "Ui.wakeFromDream(ctx)", "handleGear(ctx, intent, ev)",
                 'org.lumen.source.SourceKey.press(ctx, "key")', "QuickPanel.show(ctx, MenuRequest.key(QuickPanel.SECTION_PROJECTION))", "AppSlots.launch(ctx, i + 1)",
                 "handleMic(ctx, intent, ev)", "startAmbient(ctx)", "Family.openManualFocus(ctx)", "requestAutofocus(ctx)",
                 "KeyBind.onGlobalKey(ctx, ev, isSetupComplete(ctx))"):
        ok(any(call in l for l in later), "every key action stays behind the gate: %s" % call)
    ok(not any(call in l for l in h[:g] for call in ("PowerUi.", "QuickPanel.", "GameMenu.", "SourceKey.", "AppSlots.", "KeyBind.",
                                                       "Assistant.", "HomeSearch.", "ManualFocusWindow.", "openManualFocus(", "startAmbient(")),
       "no key action before the gate")
else:
    ok(False, "KeyReceiver.handle: gate %s, motor stop %s, power %s" % (gate in h, stop in h, power in h))
users = []
for d, _, files in os.walk(src):
    for f in files:
        if f.endswith(".java") and f != "InstallGuard.java" and "InstallGuard." in open(os.path.join(d, f), encoding="utf-8").read():
            users.append(os.path.relpath(os.path.join(d, f), src))
# the gate is the gmpf families' installing() (the Play 6 installs from a PC only and answers false)
fams = [open(os.path.join(root, "vendors/xgimi/hal", f, "src/org/lumen/projector/Family.java"),
             encoding="utf-8").read() for f in ("hidl-gmpf", "aidl-gmpf")]
ok(users == [] and all("return org.lumen.projector.sys.InstallGuard.active();" in f for f in fams),
   "only the gmpf families' installing(), KeyReceiver's gate, use the guard: %s" % users)
# KeyReceiver reaches the eye mask and the manual focus screen through its family (ONE_PROJECTOR step 5): the gmpf
# families answer with the mask's own key rule and the Focus key's screen
ok(all(body(f, "static boolean eyeKey(android.view.KeyEvent ev)") == ["return org.lumen.projector.eye.EyeGuard.onGlobalKey(ev);"]
       for f in fams), "the gmpf families' eyeKey() is the eye-protection mask's key rule (EyeGuard.onGlobalKey)")
ok(all(body(f, "static void openManualFocus(Context ctx)") == ["ManualFocusWindow.open(ctx);"] for f in fams),
   "the gmpf families' openManualFocus() opens the manual focus screen")
ig = open(os.path.join(src, "sys/InstallGuard.java"), encoding="utf-8").read()
ok(body(ig, "public static boolean active()") == ["try {", 'return writing(k -> SystemProperties.get(k, ""));',
                                                  "} catch (Throwable t) {", "return false;", "}"], "active() reads the live properties")
# the installer's own rule (private app; absent from a public tree)
lock = os.path.join(root, "apps/live-installer/src/org/lumen/dsuinstall/InstallLock.java")
if os.path.isfile(lock):
    il = open(lock, encoding="utf-8").read()
    def const(text, name):
        m = re.search(r'static final String %s = "([^"]*)";' % name, text)
        return m.group(1) if m else None
    ok(const(ig, "PROP_STATE") == const(il, "STATE_PROP") is not None, "state property equals the installer's (InstallLock.STATE_PROP)")
    ok(const(ig, "WRITING") == const(il, "WRITING") is not None, "writing state equals the installer's (InstallLock.WRITING)")
    ok(const(ig, "PROP_RUNNING") is not None and '"1".equals(imageRunning) && WRITING.equals(state)' in il
       and 'static boolean writing(String imageRunning, String state)' in il and const(ig, "PROP_RUNNING") == "ro.gsid.image_running",
       "the trial property is the installer's (ro.gsid.image_running = 1)")
else:
    print("install wiring: no apps/live-installer in this tree, the cross-check with the installer is skipped")
hb = open(os.path.join(root, "vendors/xgimi/lines/hb/app/LumenProjector.layers"), encoding="utf-8").read().split("\n")
feat = [l.split("#", 1)[0].split() for l in open(os.path.join(root, "apps/LumenProjector/core.features"), encoding="utf-8")]
names = [w[0] for w in feat if "test/install/" in w[1:]]
ok(len(names) == 1 and not any(l.split()[:1] == ["feature"] and names[0] in l.split() for l in hb),
   "HB recipe: the install host test stays out of the HB tree (its core feature %s is not named)" % names)
print("install wiring: %d checks, %d failed" % (n, bad))
sys.exit(1 if bad else 0)
EOF
echo "install guard: ok"
