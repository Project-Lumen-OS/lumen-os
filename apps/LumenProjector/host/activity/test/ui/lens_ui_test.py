#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Lens memory key walk on an EMULATOR (test APK of test/ui/build_lens.sh, never a projector): the real
LensMemoryActivity over the stock v1.3.38 vendor texts (LensWalkVendor: ids as strings, six slots). Presses remote keys
with adb, CHECKS the rows on screen (uiautomator) and the vendor calls after each step, and with SHOTS=DIR saves one
screenshot per case and locale. The user report it guards (TITAN on v1.3.38): every save said the projector did not do
it, because the list always read empty and every save went to id 1 until the vendor's six slots were full.
  python3 lens_ui_test.py SERIAL [en ru ar]   (adb from $ADB). One PASS/FAIL line per check, exit 1 on any failure."""
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
SERIAL = sys.argv[1]
LOCALES = sys.argv[2:] or ["en"]
SHOTS = os.environ.get("SHOTS", "")
PKG = "org.lumen.x50.projector"
ACT = PKG + "/.LensMemoryActivity"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
FAILS = []


def adb(*a, timeout=60):
    return subprocess.run([ADB, "-s", SERIAL] + list(a), capture_output=True, timeout=timeout).stdout


def sh(cmd):
    return adb("shell", cmd).decode("utf-8", "replace").replace("\r", "")


def check(name, ok):
    print(("PASS " if ok else "FAIL ") + name)
    if not ok:
        FAILS.append(name)


def keys(*names):
    for n in names:
        sh("input keyevent %d" % KEY[n])
        time.sleep(1.0)
    time.sleep(0.8)


def vendor(listspec=None):
    """The fake vendor's state (and a new store when listspec is given): its list text and every call it got."""
    cmd = "am broadcast -n %s/.LensWalkVendor\\$Preset" % PKG
    if listspec is not None:
        cmd += " --es list '%s'" % listspec
    out = sh(cmd)
    m = re.search(r'data="(.*)"', out, re.S)
    return m.group(1) if m else ""


def calls(state):
    return state.split(" calls=", 1)[1].split() if " calls=" in state else []


def nodes():
    sh("uiautomator dump /sdcard/lw.xml >/dev/null")
    x = sh("cat /sdcard/lw.xml")
    out = []
    for m in re.finditer(r"<node ([^>]*?)/?>", x):
        a = dict(re.findall(r'([a-z-]+)="([^"]*)"', m.group(1)))
        if a.get("package") == PKG:
            out.append(a)
    return out


def rows():
    """The page's rows: the focusable texts of the list, top to bottom (the save row first)."""
    return [n for n in nodes() if n.get("class") == "android.widget.TextView" and n.get("focusable") == "true"]


def shot(name):
    if SHOTS:
        time.sleep(0.6)
        open(os.path.join(SHOTS, name + ".png"), "wb").write(adb("exec-out", "screencap", "-p"))


def open_page(listspec):
    sh("am force-stop " + PKG)
    sh("input keyevent 3")
    time.sleep(1)
    vendor(listspec)          # starts the process: the page reads this store
    sh("am start -n " + ACT)
    time.sleep(3)


def focused():
    f = [n for n in nodes() if n.get("focused") == "true"]
    return f[0] if f else {}


def confirm_dialog():
    """In the name question: DOWN off the text field, then RIGHT (or LEFT, right to left) until the positive button
    (button1) has the focus, then OK."""
    keys("down")
    for k in ["right"] * 3 + ["left"] * 6:
        if focused().get("resource-id") == "android:id/button1":
            break
        keys(k)
    check("the name question's OK button has the focus", focused().get("resource-id") == "android:id/button1")
    keys("ok")
    time.sleep(1.5)


def focus_row(i):
    """UP / DOWN until row i of the list has the focus."""
    for _ in range(8):
        r = rows()
        at = [j for j, n in enumerate(r) if n.get("focused") == "true"]
        if at and at[0] == i:
            return True
        keys("up" if not at or at[0] > i else "down")
    return False


for loc in LOCALES:
    sh("cmd locale set-app-locales %s --locales %s" % (PKG, loc))
    # ---- an empty store, two saves: the rows come in with the next ids (the bug: no row, both saves id 1)
    open_page("")
    r = rows()
    check("[%s] empty: only the save row" % loc, len(r) == 1)
    shot("empty_" + loc)
    keys("ok")
    check("[%s] the name question is open" % loc, any(n.get("class") == "android.widget.EditText" for n in nodes()))
    shot("name_" + loc)
    confirm_dialog()
    s = vendor()
    check("[%s] first save = 109 with id 1" % loc, [c for c in calls(s) if c.startswith("109(")] == ["109(1)"])
    r = rows()
    check("[%s] the saved position shows as a row" % loc, len(r) == 2)
    check("[%s] back on the save row" % loc, focus_row(0))
    keys("ok")
    confirm_dialog()
    s = vendor()
    saves = [c for c in calls(s) if c.startswith("109(")]
    check("[%s] second save = 109 with id 2 (largest + 1)" % loc, saves == ["109(1)", "109(2)"])
    r = rows()
    check("[%s] two positions show" % loc, len(r) == 3)
    shot("two_" + loc)
    # ---- what the bug left on a unit: six saves under id 1, the vendor full. All six show, a seventh is refused
    # before any vendor call, Delete in a row's menu removes one
    open_page(";".join(["1:Position 1"] * 6))
    r = rows()
    check("[%s] six stored positions all show" % loc, len(r) == 7)
    shot("full_" + loc)
    check("[%s] the save row has the focus" % loc, focus_row(0))
    keys("ok")
    s = vendor()
    check("[%s] a seventh save sends no 109" % loc, not any(c.startswith("109(") for c in calls(s)))
    check("[%s] a seventh save asks no name" % loc, not any(n.get("class") == "android.widget.EditText" for n in nodes()))
    keys("down", "ok")                                     # the first position's menu
    shot("item_menu_" + loc)
    keys("down", "down", "down", "ok")                     # Delete
    time.sleep(1.5)
    s = vendor()
    check("[%s] Delete = 110 with the id" % loc, "110(1)" in calls(s))
    check("[%s] five positions left on screen" % loc, len(rows()) == 6)
    shot("deleted_" + loc)
    keys("back")

sh("cmd locale set-app-locales %s --locales en" % PKG)
sh("am force-stop " + PKG)
print("lens walk: %d failed" % len(FAILS))
sys.exit(1 if FAILS else 0)
