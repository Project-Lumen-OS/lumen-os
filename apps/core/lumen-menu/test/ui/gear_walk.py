#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Settings button walk on an EMULATOR (test APK of test/ui/build.sh, never a projector): the short press of the remote's
settings button (the gear) as the user's setting "Short press of the settings button" (General) picks it, with remote
keys on the setting's row and the gear press the projector apps' key receivers hand to the menu (MenuWalkActivity GEAR
broadcast = MenuController.onGearShort; that every family's receiver calls it is checked by test/keytools/wiring.py).

    python3 gear_walk.py SERIAL PACKAGE [FIRST]   (adb from $ADB; run_gear.sh builds and installs the APKs)

FIRST = the profile's start, quick_menu (every model since the decision of 2026-12-03, TITAN included) or picture. Checks: a fresh install starts on FIRST and
the gear opens that screen; General lists the row once, right after Remote buttons, on FIRST; one key on it gives the
other choice and stores it, the gear opens that one; the key back gives FIRST again. The card: the gear opens it and
closes it again. Picture: the gear opens All settings on Picture with the focus on a row of the Picture page (not the
rail) and the card never showing first, a second press closes it, ONE BACK closes it (list or rail), a page opened
from Picture goes back to it first. SHOT_DIR=dir saves a screenshot of the row and of
Picture settings. One PASS/FAIL line per check, exit 1 on any failure.
"""
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
SERIAL, PKG = sys.argv[1], sys.argv[2]
FIRST = sys.argv[3] if len(sys.argv) > 3 else "quick_menu"            # the profile's start (keys.gear_short)
ACT = "org.lumen.menu.walk.MenuWalkActivity"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
ROW, BUTTONS = "Short press of the settings button", "Remote buttons"
OPTIONS = ("quick_menu", "picture")                                   # the row's options in the profile's order
SHOT_DIR = os.environ.get("SHOT_DIR")
FAILS = []


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True, timeout=40).stdout.replace("\r", "")


def key(n, wait=1.0):
    sh("input keyevent %d" % KEY[n])
    time.sleep(wait)


def gear(wait=2.5):
    sh("am broadcast -a org.lumen.menu.walk.GEAR -p %s" % PKG)
    time.sleep(wait)


def state():
    t = sh("dumpsys activity %s/%s" % (PKG, ACT))
    s = {"rows": [], "raw": t, "menu": "", "focus": "", "gear": ""}
    for line in t.splitlines():
        line = line.strip()
        for k in ("menu", "focus", "gear"):
            if line.startswith("walk.%s " % k):
                s[k] = line
        if line.startswith("walk.row "):
            s["rows"].append(line)
    return s


def check(name, ok, detail=""):
    print(("PASS " if ok else "FAIL ") + name + ("" if ok or not detail else "  (" + detail[:400] + ")"))
    if not ok:
        FAILS.append(name)
    return ok


def titles(rows):
    out = []
    for r in rows:
        m = re.search(r" title=(.*?)(?: value=| text=| desc=| checked=| index=| known=|$)", r)
        out.append(m.group(1).strip() if m else "")
    return out


def showing(s):
    return "showing=true" in s["menu"]


def shot(name):
    if SHOT_DIR:
        os.makedirs(SHOT_DIR, exist_ok=True)
        with open(os.path.join(SHOT_DIR, name + ".png"), "wb") as f:
            f.write(subprocess.run([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"], capture_output=True, timeout=40).stdout)


def start(extra):
    sh("am force-stop " + PKG)
    sh("input keyevent 3")
    time.sleep(1)
    sh("am start -n %s/%s %s" % (PKG, ACT, extra))
    time.sleep(4)


def close_all():
    for _ in range(5):
        if not showing(state()):
            return True
        key("back", 1.2)
    return not showing(state())


def to_row():
    """All settings > General with the focus on the settings button's row; the row's dump line, or None."""
    start("--es section general")
    s = state()
    t = titles(s["rows"])
    check("General lists Short press of the settings button once", t.count(ROW) == 1, ", ".join(t))
    check("the row stands right after Remote buttons", ROW in t and BUTTONS in t and t.index(ROW) == t.index(BUTTONS) + 1,
          ", ".join(t))
    key("right")
    for _ in range(len(t) + 3):
        if "title=" + ROW in state()["focus"]:
            break
        key("down", 0.7)
    s = state()
    return s["focus"] if check("DOWN reaches the row", "title=" + ROW in s["focus"], s["focus"]) else None


def index_of(line):
    m = re.search(r" index=(\d+)", line)
    return int(m.group(1)) if m else -1


def step(k, want_index, want_token):
    """One key on the focused choice row; it stands on option {want_index} and the setting stores {want_token}."""
    key(k, 1.8)                                                       # a choice row commits 500 ms after the key
    s = state()
    check("%s moves the row to %s" % (k.upper(), OPTIONS[want_index]), "title=" + ROW in s["focus"]
          and index_of(s["focus"]) == want_index, s["focus"])
    check("the setting stores %s" % want_token, "choice=%s " % want_token in s["gear"] + " ", s["gear"])


def card_hidden(s):
    """The quick menu card is not on screen (hidden, or at alpha 0) in a walk.gear dump line."""
    m = re.search(r" card=(\w+)@([0-9.]+)", s["gear"])
    return m is not None and (m.group(1) == "hidden" or float(m.group(2)) == 0.0)


def picture_cycle():
    """The gear opens All settings on Picture (focus on a row of the page) without the card showing first, closes it,
    opens it again; ONE BACK closes it, from the list and from the rail, as the stock settings window a key opened; a page
    opened from Picture goes back to Picture first."""
    start("--ez idle true")
    # slow motion: the old open showed the card at full alpha and faded it out (220 ms) under All settings, the quick
    # menu flashed (TITAN Noir Max user, beta19); at 10x it is still half visible 0.5 s after the press
    sh("settings put global animator_duration_scale 10")
    sh("am broadcast -a org.lumen.menu.walk.GEAR -p %s" % PKG)
    time.sleep(0.5)
    s = state()
    check("the quick menu card never shows under Picture settings (no flash)", card_hidden(s), s["gear"])
    sh("settings put global animator_duration_scale 1")
    time.sleep(2.0)
    s = state()
    check("the gear opens All settings on Picture", showing(s) and " all=picture" in s["gear"], s["menu"] + " " + s["gear"])
    t = titles(s["rows"])
    ft = re.search(r" title=(.*?)(?: value=| text=| desc=| checked=| index=| known=|$)", s["focus"])
    check("the focus is on a row of the Picture page, not on the rail",
          "RailItem" not in s["focus"] and ft is not None and ft.group(1).strip() in t, s["focus"] + " | " + ", ".join(t))
    shot("02_gear_picture_settings")
    gear()
    check("the gear again closes Picture settings", not showing(state()), state()["menu"])
    gear()
    check("and opens it again", " all=picture" in state()["gear"], state()["gear"])
    key("back", 1.5)
    s = state()
    check("ONE BACK in the Picture list closes the menu (the stock settings window)", not showing(s),
          s["menu"] + " " + s["focus"] + " " + s["gear"])
    time.sleep(1.0)
    check("the menu stays closed", not showing(state()), state()["menu"])
    gear()
    key("left", 1.2)
    s = state()
    check("LEFT in the list: the rail", showing(s) and "RailItem" in s["focus"], s["focus"])
    key("back", 1.5)
    check("ONE BACK on the rail closes the menu", not showing(state()), state()["menu"])
    deeper_from_picture()
    second_level_from_picture()


def depth_of(s):
    m = re.search(r"depth=(\d+)", s["menu"])
    return int(m.group(1)) if m else None


def open_page_row(at):
    """OK on the first row of the page at depth {at} that opens a menu page above it (a NavRow; a question, a sheet or
    another app's screen is passed over): the state then, or None when the page has no such row."""
    tried = []
    for _ in range(40):
        s = state()
        f = s["focus"]
        m = re.search(r" key=(\S+)", f)
        k = m.group(1) if m else None
        if "class=NavRow" in f and k not in tried:
            tried.append(k)
            key("ok", 1.8)
            s = state()
            if showing(s) and depth_of(s) == at + 1:
                return s
            if not showing(s) or depth_of(s) != at:                    # another app's screen: not a menu page
                return None
            if s["focus"] != f:                                       # a question or a sheet of the page
                key("back", 1.2)
        key("down", 0.6)
        if state()["focus"] == f:                                     # the end of the page
            break
    return None


def second_level_from_picture():
    """TITAN Noir Max user, beta22 (FS 2026-12-09): "pressing the Back button inside a second-level submenu closes the
    entire settings menu instead of stepping up one level". Picture by the gear, a page from Picture, a page from that
    page: each BACK steps up one level (second level, first level, Picture), only the BACK on Picture closes. Each row
    of Picture that opens a page is tried (a fresh gear open each time) until one of those pages opens a page of its
    own."""
    seen, done, entry = [], False, 0
    for _ in range(16):
        close_all()
        gear()
        entry = depth_of(state()) or 0
        picked = None
        for _ in range(40):                                           # the next NavRow of Picture not tried yet
            f = state()["focus"]
            m = re.search(r" key=(\S+)", f)
            k = m.group(1) if m else None
            if "class=NavRow" in f and k not in seen:
                picked = k
                break
            key("down", 0.6)
            if state()["focus"] == f:
                break
        if picked is None:
            break
        seen.append(picked)
        key("ok", 1.8)
        s = state()
        if showing(s) and depth_of(s) == entry + 1 and open_page_row(entry + 1) is not None:
            done = True
            break
    if not done:
        print("INFO second level: no page of Picture opens a further page on this model (rows %s)" % seen)
        close_all()
        return
    check("second level: a page of a Picture page shows (from %s)" % seen[-1], depth_of(state()) == entry + 2,
          state()["menu"])
    key("back", 1.5)
    s = state()
    check("second level: BACK steps up to the first level page", showing(s) and depth_of(s) == entry + 1, s["menu"])
    key("back", 1.5)
    s = state()
    check("second level: the next BACK steps up to Picture", showing(s) and depth_of(s) == entry
          and " all=picture" in s["gear"], s["menu"] + " " + s["gear"])
    key("back", 1.5)
    check("second level: BACK on Picture closes the menu", not showing(state()), state()["menu"])


def deeper_from_picture():
    """A page the user opens from the Picture list goes back to Picture first, the next BACK closes. The first row that
    opens a menu page counts (a row that opens another app's screen, as Professional settings on Z9X, is passed over)."""
    gear()
    entry = depth_of(state()) or 0
    found, tried, s = False, [], state()
    for _ in range(40):
        s = state()
        f = s["focus"]
        m = re.search(r" key=(\S+)", f)
        k = m.group(1) if m else None
        if "class=NavRow" in f and k not in tried:
            tried.append(k)
            key("ok", 1.8)
            s = state()
            if not showing(s) or depth_of(s) != entry:
                found = True
                break
            if s["focus"] != f:                                       # a question or a sheet of the page: not a page
                break
        key("down", 0.6)
        if state()["focus"] == f:                                     # the end of the page
            break
    if not check("deeper: a row of Picture opens its page above it", found and showing(s) and depth_of(s) == entry + 1,
                 "%s %s %s" % (tried, s["menu"], s["focus"])):
        close_all()
        return
    key("back", 1.5)
    s = state()
    check("deeper: BACK goes back to the Picture page", showing(s) and depth_of(s) == entry and " all=picture" in s["gear"],
          s["menu"] + " " + s["gear"])
    key("back", 1.5)
    check("deeper: the next BACK closes the menu", not showing(state()), state()["menu"])


def card_cycle(what):
    """The gear opens the quick settings card and closes it again."""
    start("--ez idle true")
    gear()
    s = state()
    check("%s: the gear opens the quick settings card" % what, showing(s) and " all=none" in s["gear"]
          and "panel=QpdPanel" in s["menu"], s["menu"] + " " + s["gear"])
    gear()
    check("%s: the gear again closes the card" % what, not showing(state()), state()["menu"])


def cycle(token, what):
    if token == "picture":
        picture_cycle()
    else:
        card_cycle(what)


def main():
    sh("pm clear " + PKG)
    start("--ez idle true")
    s = state()
    check("nothing open before the first press", not showing(s), s["menu"])
    check("a fresh install starts as the model's stock: %s" % FIRST, "choice=%s " % FIRST in s["gear"] + " ", s["gear"])
    cycle(FIRST, "fresh")

    other = OPTIONS[1 - OPTIONS.index(FIRST)]
    f = to_row()
    if f is not None:
        check("the row stands on %s" % FIRST, index_of(f) == OPTIONS.index(FIRST), f)
        step("right" if FIRST == OPTIONS[0] else "left", OPTIONS.index(other), other)
        shot("01_general_row_" + other)
    check("BACK closes All settings", close_all())
    cycle(other, "changed")

    f = to_row()
    if f is not None:
        check("the row stands on %s" % other, index_of(f) == OPTIONS.index(other), f)
        step("left" if FIRST == OPTIONS[0] else "right", OPTIONS.index(FIRST), FIRST)
    close_all()
    cycle(FIRST, "back")
    sh("am force-stop " + PKG)
    print("gear_walk %s: %s" % (PKG, "PASS" if not FAILS else "FAIL %d" % len(FAILS)))
    return 1 if FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
