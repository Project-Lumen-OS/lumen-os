#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lock_tests.sh: the lock of the final install (2026-11-11, InstallLock): from the confirmed Install until the
# install ends or stops, the remote cannot leave or close the installer by accident.
#   sh apps/live-installer/test/lock_tests.sh
# 1. LockTests (plain JDK; android.jar only for KeyEvent's constants): the writing rule, the key rule of the locked
#    screens, the heartbeat watch, the heartbeat.
# 2. Wiring (static, anchored on whole statements): WriteActivity is locked by the system (manifest), InstallActivity
#    hands the install to it, eats the keys on the locked screens, gives them back on the error screen, ends a silent
#    root side; RootMain beats during install / dry. Mutants: test/lock_mutate.py.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
APP=$(cd "$HERE/.." && pwd)
JH=${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || /usr/libexec/java_home -v 21 2>/dev/null || true)}
[ -n "$JH" ] && [ -x "$JH/bin/javac" ] || { echo "no JDK 17/21"; exit 1; }
AJ=${ANDROID_SDK:-$HOME/Library/Android/sdk}/platforms/android-34/android.jar
[ -f "$AJ" ] || { echo "no $AJ"; exit 1; }
W=$(mktemp -d "${TMPDIR:-/tmp}/dsu_lock.XXXXXX") || exit 1
trap 'rm -rf "$W"' EXIT
RC=0

"$JH/bin/javac" -Xlint:all,-serial -Werror -cp "$AJ" -d "$W" \
  "$APP/src/org/lumen/dsuinstall/InstallLock.java" "$HERE/LockTests.java" || { echo "FAIL javac"; exit 1; }
"$JH/bin/java" -cp "$W" org.lumen.dsuinstall.LockTests || RC=1

python3 - "$APP" <<'EOF' || RC=1
import re, sys, xml.etree.ElementTree as ET
app = sys.argv[1]
src = app + "/src/org/lumen/dsuinstall/"
A = "{http://schemas.android.com/apk/res/android}"
bad = 0
n = 0

def ok(cond, what):
    global bad, n
    n += 1
    if not cond:
        bad += 1
        print("FAIL wiring: " + what)

def read(p):
    return open(p, encoding="utf-8").read()

def body(text, head):
    """The statements of the method whose declaration line contains head (brace matched), one per stripped line."""
    i = text.find(head)
    if i < 0:
        return None
    j = text.index("{", i)
    depth, k = 0, j
    while True:
        c = text[k]
        if c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
            if depth == 0:
                break
        k += 1
    return [l.strip() for l in text[j + 1:k].split("\n") if l.strip() and not l.strip().startswith("//")]

# ---- manifest: only WriteActivity is locked, by the system, in a task of its own
m = ET.parse(app + "/AndroidManifest.xml").getroot()
acts = {a.get(A + "name"): a for a in m.iter("activity")}
w = acts.get(".WriteActivity")
ok(w is not None, "manifest has .WriteActivity")
if w is not None:
    ok(w.get(A + "lockTaskMode") == "always", "WriteActivity lockTaskMode=always (locked by the system as it starts)")
    ok(w.get(A + "exported") == "false", "WriteActivity not exported")
    ok(w.get(A + "launchMode") == "singleTask", "WriteActivity singleTask")
    aff = w.get(A + "taskAffinity") or ""
    ok(aff not in ("", m.get("package")), "WriteActivity has its own task (taskAffinity %r)" % aff)
    ok(w.get(A + "excludeFromRecents") == "true", "WriteActivity not in the recent apps")
    ok(w.find("intent-filter") is None, "WriteActivity has no intent filter")
others = [k for k, a in acts.items() if k != ".WriteActivity" and a.get(A + "lockTaskMode")]
ok(not others, "no other activity sets lockTaskMode (the screens before Install stay leavable): %s" % others)
ok(not [a for a in m.iter("activity-alias") if a.get(A + "targetActivity") == ".WriteActivity"], "no launcher alias of WriteActivity")

# ---- InstallActivity
ia = read(src + "InstallActivity.java")
ok("getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);" in body(ia, "protected void onCreate(") or [],
   "onCreate keeps the screen on")
f = body(ia, "void first()") or []
ok("else if (InstallLock.WRITING.equals(st) || InstallLock.DONE.equals(st)) toWriteScreen();" in f,
   "first(): a running or finished install opens the locked screen")
ok(not [l for l in f if "showProgress()" in l or "showDone()" in l], "first(): no unlocked progress / success screen")
si = body(ia, "void startInstall()") or []
ok(si == ['SystemProperties.set(Engine.FW_CONSENT, FwConsent.request(planId, fwAllowedFor));',
          'SystemProperties.set(Engine.STATS_CHOICE, statsOn ? "1" : "0");',
          'SystemProperties.set(P + "confirm", planId);', 'SystemProperties.set(P + "state", InstallLock.WRITING);',
          'SystemProperties.set(P + "request", "install");', "toWriteScreen();"],
   "startInstall(): the consent to the copy, the statistics choice for the installed system (lumen-privacy Choice), "
   "confirm, writing state, request, then the locked screen: %s" % si)
# the XGIMI files dialog (live G0130 2026-11-18: it was skipped and the install stopped): asked unless the check said 0,
# Allow names the plan shown, Not now has the focus, every Install press starts without an allowance
cf = body(ia, "void confirm()") or []
ok(cf[:3] == ['fwAllowedFor = "";', 'SystemProperties.set(Engine.FW_CONSENT, "");',
              'if (!FwConsent.ask(SystemProperties.get(Engine.FW_PLAN, ""))) { confirmErase(); return; }']
   and "fwAllowedFor = shown;" in cf and "final String shown = planId;" in cf
   and "d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();   // Not now has the focus" in cf,
   "confirm(): the XGIMI files dialog unless nothing is copied, Allow names the plan shown, Not now focused: %s" % cf)
tw = body(ia, "void toWriteScreen()") or []
ok(tw[:4] == ["try {", "startActivity(new Intent(this, WriteActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));",
              "finish();", "} catch (RuntimeException e) {"], "toWriteScreen(): WriteActivity in a new task, this screen closes")
dk = body(ia, "public boolean dispatchKeyEvent(KeyEvent e)") or []
ok(dk[:1] == ["if (InstallLock.eats(screen, e.getKeyCode())) {"] and "return true;" in dk[1:4]
   and dk[-1] == "return super.dispatchKeyEvent(e);", "dispatchKeyEvent(): the lock's key rule first, eaten keys return true")
bp = body(ia, "public void onBackPressed()") or []
ok(bp == ["if (InstallLock.lockedScreen(screen)) return;   // also a Back that does not come from a key", "super.onBackPressed();"],
   "onBackPressed(): no Back on a locked screen")
kd = body(ia, "public boolean onKeyDown(int code, KeyEvent e)") or []
ok(not [l for l in kd if '"progress"' in l or '"done"' in l], "onKeyDown(): no second key rule for the locked screens")
sf = body(ia, "void showFailed(boolean safe)") or []
ok(sf[:2] == ["unlock();", 'reset("failed");'], "showFailed(): the error screen ends the lock first")
ul = body(ia, "void unlock()") or []
ok(ul[:2] == ["try {", "stopLockTask();"], "unlock(): stopLockTask")
sp = body(ia, "void showProgress()") or []
ok(sp[:1] == ["reset(InstallLock.SCREEN_PROGRESS);"], "showProgress(): the progress screen id of the lock")
ok("final InstallLock.Watch watch = new InstallLock.Watch();" in sp, "showProgress(): one heartbeat watch per screen")
k = sp.index('if (watch.stale(SystemProperties.get(InstallLock.BEAT_PROP, ""), SystemClock.uptimeMillis())) {') if \
    'if (watch.stale(SystemProperties.get(InstallLock.BEAT_PROP, ""), SystemClock.uptimeMillis())) {' in sp else -1
ok(k > 0 and sp[k + 2:k + 7] == ['SystemProperties.set(P + "msg", InstallLock.STALE_MSG);', 'SystemProperties.set(P + "fail", "stale");',
                                 'SystemProperties.set(InstallLock.STATE_PROP, "failed");', "showFailed(false);", "return false;"],
   "showProgress(): a silent root side ends the writing state and shows the error (keys back)")
d = sp.index('if (InstallLock.DONE.equals(st)) { showDone(); return false; }') if \
    'if (InstallLock.DONE.equals(st)) { showDone(); return false; }' in sp else -1
ok(0 < d < k, "showProgress(): the root side's own end is read before the heartbeat")
sd = body(ia, "void showDone()") or []
ok(sd[:1] == ["reset(InstallLock.SCREEN_DONE);"], "showDone(): the success screen id of the lock")
ok(not [l for l in sd if "unlock()" in l or "finish()" in l], "showDone(): the success screen keeps the lock")

# ---- WriteActivity: shows only an install, never a locked screen without one; the key rule is inherited
wa = read(src + "WriteActivity.java")
ok("public final class WriteActivity extends InstallActivity {" in wa, "WriteActivity extends InstallActivity")
wf = body(wa, "void first()") or []
ok(wf[:4] == ['String st = SystemProperties.get(P + "state", "");', "if (InstallLock.WRITING.equals(st)) showProgress();",
              "else if (InstallLock.DONE.equals(st)) showDone();",
              'else if (st.startsWith("failed") || "blocked".equals(st)) showFailed("failed_stock_safe".equals(st) || "blocked".equals(st));'],
   "WriteActivity.first(): progress, success, error")
ok(wf[4:] == ["else {", "unlock();", "finish();", "}"], "WriteActivity.first(): nothing to show = unlock and close")
ok("dispatchKeyEvent" not in wa and "onBackPressed" not in wa and "onKeyDown" not in wa, "WriteActivity keeps InstallActivity's key rule")
ok("toWriteScreen();" not in wa, "WriteActivity never starts itself")

# ---- RootMain: the heartbeat of install / dry, the writing state literal
rm = read(src + "RootMain.java")
mn = body(rm, "public static void main(String[] args)") or []
beat = 'if ("install".equals(cmd) || "dry".equals(cmd)) InstallLock.beat(v -> d.setProp(InstallLock.BEAT_PROP, v), InstallLock.BEAT_MS);'
ex = "System.exit(run(d, cmd, id, fw, System.out));"
ok(beat in mn and ex in mn and mn.index(beat) < mn.index(ex), "RootMain.main beats during install / dry")
ok('d.setProp("sys.lumen.dsu.state", "installing");' in rm, "RootMain sets the writing state InstallLock.WRITING")
ok('end(d, report, rep, real ? "done" : "dry_done");' in rm and 'd.setProp("sys.lumen.dsu.state", state);' in rm,
   "RootMain ends with InstallLock.DONE (after the report, x50-1338-live)")
ok("InstallLock.beat(" not in "".join(body(rm, "public static int run(Device d, String cmd, String id, String fw") or ["InstallLock.beat("]),
   "no heartbeat thread in run() (host tests share the fake)")
print("lock wiring: %d checks, %d failed" % (n, bad))
sys.exit(1 if bad else 0)
EOF

[ $RC = 0 ] && echo "LOCK TESTS PASSED" || echo "LOCK TESTS FAILED"
exit $RC
