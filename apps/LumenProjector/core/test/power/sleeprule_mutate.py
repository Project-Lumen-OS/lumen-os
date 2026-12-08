#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""sleeprule_mutate.py: mutants of the one stock sleep or power off rule (power/SleepRule, stock getShutdownMode), of
the core hosts that ask it and of every family adapter's stock facts (Family.sleepRule, found under
vendors/<vendor>/hal/<family>/). Each mutant is written into a scratch copy of the files SleepRuleTest reads, which must
then go red; the unmutated copy must pass. Exit 1 when one survives or a mutant's text is gone.
  python3 -B apps/LumenProjector/core/test/power/sleeprule_mutate.py
The MT9681 asks (X50Sleep, Standby) are the X50 host suite's mutants (apps/LumenProjector/host/activity/test/mutate.sh)."""
import glob
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.abspath(os.path.join(HERE, "..", "..", "..", "..", ".."))
P = "apps/LumenProjector/core/src/org/lumen/projector/power/"
T = "apps/LumenProjector/core/test/power/"
FAM_TAIL = "/src/org/lumen/projector/Family.java"
STOCK_NEW = "return new org.lumen.projector.power.SleepRule.Stock(\""
# a family whose stock has no such rule (JMGO: no getShutdownMode in its services.jar) answers null
NONE = "SleepRule.Stock sleepRule() {\n        return null;"

MUTANTS = [
    # the rule (getShutdownMode's portable part)
    ("the limit is passed, not reached (the 16th sleep)", P + "SleepRule.java",
     "if (strCount >= max) return", "if (strCount > max) return"),
    ("the user setup is not read", P + "SleepRule.java",
     "        if (!setupComplete) return \"the user setup is not complete\";\n", ""),
    ("a power off inside Lumen OS Live", P + "SleepRule.java", "if (s != null && !in.live()) {", "if (s != null) {"),
    ("the property read at every sleep", P + "SleepRule.java",
     "if (mMax == null) mMax = in.prop(s.maxProp, s.maxDefault);", "mMax = in.prop(s.maxProp, s.maxDefault);"),
    ("every ask of one sleep counts", P + "SleepRule.java", "            if (mDecided) return mOff;\n", ""),
    ("a power off is counted", P + "SleepRule.java", "if (off == null) mStrCount++;", "mStrCount++;"),
    ("the count starts at 0", P + "SleepRule.java", "private int mStrCount = 1;", "private int mStrCount = 0;"),
    ("a wake does not end the sleep", P + "SleepRule.java", "            mDecided = false;\n", ""),
    ("an unset setup flag reads as complete", P + "SleepRule.java",
     "\"user_setup_complete\", 0) != 0;", "\"user_setup_complete\", 1) != 0;"),
    ("no context reads as not complete", P + "SleepRule.java", "return c == null || Settings", "return c != null && Settings"),
    ("the Live mark misread", P + "SleepRule.java", "\"ro.gsid.image_running\"", "\"ro.gsid.image_runnin\""),
    ("the family's facts ignored", P + "SleepRule.java",
     "@Override public Stock stock() { return Family.sleepRule(); }", "@Override public Stock stock() { return null; }"),
    # the core hosts
    ("StandbyController: its STR request does not ask", P + "StandbyController.java",
     "        if (powerOffInsteadOfSleep(\"standby\")) return;", "        if (false) return;"),
    ("StandbyController: a foreign sleep's STR gate does not ask", P + "StandbyController.java",
     "        if (powerOffInsteadOfSleep(why)) return;", "        if (false) return;"),
    ("StandbyController: the stock power off before the update restart", P + "StandbyController.java",
     "if (sApp == null || sUpdateReboot || OtaStateReceiver.rebootWhenOffPending(sApp)) return false;",
     "if (sApp == null) return false;"),
    ("StandbyController: the CPU not held for the power off", P + "StandbyController.java",
     "        acquire(sHoldLock);\n        powerOffNow(\"sleep (\"", "        powerOffNow(\"sleep (\""),
    ("StandbyController: SCREEN_ON does not end the sleep", P + "StandbyController.java",
     "        SleepRule.woke();                                   // the next sleep gets its own stock answer\n", ""),
    ("StandbyController: a standby that ends awake does not end the sleep", P + "StandbyController.java",
     "        SleepRule.woke();                                   // this standby ended awake: the next sleep asks again\n", ""),
    ("PowerPolicy: a Lumen sleep's vendor prepare does not ask", P + "PowerPolicy.java",
     "if (!StandbyController.powerOffInsteadOfSleep(\"before the sleep\")) VendorSleep.beforeSleep(",
     "if (true) VendorSleep.beforeSleep("),
    ("VendorSleep: the STR prepare during the power off", P + "VendorSleep.java",
     "        if (app == null || StandbyController.poweringOff()) return;   // a power off (SleepRule) gets no prepare",
     "        if (app == null) return;"),
    ("Play 6: its STR path does not ask", P + "Play6PowerKey.java",
     "            String off = SleepRule.decide(app);                         // the stock choice, before the lamp-off",
     "            String off = null;"),
    ("Play 6: the stock power off sleeps instead", P + "Play6PowerKey.java",
     "                halt(app, false, \"sleep: \" + off);\n                return;", "                goToSleep(app);\n                return;"),
    ("Play 6: a foreign sleep does not ask", P + "Play6PowerKey.java",
     "        try { PowerActions.onSleep(c); } catch", "        try { } catch"),
    ("Play 6: SCREEN_ON does not end the sleep", P + "Play6PowerKey.java",
     "        SleepRule.woke();                                               // the next sleep gets its own stock answer\n", ""),
]


def adapters(root):
    return sorted(os.path.relpath(f, root) for f in glob.glob(os.path.join(root, "vendors", "*", "hal", "*") + FAM_TAIL))


def family_mutants():
    out = []
    for rel in adapters(G):
        fam = rel.split("/")[3]
        if NONE in open(os.path.join(G, rel), encoding="utf-8").read():
            out.append((fam + ": a rule its stock does not have", rel, NONE,
                        NONE.replace("return null;", STOCK_NEW + "persist.sys.max_str_cnt\", 15);")))
            continue
        out.append((fam + ": the stock limit off by one", rel, "\", 15);\n    }", "\", 16);\n    }"))
        out.append((fam + ": the rule dropped (the stock has it)", rel, STOCK_NEW, "return null; // \""))
        out.append((fam + ": another property", rel, "Stock(\"persist.", "Stock(\"persist.x"))
    return out


def scratch(dst):
    for rel in (P, T):
        shutil.copytree(os.path.join(G, rel), os.path.join(dst, rel))
    for rel in adapters(G):
        os.makedirs(os.path.dirname(os.path.join(dst, rel)), exist_ok=True)
        shutil.copy2(os.path.join(G, rel), os.path.join(dst, rel))


def run(root, java_home):
    out = tempfile.mkdtemp(prefix="srm-out-")
    try:
        t = os.path.join(root, T)
        srcs = [os.path.join(root, P, "SleepRule.java")] + [os.path.join(t, s) for s in (
            "sr_stubs/android/content/Context.java", "sr_stubs/android/content/ContentResolver.java",
            "stubs/android/content/BroadcastReceiver.java", "stubs/android/content/Intent.java",
            "stubs/android/content/IntentFilter.java", "sr_stubs/android/provider/Settings.java",
            "stubs/android/os/SystemProperties.java", "sr_stubs/org/lumen/projector/Family.java", "SleepRuleTest.java")]
        c = subprocess.run([os.path.join(java_home, "bin", "javac"), "-encoding", "UTF-8", "-nowarn", "-proc:none",
                            "-d", out] + srcs, capture_output=True, text=True)
        if c.returncode != 0:
            return False, c.stdout + c.stderr
        r = subprocess.run([os.path.join(java_home, "bin", "java"), "-cp", out,
                            "org.lumen.projector.power.SleepRuleTest", root], capture_output=True, text=True)
        return r.returncode == 0, r.stdout + r.stderr
    finally:
        shutil.rmtree(out, ignore_errors=True)


def main():
    java_home = os.environ.get("JAVA_HOME") or subprocess.run(
        ["/usr/libexec/java_home", "-v", "21"], capture_output=True, text=True).stdout.strip()
    muts = MUTANTS + family_mutants()
    if len(adapters(G)) < 4:
        print("sleeprule_mutate: fewer than 4 family adapters found under vendors/*/hal/")
        return 1
    base = tempfile.mkdtemp(prefix="srm-")
    try:
        clean = os.path.join(base, "clean")
        scratch(clean)
        ok, log = run(clean, java_home)
        if not ok:
            print(log)
            print("sleeprule_mutate: the unmutated copy is red")
            return 1
        killed = survived = 0
        for i, (name, rel, old, new) in enumerate(muts):
            d = os.path.join(base, "m%d" % i)
            scratch(d)
            p = os.path.join(d, rel)
            s = open(p, encoding="utf-8").read()
            if old not in s:
                print("BROKEN   " + name + " (text not found)")
                survived += 1
                continue
            open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
            ok, _ = run(d, java_home)
            if ok:
                print("SURVIVED " + name)
                survived += 1
            else:
                print("killed   " + name)
                killed += 1
            shutil.rmtree(d, ignore_errors=True)
        print("sleeprule_mutate: %d killed, %d survived or broken (of %d)" % (killed, survived, len(muts)))
        return 1 if survived else 0
    finally:
        shutil.rmtree(base, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
