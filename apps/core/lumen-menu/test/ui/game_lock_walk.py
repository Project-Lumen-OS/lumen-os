#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Key walk of the picture mode row while the game mode runs (stock SettingMutexManager image_mode_4_state /
image_mode_3_state / image_mode_state: the list refused with image_mode_mutex_game_run while getGameModeProp reads
state 0, every family) on an emulator (test APK of test/ui/build.sh with MenuWalkActivity, never a projector), remote
keys through adb.

    python3 game_lock_walk.py SERIAL PACKAGE [--shot FILE]   (adb from $ADB)

The stand-in adapter (MenuWalkActivity extras echo, game=on) answers locked / blocked through the shared
PictureSettingsRule as every family's adapter does with the game mode on, and stores the writes it takes (walk.set).
Checks, on All settings > Picture with the game mode on: the picture mode row is listed with its value, drawn closed
(alpha below 1) and still reachable by the focus; OK and RIGHT on it open nothing (same page, focus kept) and send no
write; motion compensation, where the profile lists it on this page, is closed too. With the game mode off: the row
is drawn open and OK opens its list. BACK closes. One PASS/FAIL line per check, exit 1 on any failure."""
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
SERIAL, PKG = sys.argv[1], sys.argv[2]
SHOT = sys.argv[sys.argv.index("--shot") + 1] if "--shot" in sys.argv else None
ACT = "org.lumen.menu.walk.MenuWalkActivity"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
PM, MEMC = "picture.mode", "picture.memc"
FAILS = []


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True, timeout=40).stdout.replace("\r", "")


def key(n, wait=0.8):
    sh("input keyevent %d" % KEY[n])
    time.sleep(wait)


def state():
    s = {"rows": [], "all": {}, "menu": "", "focus": "", "set": ""}
    for line in sh("dumpsys activity %s/%s" % (PKG, ACT)).splitlines():
        line = line.strip()
        for k in ("menu", "focus", "set"):
            if line.startswith("walk.%s" % k):
                s[k] = line
        if line.startswith("walk.row "):
            s["rows"].append(line)
        m = re.match(r"walk\.all f=(\S+) (.*)$", line)
        if m:
            s["all"][m.group(1)] = m.group(2)
    return s


def check(name, ok, detail: object = ""):
    print(("PASS " if ok else "FAIL ") + name + ("" if ok or not detail else "  (" + str(detail)[:400] + ")"))
    if not ok:
        FAILS.append(name)
    return ok


def field(line, name):
    m = re.search(r"(?:^| )%s=(\S+)" % name, line or "")
    return m.group(1) if m else None


def title(line):
    m = re.search(r" title=(.*?)(?: value=| text=| checked=| index=| known=| desc=|$)", line or "")
    return m.group(1).strip() if m else ""


def walk_to(t, limit=40):
    for _ in range(limit):
        if title(state()["focus"]) == t:
            return True
        key("down", 0.5)
    return title(state()["focus"]) == t


def start(game):
    sh("am force-stop " + PKG)
    sh("input keyevent 3")
    time.sleep(1)
    sh("am start -n %s/%s --es section page:picture --es echo %s,%s%s" % (PKG, ACT, PM, MEMC,
                                                                        " --es game on" if game else ""))
    time.sleep(4)
    return state()


def depth(s):
    return field(s["menu"], "depth"), re.sub(r".* page=", "", s["menu"])


def main():
    s = start(True)
    check("game on: All settings opens on Picture", "showing=true" in s["menu"] and "depth=0" not in s["menu"], s["menu"])
    row = s["all"].get(PM, "")
    t = title(row)
    check("game on: the picture mode row is listed with a label", t != "" and field(row, "vis") == "true", row)
    a = field(row, "alpha")
    check("game on: the picture mode row is drawn closed (alpha below 1)", a is not None and float(a) < 0.99, row)
    memc = s["all"].get(MEMC)
    if memc is not None and field(memc, "vis") == "true":
        ma = field(memc, "alpha")
        check("game on: motion compensation on this page is drawn closed", ma is not None and float(ma) < 0.99, memc)
    check("game on: DOWN reaches the closed picture mode row", walk_to(t), state()["focus"])
    before = depth(state())
    if SHOT:
        with open(SHOT, "wb") as o:
            o.write(subprocess.run([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"], capture_output=True).stdout)
    key("ok", 1.5)
    s = state()
    check("game on: OK opens nothing (same page)", depth(s) == before, (before, s["menu"]))
    check("game on: the focus stays on the picture mode row", title(s["focus"]) == t, s["focus"])
    check("game on: OK sends no write", s["set"].strip() == "walk.set", s["set"])
    key("right", 1.2)
    s = state()
    check("game on: RIGHT opens nothing and sends no write", depth(s) == before and s["set"].strip() == "walk.set",
          (s["menu"], s["set"]))
    key("back", 1.0)

    s = start(False)
    row = s["all"].get(PM, "")
    a = field(row, "alpha")
    check("game off: the picture mode row is drawn open", a is not None and float(a) >= 0.99, row)
    check("game off: DOWN reaches the picture mode row", walk_to(t), state()["focus"])
    before = depth(state())
    key("ok", 1.5)
    s = state()
    check("game off: OK opens the picture mode list", depth(s) != before, (before, s["menu"]))
    for _ in range(4):
        key("back", 0.6)
    s = state()
    check("BACK closes the menu", "showing=false" in s["menu"], s["menu"])
    print("game_lock_walk: %s" % ("all green" if not FAILS else "%d red" % len(FAILS)))
    sys.exit(1 if FAILS else 0)


main()
