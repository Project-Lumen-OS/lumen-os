#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""All settings BACK walk on an EMULATOR (test APK of test/ui/build.sh, never a projector): every category, every row
that opens something (NavRow): OK, then BACK must come back exactly one level, to the same category and row, as stock
newsettings (TITAN tester 2026-11-30). A page of the menu closes back to its list; a screen of another app (an Android
settings page: System language, Date and time, Android settings) comes back to the All settings page it was opened
from (ScreenReturnActivity). Device screens (the stand-in adapter opens none) are listed, not judged: each family's own
walk covers them. One line per row, a FAIL line for each break, exit 1 on any.

    python3 back_walk.py SERIAL PKG        (ADB = adb by default)
"""
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
SERIAL, PKG = sys.argv[1], sys.argv[2]
ACT = "org.lumen.menu.walk.MenuWalkActivity"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
# rows a walk never presses: the problem report goes to the real server from a user build emulator
SKIP = ("problem report",)
# rows that close the menu by design and open no screen BACK could leave: Pair the remote starts the 120 s pairing
# window with its own notice over the picture (lumen-remote RemotePairing): checked to close the menu, nothing more
CLOSES = ("pair the remote",)


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True,
                          timeout=40).stdout.replace("\r", "")


def state():
    out = {"depth": -1, "cat": None, "page": None, "fclass": None, "ftitle": None, "showing": False}
    for line in sh("dumpsys activity %s/%s" % (PKG, ACT)).splitlines():
        line = line.strip()
        if line.startswith("walk.menu "):
            m = re.search(r"depth=(\d+)", line)
            out["depth"] = int(m.group(1)) if m else -1
            m = re.search(r" cat=(\S+)", line)
            out["cat"] = m.group(1) if m else None
            m = re.search(r" page=(.*)$", line)
            out["page"] = m.group(1) if m else None
            out["showing"] = "showing=true" in line
        elif line.startswith("walk.focus "):
            c = re.search(r"class=(\S+)", line)
            t = re.search(r"title=(.*?)(?: value=| text=| checked=| index=| known=| desc=| state=| focused=|$)", line)
            out["fclass"] = c.group(1) if c else None
            out["ftitle"] = t.group(1) if t else None
    top = re.search(r"mCurrentFocus=Window\{[^ ]+ [^ ]+ ([^}]+)\}", sh("dumpsys window | grep mCurrentFocus"))
    out["win"] = top.group(1) if top else "?"
    return out


def key(k, wait=0.9):
    sh("input keyevent %d" % KEY[k])
    time.sleep(wait)
    return state()


def until(test, secs):
    """Polls the state until test(state) holds or secs pass; the last state."""
    end = time.time() + secs
    s = state()
    while not test(s) and time.time() < end:
        time.sleep(0.4)
        s = state()
    return s


def fresh(cat, rows_down=0):
    """All settings anew on category {@code cat} (rail index), in its list, {@code rows_down} rows down."""
    sh("am force-stop " + PKG)
    sh("input keyevent 3")
    time.sleep(1)
    sh("am start -n %s/%s --es section general" % (PKG, ACT))
    until(lambda s: s["showing"] and s["depth"] >= 2, 8)
    for _ in range(14):
        key("up", 0.35)
    for _ in range(cat):
        key("down", 0.5)
    s = key("right", 1.0)
    for _ in range(rows_down):
        s = key("down", 0.6)
    return s


fails = []
s = fresh(0)
key("left", 0.6)                      # back on the rail: count the categories
cats, last = 1, state()["cat"]
for _ in range(20):
    c = key("down", 0.5)["cat"]
    if c == last:
        break
    last = c
    cats += 1
print("categories: %d" % cats)
for cat in range(cats):
    s = fresh(cat)
    if s["cat"] != str(cat):
        fails.append(("category", cat, "not reached", s))
        print("FAIL category %d not reached: %s" % (cat, s))
        continue
    name = s["page"]
    idx, last = 0, None
    for _ in range(60):
        here = state()
        title, cls = here["ftitle"], here["fclass"]
        if (title, cls) == last:
            break
        last = (title, cls)
        if cls == "NavRow" and not any(w in (title or "").lower() for w in SKIP):
            a = key("ok", 1.6)
            broke = False
            if any(w in (title or "").lower() for w in CLOSES):
                print("%-20s %-36s -> closes the menu by design %s" % (name, title, "ok" if not a["showing"] else "FAIL"))
                broke = a["showing"]
                b = a
            elif a["win"].endswith("/" + ACT) and not a["showing"]:
                # a device screen: the walk's stand-in adapter opens none (its own walks judge those screens)
                print("%-20s %-36s -> a device screen, the stand-in adapter opens nothing: not judged here" % (name, title))
                b = a
            elif a["win"] != here["win"]:
                b = key("back", 0.5)
                b = until(lambda x: x["win"] == here["win"] and x["showing"] and x["ftitle"] == title, 6)
                ok = b["win"] == here["win"] and b["depth"] == here["depth"] and b["cat"] == str(cat) \
                    and b["ftitle"] == title
                print("%-20s %-36s -> window %s, BACK -> %s depth=%s cat=%s focus=%s %s" % (
                    name, title, a["win"], b["win"], b["depth"], b["cat"], b["ftitle"], "ok" if ok else "FAIL"))
                broke = not ok
            elif a["depth"] > here["depth"]:
                sub = a["page"]
                b = key("back", 1.2)
                ok = b["depth"] == here["depth"] and b["cat"] == str(cat) and b["ftitle"] == title and b["showing"]
                print("%-20s %-36s -> %s (focus %s:%s), BACK -> depth=%s cat=%s focus=%s %s" % (
                    name, title, sub, a["fclass"], a["ftitle"], b["depth"], b["cat"], b["ftitle"], "ok" if ok else "FAIL"))
                broke = not ok
            elif not a["showing"] or a["depth"] < here["depth"]:
                print("%-20s %-36s -> the menu closed (%s) FAIL" % (name, title, a["win"]))
                broke = True
                b = a
            else:
                print("%-20s %-36s -> stays (depth %s)" % (name, title, a["depth"]))
                b = a
            if broke:
                fails.append((name, title, a, b))
            if broke or not b["showing"]:
                fresh(cat, idx)
                last = None
                here2 = state()
                if here2["ftitle"] != title:
                    print("   (could not come back to %s: at %s)" % (title, here2["ftitle"]))
                    break
                last = (title, cls)
        key("down", 0.7)
        idx += 1
print("FAILS %d" % len(fails))
for f in fails:
    print("FAIL", f[:2])
sys.exit(1 if fails else 0)
