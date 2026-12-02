#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Key walk of the option Allow picture mode in game mode (game.picture_free, GamePictureFreePrefs, the shared
PictureSettingsRule) on an emulator (test APK of test/ui/build.sh with MenuWalkActivity, never a projector), remote
keys through adb.

    python3 game_free_walk.py SERIAL PACKAGE [--shot PREFIX]   (adb from $ADB; PREFIX_option.png, PREFIX_list.png)

The stand-in adapter (MenuWalkActivity, game=on) answers locked / blocked through the shared PictureSettingsRule as
every family's adapter does with the game mode on. Checks: the option row is on the Game page with a label and starts
off; with it off the picture mode row is closed in game mode (stock); OK on the option turns it on, and it stays on
after the menu is built again; then the picture mode row is open in game mode, its list opens and a pick is written,
while motion compensation stays closed; OK again turns the option off and the row is closed again. One PASS/FAIL line
per check, exit 1 on any failure."""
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
PM, MEMC, OPT = "picture.mode", "picture.memc", "game.picture_free"
FAILS = []


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True, timeout=40).stdout.replace("\r", "")


def key(n, wait=0.8):
    sh("input keyevent %d" % KEY[n])
    time.sleep(wait)


def state():
    s = {"all": {}, "menu": "", "focus": "", "set": ""}
    for line in sh("dumpsys activity %s/%s" % (PKG, ACT)).splitlines():
        line = line.strip()
        for k in ("menu", "focus", "set"):
            if line.startswith("walk.%s" % k):
                s[k] = line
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


def closed(line):
    a = field(line, "alpha")
    return a is not None and float(a) < 0.99


def shot(path):
    if SHOT:
        with open(path, "wb") as o:
            o.write(subprocess.run([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"], capture_output=True).stdout)


def walk_to(t, limit=40):
    for _ in range(limit):
        if title(state()["focus"]) == t:
            return True
        key("down", 0.5)
    return title(state()["focus"]) == t


def start(section):
    sh("am force-stop " + PKG)
    sh("input keyevent 3")
    time.sleep(1)
    sh("am start -n %s/%s --es section %s --es echo %s,%s --es game on" % (PKG, ACT, section, PM, MEMC))
    time.sleep(4)
    s = state()
    for _ in range(8):                       # a cold first start (fresh install) builds the menu and focuses a row later
        if title(s["focus"]):
            break
        time.sleep(1)
        s = state()
    return s


def depth(s):
    return field(s["menu"], "depth"), re.sub(r".* page=", "", s["menu"])


def option(want):
    """The option row focused (row: request), OK until it reads want; returns its row line."""
    s = start("row:" + OPT)
    for _ in range(2):
        if field(s["focus"], "checked") == want:
            break
        key("ok", 1.2)
        s = state()
    return s


def main():
    s = start("row:" + OPT)
    row = s["all"].get(OPT, "")
    t = title(row)
    check("the option row is listed on the Game page with a label", t != "" and field(row, "vis") == "true", row)
    check("the row request focuses the option", title(s["focus"]) == t, s["focus"])
    check("the option starts off (stock)", field(s["focus"], "checked") == "false", s["focus"])
    option("false")

    s = start("page:picture")
    pm = title(s["all"].get(PM, ""))
    check("option off, game on: the picture mode row is closed (stock)", closed(s["all"].get(PM)), s["all"].get(PM))

    s = start("row:" + OPT)
    key("ok", 1.2)
    s = state()
    check("OK turns the option on", field(s["focus"], "checked") == "true", s["focus"])
    shot(SHOT + "_option.png" if SHOT else None)
    s = start("row:" + OPT)
    check("the option stays on when the menu is built again", field(s["focus"], "checked") == "true", s["focus"])

    s = start("page:picture")
    check("option on, game on: the picture mode row is open", not closed(s["all"].get(PM)), s["all"].get(PM))
    memc = s["all"].get(MEMC)
    if memc is not None and field(memc, "vis") == "true":
        check("option on, game on: motion compensation stays closed", closed(memc), memc)
    check("DOWN reaches the picture mode row", walk_to(pm), state()["focus"])
    before = depth(state())
    key("ok", 1.5)
    s = state()
    check("OK opens the picture mode list in game mode", depth(s) != before, (before, s["menu"]))
    shot(SHOT + "_list.png" if SHOT else None)
    key("down", 0.6)
    key("ok", 1.5)
    s = state()
    check("a picture mode picked in game mode is written", "picture.mode=" in s["set"], s["set"])

    s = option("false")
    check("OK again turns the option off", field(s["focus"], "checked") == "false", s["focus"])
    s = start("page:picture")
    check("option off again: the picture mode row is closed again", closed(s["all"].get(PM)), s["all"].get(PM))
    for _ in range(4):                       # one page deep: BACK until the menu is gone (a further BACK ends the walk)
        key("back", 0.6)
        s = state()
        if "showing=false" in s["menu"]:
            break
    check("BACK closes the menu", "showing=false" in s["menu"], s["menu"])
    print("game_free_walk: %s" % ("all green" if not FAILS else "%d red" % len(FAILS)))
    sys.exit(1 if FAILS else 0)


main()
