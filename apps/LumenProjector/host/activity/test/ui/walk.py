# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Shared helpers of the X50 quick menu key walks on an emulator (eye_ui_test.py, dv_ui_test.py): adb keys, the state
MenuWalkActivity.dump prints, PASS/FAIL lines, and moving the card focus onto a tile from wherever the card put it
(the card keeps the last focused tile across starts, so a walk never assumes where it begins)."""
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
SERIAL = sys.argv[1] if len(sys.argv) > 1 else "emulator-5554"
PKG = "org.lumen.x50.projector"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
FAILS = []
# the default X50 card: row, column of each tile
GRID = {"keystone.ak_now": (0, 0), "keystone": (0, 1), "zoom": (0, 2), "picture": (1, 0), "sound": (1, 1), "focus": (1, 2),
        "input": (2, 0), "bluetooth": (2, 1), "picture.3d": (2, 2), "game": (3, 0), "projection": (3, 1), "eye": (3, 2)}


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True, timeout=40).stdout.replace("\r", "")


def keys(*names):
    for n in names:
        sh("input keyevent %d" % KEY[n])
        time.sleep(1.1)
    time.sleep(0.8)


def fields(rest):
    out = {}
    parts = re.split(r"(?:^| )([a-zA-Z]+)=", rest)
    for i in range(1, len(parts) - 1, 2):
        out[parts[i]] = parts[i + 1]
    return out


def state():
    t = sh("dumpsys activity %s/.MenuWalkActivity" % PKG)
    s: dict = {"rows": [], "tiles": [], "hal": {}, "menu": {}, "focus": {}, "tile": {}, "theme": {}, "cats": {}}
    for line in t.splitlines():
        line = line.strip()
        for tag in ("hal", "menu", "focus", "tile", "theme", "cats"):
            if line.startswith("walk.%s " % tag):
                s[tag] = fields(line[len("walk.%s " % tag):])
        for tag in ("row", "tiles"):
            if line.startswith("walk.%s " % tag):
                s["rows" if tag == "row" else "tiles"].append(fields(line[len("walk.%s " % tag):]))
    return s


def check(name, ok):
    print(("PASS " if ok else "FAIL ") + name)
    if not ok:
        FAILS.append(name)


def start(**extras):
    sh("am force-stop " + PKG)
    time.sleep(0.5)
    sh("am start -n %s/.MenuWalkActivity %s" % (PKG, " ".join("--es %s %s" % kv for kv in extras.items())))
    time.sleep(4.5)


def goto(key):
    """Moves the card focus onto the tile {@code key}; False when it does not get there."""
    for _ in range(3):
        at = GRID.get(state()["focus"].get("key"))
        if at is None:
            keys("down")
            continue
        r, c = GRID[key]
        moves = (["down"] * (r - at[0]) if r > at[0] else ["up"] * (at[0] - r)) \
            + (["right"] * (c - at[1]) if c > at[1] else ["left"] * (at[1] - c))
        if moves:
            keys(*moves)
        if state()["focus"].get("key") == key:
            return True
    return False


def front():
    """The window that has the keys now (an Android settings screen in front would name com.android.tv.settings)."""
    m = re.search(r"mCurrentFocus=\S+ \S+ (\S+)\}", sh("dumpsys window | grep mCurrentFocus"))
    return m.group(1) if m else ""


ROUND = ["network", "theme", "edit", "general"]  # the round buttons of the top row, left to right (MenuSpec, the pencil)


def to_round(key):
    """Moves the card focus onto the round button {@code key} of the top row; False when it does not get there. It
    never presses LEFT on the leftmost button (that closes the quick menu)."""
    for _ in range(4):
        at = state()["focus"].get("key")
        if at == key:
            return True
        if at in GRID:
            keys("up")
        elif at in ROUND and key in ROUND:
            keys(*(["right"] * (ROUND.index(key) - ROUND.index(at)) if ROUND.index(key) > ROUND.index(at)
                   else ["left"] * (ROUND.index(at) - ROUND.index(key))))
        else:
            return False
    return state()["focus"].get("key") == key


def row(s, title):
    return next((r for r in s["rows"] if r.get("title") == title), {})


def tile(s, key):
    return next((t for t in s["tiles"] if t.get("key") == key), {})


def done(name):
    print("%s walk: %d failed" % (name, len(FAILS)))
    sys.exit(1 if FAILS else 0)
