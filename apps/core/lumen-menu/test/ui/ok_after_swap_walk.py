#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""OK keeps working after a menu window is replaced (user report 2026-12-01, \"after half an hour of settings the
menu's OK did nothing, arrows still worked\"). Key walk on an EMULATOR with the quick menu walk APK (test/ui/build.sh,
WALK=QuickWalkActivity), never a projector.

The quick menu editor (pencil) and the picture strip (OK on a picture setting) belong to the menu window they were
opened in. A remote key that brings another window (the brightness bar of the BRIGHTNESS key) replaces that window;
the old one closes after its exit animation, when the controller already points at the new one. Before the fix the
editor stayed \"open\" for the rest of the app's life, so every tile's OK returned at once; a strip left behind ate the
next OK and the arrows.

    python3 ok_after_swap_walk.py SERIAL PACKAGE [--stress N] [--seed S] [--shots DIR]

Scenarios, each checked in the window shown and again after closing and opening the menu: editor -> brightness key
(the bar replaces the window) -> settings key (the card replaces the bar): no editor, OK on the settings tile opens
All settings; strip -> brightness key -> settings key: no strip, the arrows move the card's focus, OK opens All
settings. Right after the brightness key (in the same main thread turn, walk.after) the editor and the strip are
already gone: a key pressed at once while the old window plays its exit must not reach them. --stress N adds N random
steps (arrows, OK, BACK, the brightness, game and settings keys, the editor) and every 40 steps closes the menu, opens
it with the settings key and checks the same. One PASS/FAIL line per check.
"""
import os
import random
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
A = sys.argv[1:]
SERIAL, PKG = A[0], A[1]
STRESS = int(A[A.index("--stress") + 1]) if "--stress" in A else 0
SEED = int(A[A.index("--seed") + 1]) if "--seed" in A else 1202
SHOTS = A[A.index("--shots") + 1] if "--shots" in A else None
ACT = "org.lumen.menu.walk.QuickWalkActivity"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
BRIGHTNESS = "org.lumen.projector.action.BRIGHTNESS"
FAILS = []


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True, timeout=60).stdout.replace("\r", "")


def key(n, wait=0.7):
    sh("input keyevent %d" % KEY[n])
    time.sleep(wait)


def check(name, ok, detail=None):
    print(("PASS " if ok else "FAIL ") + name + ("" if ok or not detail else "  (" + str(detail)[:300] + ")"))
    if not ok:
        FAILS.append(name)
    return ok


def st():
    t = sh("dumpsys activity %s/%s" % (PKG, ACT))
    s = {"raw": t}  # type: dict
    for line in t.splitlines():
        line = line.strip()
        for tag in ("menu", "focus", "cell", "edit", "adjust", "cardrows", "page", "after"):
            if line.startswith("walk.%s " % tag):
                s[tag] = line[len(tag) + 6:]
    s["grid"] = [[k.strip() for k in r.split(",") if k.strip()] for r in re.findall(r"\[([^\[\]]*)\]", s.get("cardrows", ""))]
    return s


def showing(s):
    return "showing=true" in s.get("menu", "")


def all_mode(s):
    return "all=true" in s.get("menu", "")


def editing(s):
    return s.get("edit", "none") != "none"


def strip_on(s):
    return "active=true" in s.get("adjust", "")


def shot(name):
    if SHOTS:
        sh("screencap -p /sdcard/oas.png")
        subprocess.run([ADB, "-s", SERIAL, "pull", "/sdcard/oas.png", os.path.join(SHOTS, name)], capture_output=True)


def remote(action):
    """A remote key action as the app's key receiver passes it to the menu, the menu window staying in front
    (QuickWalkActivity.keyActions; an am start of the walk activity would close every window first)."""
    sh("am broadcast -a org.lumen.menu.walk.KEY_ACTION -p %s --es act %s" % (PKG, action))
    time.sleep(1.5)


def close_menu():
    for _ in range(6):
        if not showing(st()):
            return True
        key("back", 0.8)
    return not showing(st())


def card_go(target, tries=24):
    for _ in range(tries):
        s = st()
        cell = s.get("cell", "none")
        pos = [(r, c) for r, row in enumerate(s["grid"]) for c, k in enumerate(row) if k == target]
        if not pos or cell == "none":
            return False
        r, c = map(int, cell.split(","))
        tr, tc = pos[0]
        if (r, c) == (tr, tc):
            return True
        if r != tr:
            key("down" if tr > r else "up", 0.5)
        else:
            key("right" if tc > c else "left", 0.5)
    return False


def ok_here(tag):
    """In the menu window shown now: the card, no editor or strip left, OK on the settings tile opens All settings."""
    s = st()
    check(tag + ": the card shows", showing(s) and "depth=1" in s.get("menu", ""), s.get("menu"))
    check(tag + ": no editor left from the old window", not editing(s), s.get("edit"))
    check(tag + ": no picture strip left from the old window", not strip_on(s), s.get("adjust"))
    if not check(tag + ": the settings tile takes the focus", card_go("general"), st().get("cell")):
        return
    key("ok", 1.6)
    s = st()
    if not check(tag + ": OK on the settings tile opens All settings", all_mode(s), s.get("menu")):
        shot(tag.replace(" ", "_").replace("+", "_") + "_dead_ok.png")


def front():
    """The walk activity in front with the card (an am start closes every menu window first, then shows the card)."""
    sh("am start -n %s/%s" % (PKG, ACT))
    time.sleep(2.0)


def fresh(tag):
    """Closed and opened again: the same as ok_here in a new window."""
    close_menu()
    front()
    ok_here(tag + " (opened again)")
    close_menu()


def editor_then_keys():
    t = "editor+bar+gear"
    close_menu()
    remote("gear")
    if not check(t + ": the pencil tile takes the focus", card_go("edit"), st().get("cell")):
        return
    key("ok", 1.4)
    check(t + ": the editor shows", editing(st()), st().get("edit"))
    remote(BRIGHTNESS)                    # the remote's brightness key: the bar replaces the editor's window
    s = st()
    check(t + ": the brightness bar shows", "Brightness" in s.get("focus", ""), s.get("focus"))
    check(t + ": the editor ended with the key, before its window was gone", "edit=false" in s.get("after", ""), s.get("after"))
    remote("gear")                        # the settings key while the bar shows: the card replaces the bar
    ok_here(t)
    fresh(t)


def strip_then_keys():
    t = "strip+bar+gear"
    close_menu()
    remote("gear")
    if not check(t + ": the settings tile takes the focus", card_go("general"), st().get("cell")):
        return
    key("ok", 1.6)
    check(t + ": All settings shows", all_mode(st()), st().get("menu"))
    for _ in range(8):                    # category by category: into its list, down to a slider, OK starts the strip
        key("right", 0.9)
        for _ in range(14):
            if "SliderRow" in st().get("focus", ""):
                key("ok", 1.0)
                break
            key("down", 0.4)
        if strip_on(st()):
            break
        if not all_mode(st()):
            break
        key("left", 0.8)                  # back on the rail, the next category
        key("down", 0.8)
    if not check(t + ": OK on a picture setting starts the strip", strip_on(st()), "%s %s" % (st().get("adjust"), st().get("focus"))):
        return
    remote(BRIGHTNESS)
    s = st()
    # a key pressed at once still went to the strip while its window played its exit
    check(t + ": the strip ended with the key, before its window was gone", "strip=false" in s.get("after", ""), s.get("after"))
    remote("gear")
    s0 = st()
    check(t + ": no strip in the new window", not strip_on(s0), s0.get("adjust"))
    key("up", 0.8)
    s1 = st()
    check(t + ": UP moves the card's focus", s1.get("cell") != s0.get("cell"), (s0.get("cell"), s1.get("cell")))
    ok_here(t)
    fresh(t)


def stress(n):
    rnd = random.Random(SEED)
    front()
    steps = ["up", "down", "left", "right", "ok", "ok", "back"]
    for i in range(1, n + 1):
        r = rnd.random()
        if r < 0.05:
            remote(BRIGHTNESS)
        elif r < 0.07:
            remote("org.lumen.projector.action.GAME_MODE")
        elif r < 0.12:
            remote("gear")
        elif r < 0.16:
            if not showing(st()):
                remote("gear")
            if card_go("edit"):
                key("ok", 1.0)
        elif showing(st()):
            key(rnd.choice(steps), 0.35)
        else:                             # never BACK out of the walk activity (its receiver is the remote)
            front()
        if i % 40 == 0:
            fresh("stress step %d" % i)
            front()
    fresh("stress end")


def main():
    if SHOTS:
        os.makedirs(SHOTS, exist_ok=True)
    sh("settings delete secure lumen_quick_menu")        # the model's own card: the pencil and the settings tile
    # the stand-in projector answers its reads later, as a real one does: a read answered at once would end the
    # strip by itself the moment the new window opens and hide what the window swap does to it
    sh("settings put global lumen_walk_async_read 1")
    sh("am force-stop " + PKG)
    sh("am start -n %s/%s" % (PKG, ACT))
    time.sleep(2.5)
    editor_then_keys()
    strip_then_keys()
    if STRESS:
        stress(STRESS)
    close_menu()
    sh("settings delete global lumen_walk_async_read")
    print("SUMMARY ok after swap: %d failed%s" % (len(FAILS), (" (" + ", ".join(FAILS[:6]) + ")") if FAILS else ""))
    return 1 if FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
