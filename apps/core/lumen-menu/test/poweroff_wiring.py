#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""One power off for every family: the power menu's Power off of each family reaches the shared Halt.powerOff (Android's
shutdown, as Settings > Power off), never the system power key (the X50 family's sleep, a user report), and the Sleep
items stay sleeps. Source wiring only (the call itself: HaltTest; on an emulator: ui/power_walk.py POWER_OFF=1).
  python3 poweroff_wiring.py GSI_ROOT"""
import os
import sys

G = sys.argv[1]
FAILS = []


def read(p):
    with open(os.path.join(G, p), encoding="utf-8") as f:
        return f.read()


def check(what, ok):
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        FAILS.append(what)


V = "vendors/xgimi/hal/"
P = "apps/LumenProjector/core/src/org/lumen/projector/power/"
X = "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/"
common = read("apps/LumenProjector/core/src/org/lumen/projector/power/PowerMenu.java")
check("Z9X HB RS20 Play 6 power menu: the Power off tile is Family.powerOff",
      "return guarded(() -> Family.powerOff(ctx));" in common)
check("Z9X HB RS20 Play 6 power menu: the Sleep tile stays a sleep",
      "return guarded(() -> Family.powerSleepWithFade(ctx, \"power menu sleep\"));" in common)
for fam, key in (("hidl-gmpf", "PowerKey"), ("aidl-gmpf", "PowerKey"), ("play6-hidl", "Play6PowerKey")):
    check(fam + ": Family.powerOff is " + key + ".PowerActions.powerOff",
          "public static void powerOff(Context c) { org.lumen.projector.power." + key + ".PowerActions.powerOff(c); }"
          in read(V + fam + "/src/org/lumen/projector/Family.java"))
for key, arg in (("PowerKey", "\"power menu\""), ("Play6PowerKey", "why")):
    s = read(P + key + ".java")
    body = s[s.index("private static void halt("):]
    body = body[:body.index("\n    }\n")]
    check(key + ": halt() powers off through Halt.powerOff and restarts through Halt.restart",
          "org.lumen.projector.panel.Halt.powerOff(app, " + arg + ");" in body
          and "org.lumen.projector.panel.Halt.restart(app, " + arg + ");" in body)
    check(key + ": halt() has no own PowerManager call left", ".shutdown(" not in body and ".reboot(" not in body)
p6 = read(P + "Play6PowerKey.java")
check("Play6PowerKey: the power menu's Power off and Restart are halt() with the power menu's reason",
      "public static void powerOff(Context ctx) {\n            halt(ctx, false, \"power menu\");" in p6
      and "public static void restart(Context ctx) {\n            halt(ctx, true, \"power menu\");" in p6)
menu = read("apps/core/lumen-menu/src/org/lumen/projector/panel/PowerMenu.java")
check("shared round power menu: POWER_OFF is the device's Power.powerOff", "case POWER_OFF:\n                closeThen(power::powerOff);" in menu)
x = read(X + "X50Power.java")
check("X50 family: Power.powerOff is halt(false) = Halt.powerOff",
      "    @Override public void powerOff() {\n        halt(false);" in x and "else Halt.powerOff(app, \"power menu\");" in x)
check("X50 family: only the power menu's Sleep sends the power key (Standby), Power off and Restart never",
      x.count("Standby.press(\"power menu") == 1 and "    @Override public void sleep() {\n        Standby.press(\"power menu sleep\", null);" in x
      and "KEYCODE_POWER" not in x)
check("X50 family: the remote power key's Sleep stays the power key sleep",
      "            case SLEEP:\n                Standby.press(\"remote power key\", null);" in x)
st = read(X + "Standby.java")
check("X50 Standby: the sleep is the power key, none when the stock choice powered off (X50Sleep, power.SleepRule)",
      "if (X50Sleep.poweringOff()) Log.i(" in st and "else new Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_POWER);" in st
      and "Halt." not in st)
xs = read(V + "mt9681-aidl/src/org/lumen/x50/projector/X50Sleep.java")
check("X50 family: the stock power off of a sleep (power.SleepRule) is the shared Halt.powerOff",
      "                Halt.powerOff(c, why);" in xs and "KEYCODE_POWER" not in xs)
# the stock menu: the items of PowerItem, the 15 s power off in the shared round panel; the power key
# again is the menu's Sleep on every family (stock: the power key's standby; a power off would hold the HDMI-CEC wake
# off until the next start, a user report)
rt = read("apps/LumenProjector/core/src/org/lumen/projector/ui/RoundTilePanel.java")
check("round panel: no key stops the 15 s power off (stock: UP, DOWN and the keys that keep the focus keep it)",
      "stopCountdown(KeyEvent" not in rt and rt.count("stopCountdown(") == 3)
check("round panel: the focus leaving Power off stops the count (stock onFocusChange)",
      'power.setOnFocusChangeListener((v, has) -> {\n                if (countdown.focusChanged(has)) stopCountdown("the focus left Power off");' in rt)
check("round panel: the count starts once settled, on the focused countdown tile, without a timer",
      "if (power != null && countdown.start(first == power, timerRunning())) {" in rt)
check("round panel: the end powers off only with Power off focused and nothing blocking",
      'String why = !t.hasFocus() ? "the focus left Power off" : blockedReason();' in rt and "        onCountdownEnd();" in rt)
check("round panel: closing the menu stops the count", '        stopCountdown("menu closed");' in rt)
check("round panel: the stock 20 s auto hide", "AUTO_HIDE_MS = 20_000;" in rt and "autoHideMs() { return AUTO_HIDE_MS; }" in rt)
check("Z9X HB RS20 Play 6 menu: the shared item list, Power off the countdown tile",
      "for (PowerItem item : PowerItem.offered(" in common and "@Override protected RoundTile countdownTile() { return powerOffTile; }" in common)
check("Z9X HB RS20 Play 6 menu: the count end powers off (Family.powerOff), the power key again is the Sleep tile's sleep",
      "        dismiss();\n        Family.powerOff(c);" in common
      and '        m.stopCountdown(why);\n        Family.powerSleepWithFade(m.shownIn, "power menu sleep");' in common
      and 'return guarded(() -> Family.powerSleepWithFade(ctx, "power menu sleep"));' in common
      and common.count("Family.powerOff(") == 2)
check("Z9X HB RS20 Play 6 menu: Turn off screen is the lamp.off row's LampOffHal",
      "LampOffHal.get(ctx).run(r -> { })" in common)
kp = read(P + "PowerKeyPress.java")
check("gmpf and Play 6 power key: a short press with the menu open is the menu's Sleep, no power off",
      "PowerKeyPrefs.choice(ctx).shortPress(PowerMenu.isOpen())" in kp
      and 'a == PowerAction.MENU_SLEEP && !PowerMenu.sleepNow("power key " + press + " again")' in kp
      and "powerOff" not in kp and "Halt" not in kp)
check("shared round power menu: the count end powers off, the power key again is its Sleep",
      "@Override protected void onCountdownEnd() { closeThen(power::powerOff); }" in menu
      and "        closeThen(power::sleep);\n        return true;" in menu and menu.count("closeThen(power::powerOff)") == 2)
check("X50 family: the press rule knows the open menu, its MENU_SLEEP is the menu's Sleep",
      "() -> sMenu != null && sMenu.isShowing());" in x and 'sMenu.sleepNow("remote power key again")' in x
      and "case POWER_OFF" not in x)
h = read("apps/core/lumen-menu/src/org/lumen/projector/panel/Halt.java")
check("Halt: shutdown(false, SHUTDOWN_USER_REQUESTED, false) and reboot(SHUTDOWN_USER_REQUESTED)",
      ".shutdown(false, PowerManager.SHUTDOWN_USER_REQUESTED, false);" in h and ".reboot(PowerManager.SHUTDOWN_USER_REQUESTED);" in h)
# a power press during the start does nothing on every family (BootKeys, stock drops keys while the boot animation runs)
BOOT = 'String boot = BootPress.refuse(ctx);'
for name, f in (("Z9X HB RS20", "PowerKey.java"), ("Play 6", "Play6PowerKey.java")):
    k = read(P + f)
    g = k[k.index("    private static String guard(Context ctx, Intent intent, KeyEvent ev) {\n"):]
    check(name + " power key: the start refuses the press first (BootKeys)",
          g.split("\n")[1].strip() == BOOT and g.split("\n")[2].strip().startswith("if (boot != null) return boot;"))
xb = read(X + "X50Power.java")
kx = xb[xb.index("    static void key(Context c, KeyEvent e, boolean beganAsleep) {"):]
BOOTX = 'String boot = BootPress.refuse(c);'
check("X50 family power key: the start refuses the press before PowerPress sees it (BootKeys)",
      BOOTX in kx and kx.index(BOOTX) < kx.index("sPress.on(")
      and "            if (boot != null) {" in kx and kx.index("                return;\n", kx.index(BOOTX)) < kx.index("sPress.on("))
print("poweroff_wiring: " + ("all green" if not FAILS else "%d FAIL" % len(FAILS)))
bp = read("apps/core/lumen-menu/src/org/lumen/projector/panel/BootPress.java")
check("BootPress: the two start properties and the user unlock feed BootKeys (LR-UC3J2R)",
      'BootKeys.refuse(SystemProperties.get(BootKeys.BOOT_COMPLETED, ""), SystemProperties.get(BootKeys.BOOTANIM, ""),' in bp
      and "um != null && um.isUserUnlocked());" in bp)
sys.exit(1 if FAILS else 0)
