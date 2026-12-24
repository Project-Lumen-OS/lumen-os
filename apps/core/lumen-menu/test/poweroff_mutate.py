#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the one power off path outside lumen-menu (the module mutator copies only the module): each mutant is
written into a scratch copy of the files poweroff_wiring.py reads, which must then go red. Exit 1 when one survives.
  python3 apps/core/lumen-menu/test/poweroff_mutate.py"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(HERE))))
P = "apps/LumenProjector/core/src/org/lumen/projector/power/"
V = "vendors/xgimi/hal/"
X = "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/"
FILES = [P + "PowerKey.java", P + "Play6PowerKey.java", P + "PowerKeyPress.java", X + "X50Power.java", X + "Standby.java",
         V + "mt9681-aidl/src/org/lumen/x50/projector/X50Sleep.java",
         "apps/LumenProjector/core/src/org/lumen/projector/ui/RoundTilePanel.java",
         "apps/LumenProjector/core/src/org/lumen/projector/power/PowerMenu.java",
         "apps/core/lumen-menu/src/org/lumen/projector/panel/PowerMenu.java",
         "apps/core/lumen-menu/src/org/lumen/projector/panel/Halt.java",
         "apps/core/lumen-menu/src/org/lumen/projector/panel/BootPress.java"] + \
        [V + f + "/src/org/lumen/projector/Family.java" for f in ("hidl-gmpf", "aidl-gmpf", "play6-hidl")]
HALT = 'org.lumen.projector.panel.Halt.powerOff(app, "power menu");'
HALT6 = "org.lumen.projector.panel.Halt.powerOff(app, why);"
RT = "apps/LumenProjector/core/src/org/lumen/projector/ui/RoundTilePanel.java"
MUTANTS = [
    ("Z9X HB: halt powers off with its own PowerManager", P + "PowerKey.java", HALT,
     "app.getSystemService(android.os.PowerManager.class).shutdown(false, null, false);"),
    ("Z9X HB: Power off restarts", P + "PowerKey.java", HALT, 'org.lumen.projector.panel.Halt.restart(app, "power menu");'),
    ("Play 6: halt powers off with its own PowerManager", P + "Play6PowerKey.java", HALT6,
     "app.getSystemService(android.os.PowerManager.class).shutdown(false, null, false);"),
    ("Play 6: Power off restarts", P + "Play6PowerKey.java", HALT6, "org.lumen.projector.panel.Halt.restart(app, why);"),
    ("Play 6: the power menu's Power off is a restart", P + "Play6PowerKey.java",
     '            halt(ctx, false, "power menu");', '            halt(ctx, true, "power menu");'),
    ("Z9X: Family.powerOff sleeps", V + "hidl-gmpf/src/org/lumen/projector/Family.java",
     "PowerKey.PowerActions.powerOff(c); }", "PowerKey.PowerActions.sleepWithFade(c, \"off\"); }"),
    ("HB: Family.powerOff restarts", V + "aidl-gmpf/src/org/lumen/projector/Family.java",
     "PowerKey.PowerActions.powerOff(c); }", "PowerKey.PowerActions.restart(c); }"),
    ("Play 6: Family.powerOff sleeps", V + "play6-hidl/src/org/lumen/projector/Family.java",
     "Play6PowerKey.PowerActions.powerOff(c); }", "Play6PowerKey.PowerActions.sleepWithFade(c, \"off\"); }"),
    ("Z9X menu: the Power off tile sleeps", "apps/LumenProjector/core/src/org/lumen/projector/power/PowerMenu.java",
     "return guarded(() -> Family.powerOff(ctx));", "return guarded(() -> Family.powerSleepWithFade(ctx, \"off\"));"),
    ("Z9X menu: the Sleep tile powers off", "apps/LumenProjector/core/src/org/lumen/projector/power/PowerMenu.java",
     "return guarded(() -> Family.powerSleepWithFade(ctx, \"power menu sleep\"));", "return guarded(() -> Family.powerOff(ctx));"),
    ("round menu: POWER_OFF restarts", "apps/core/lumen-menu/src/org/lumen/projector/panel/PowerMenu.java",
     "case POWER_OFF:\n                closeThen(power::powerOff);", "case POWER_OFF:\n                closeThen(power::restart);"),
    ("X50: Power off is the power key again", X + "X50Power.java", "    @Override public void powerOff() {\n        halt(false);",
     "    @Override public void powerOff() {\n        Standby.press(\"power menu: power off\", null);"),
    ("X50: remote Sleep powers off", X + "X50Power.java", "            case SLEEP:\n                Standby.press(\"remote power key\", null);",
     "            case SLEEP:\n                halt(false);"),
    ("X50 Standby: the stock power off still sends the key", X + "Standby.java", "if (X50Sleep.poweringOff()) Log.i(",
     "if (false) Log.i("),
    ("X50 family: the stock power off of a sleep sends the power key", V + "mt9681-aidl/src/org/lumen/x50/projector/X50Sleep.java",
     "                Halt.powerOff(c, why);", "                new android.app.Instrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_POWER);"),
    # the stock menu
    ("round panel: any key stops the count", RT, "        int code = ev.getKeyCode();\n", "        int code = ev.getKeyCode();\n        if (ev.getAction() == KeyEvent.ACTION_DOWN) stopCountdown(KeyEvent.keyCodeToString(code));\n"),
    ("round panel: the focus leaving keeps the count", RT, '                if (countdown.focusChanged(has)) stopCountdown("the focus left Power off");\n', "                countdown.focusChanged(has);\n"),
    ("round panel: the count ignores the timer", RT, "countdown.start(first == power, timerRunning())", "countdown.start(first == power, false)"),
    ("round panel: the end ignores the focus", RT, 'String why = !t.hasFocus() ? "the focus left Power off" : blockedReason();', "String why = blockedReason();"),
    ("round panel: closing keeps the count", RT, '        stopCountdown("menu closed");\n', ""),
    ("round panel: the 15 s auto hide is back", RT, "AUTO_HIDE_MS = 20_000;", "AUTO_HIDE_MS = 15_000;"),
    ("Z9X menu: the count end sleeps", "apps/LumenProjector/core/src/org/lumen/projector/power/PowerMenu.java", "        dismiss();\n        Family.powerOff(c);", "        dismiss();\n        Family.powerSleepWithFade(c, \"end\");"),
    ("Z9X menu: the power key again powers off (LR-U0E4EF)", "apps/LumenProjector/core/src/org/lumen/projector/power/PowerMenu.java",
     "        Family.powerSleepWithFade(m.shownIn, \"power menu sleep\");", "        Family.powerOff(m.shownIn);"),
    ("round menu: the power key again powers off (LR-U0E4EF)", "apps/core/lumen-menu/src/org/lumen/projector/panel/PowerMenu.java",
     "        closeThen(power::sleep);\n        return true;", "        closeThen(power::powerOff);\n        return true;"),
    ("gmpf power key: the power key again never reaches the menu", P + "PowerKeyPress.java",
     "!PowerMenu.sleepNow(\"power key \" + press + \" again\")", "!PowerMenu.isOpen()"),
    ("Z9X menu: no countdown tile", "apps/LumenProjector/core/src/org/lumen/projector/power/PowerMenu.java", "@Override protected RoundTile countdownTile() { return powerOffTile; }", "@Override protected RoundTile countdownTile() { return null; }"),
    # a power press during the start (BootKeys)
    ("Z9X HB: the start no longer refuses the press", P + "PowerKey.java",
     "        if (boot != null) return boot;", "        if (boot == null) return boot;"),
    ("Z9X HB: the start check dropped", P + "PowerKey.java",
     'String boot = BootPress.refuse(ctx);', 'String boot = null;'),
    ("Play 6: the start check dropped", P + "Play6PowerKey.java",
     'String boot = BootPress.refuse(ctx);', 'String boot = null;'),
    ("X50: the start check dropped", X + "X50Power.java",
     'String boot = BootPress.refuse(c);', 'String boot = null;'),
    ("boot press: the user unlock not read", "apps/core/lumen-menu/src/org/lumen/projector/panel/BootPress.java",
     "um != null && um.isUserUnlocked());", "true);"),
    ("X50: the refused press still reaches PowerPress", X + "X50Power.java",
     '                Log.i(App.TAG, "remote power key ignored: " + boot);\n                return;\n', '                Log.i(App.TAG, "remote power key ignored: " + boot);\n'),
    ("gmpf power key: the open menu not read", P + "PowerKeyPress.java", "shortPress(PowerMenu.isOpen())", "shortPress()"),
    ("round menu: the count end restarts", "apps/core/lumen-menu/src/org/lumen/projector/panel/PowerMenu.java",
     "@Override protected void onCountdownEnd() { closeThen(power::powerOff); }", "@Override protected void onCountdownEnd() { closeThen(power::restart); }"),
    ("X50: the press rule without the open menu", X + "X50Power.java", ", () -> sMenu != null && sMenu.isShowing());", ");"),
]


def main():
    alive = 0
    for name, f, old, new in [("no mutant", FILES[0], "", "")] + MUTANTS:
        t = tempfile.mkdtemp(prefix="poweroff_mut.")
        try:
            for p in FILES:
                os.makedirs(os.path.dirname(os.path.join(t, p)), exist_ok=True)
                shutil.copy(os.path.join(G, p), os.path.join(t, p))
            s = open(os.path.join(t, f), encoding="utf-8").read()
            if old and s.count(old) != 1:
                print("BROKEN " + name)
                alive += 1
                continue
            open(os.path.join(t, f), "w", encoding="utf-8").write(s.replace(old, new))
            r = subprocess.run([sys.executable, os.path.join(HERE, "poweroff_wiring.py"), t], capture_output=True, text=True)
            if not old:
                if r.returncode:
                    print("poweroff_wiring.py is red without a mutant:\n" + r.stdout + r.stderr)
                    return 2
                continue
            print(("killed " if r.returncode else "ALIVE  ") + name)
            alive += r.returncode == 0
        finally:
            shutil.rmtree(t)
    print("poweroff_mutate: %d/%d killed" % (len(MUTANTS) - alive, len(MUTANTS)))
    return 1 if alive else 0


if __name__ == "__main__":
    sys.exit(main())
