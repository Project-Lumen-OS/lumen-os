#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Lists that go round, key walk on an EMULATOR (test APK of test/ui/build.sh with MenuWalkActivity, never a
projector). TITAN Noir Max user 2026-12-01: past the last colour space RIGHT should give the first one.

    python3 choice_wrap_walk.py SERIAL PACKAGE NAMED ORDERED [--via TITLE] [--locale TAG] [--shots DIR]

NAMED is a choice of the profile without "ordered" (a list of named modes: picture.gamut, picture.mode), ORDERED one
with it (levels: picture.memc). Both start on their first option (the stand-in projector, MenuWalkActivity echo). On
NAMED: the row says it goes round; LEFT from the first gives the last option on the row and on the projector, RIGHT
from there the first again, RIGHT steps to the second; held RIGHT (a long press: repeats) from the last but one rests
on the last, the next press gives the first. On ORDERED: LEFT on the first stays (nothing sent), RIGHT to the last and
once more stays there. The menu keeps its rows left to right in every language (QpdPanel root LTR, the convention of
the sliders): the same keys in ar. One PASS/FAIL line per check, exit 1 on any failure."""
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
A = sys.argv[1:]
SERIAL, PKG, NAMED, ORDERED = A[0], A[1], A[2], A[3]
VIA = next((A[i + 1] for i, a in enumerate(A) if a == "--via"), None)
LOCALE = next((A[i + 1] for i, a in enumerate(A) if a == "--locale"), None)
SHOTS = next((A[i + 1] for i, a in enumerate(A) if a == "--shots"), None)
ACT = "org.lumen.menu.walk.MenuWalkActivity"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
COMMIT = 2.2                                              # the longest commit delay (picture mode) and the read-back
FAILS = []


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True, timeout=60).stdout.replace("\r", "")


def key(n, wait=0.6, long=False):
    sh("input keyevent %s%d" % ("--longpress " if long else "", KEY[n]))
    time.sleep(wait)


def state():
    s = {"all": {}, "echo": {}, "menu": "", "focus": ""}
    for line in sh("dumpsys activity %s/%s" % (PKG, ACT)).splitlines():
        line = line.strip()
        for k in ("menu", "focus"):
            if line.startswith("walk.%s " % k):
                s[k] = line
        m = re.match(r"walk\.all f=(\S+) (.*)$", line)
        if m:
            s["all"][m.group(1)] = m.group(2)
        m = re.match(r"walk\.echo f=(\S+) v=(\S*)$", line)
        if m:
            s["echo"][m.group(1)] = m.group(2)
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


def idx(s, f):
    v = field(s["all"].get(f, ""), "index")
    return int(v) if v is not None else None


def settle(f, want, limit=6.0):
    """The state once the row of f shows option want, or after limit seconds: an injected key can land seconds late on
    a loaded emulator (the stand-in projector answers at once, so the row's index is final when the key is done)."""
    end = time.time() + limit
    while True:
        s = state()
        if idx(s, f) == want or time.time() > end:
            return s
        time.sleep(0.4)


def stable(f, limit=8.0):
    """The state once the row of f shows the same option on two reads 0.8 s apart: after a held key, where a list that
    spun round could pass the expected option on its way."""
    end, last = time.time() + limit, None
    while True:
        s = state()
        if last is not None and idx(s, f) == idx(last, f) or time.time() > end:
            return s
        last = s
        time.sleep(0.8)


def shot(name):
    if SHOTS:
        sh("screencap -p /sdcard/cw.png")
        subprocess.run([ADB, "-s", SERIAL, "pull", "/sdcard/cw.png", os.path.join(SHOTS, name)], capture_output=True)


def walk_to(t, via=None, limit=60):
    """DOWN until the row titled t has the focus; OK on the row titled via opens the page that holds it on the way."""
    k = "down"
    for n in range(limit):
        f = title(state()["focus"])
        if f == t:
            return True
        if via and f == via:
            key("ok", 1.5)
            via = None
            continue
        if n == limit // 2:
            k = "up"
        key(k, 0.4)
    return title(state()["focus"]) == t


def main():
    sh("am force-stop " + PKG)
    if LOCALE:
        sh("cmd locale set-app-locales %s --locales %s" % (PKG, LOCALE))
    sh("input keyevent 3")
    time.sleep(1)
    sh("am start -n %s/%s --es section page:picture --es echo %s,%s" % (PKG, ACT, NAMED, ORDERED))
    time.sleep(4)
    s = state()
    check("All settings opens on Picture", "showing=true" in s["menu"], s["menu"])
    rn, ro = s["all"].get(NAMED, ""), s["all"].get(ORDERED, "")
    n, o = field(rn, "count"), field(ro, "count")
    check("%s is a choice row that goes round" % NAMED, "class=ChoiceRow" in rn and field(rn, "wraps") == "true", rn)
    check("%s is a choice row that stops at its ends" % ORDERED, "class=ChoiceRow" in ro and field(ro, "wraps") == "false", ro)
    if not (n and o):
        return
    n, o = int(n), int(o)
    via = title(s["all"].get("picture.settings")) if VIA else None
    check("DOWN reaches %s" % NAMED, walk_to(title(rn), via=via), state()["focus"])
    first = state()["echo"].get(NAMED)
    check("%s starts on its first option" % NAMED, idx(state(), NAMED) == 0, state()["all"].get(NAMED))
    key("left", COMMIT)
    s = settle(NAMED, n - 1)
    check("LEFT from the first: the last option on the row", idx(s, NAMED) == n - 1, s["all"].get(NAMED))
    check("LEFT from the first: the last option on the projector", s["echo"].get(NAMED) not in (None, first), (first, s["echo"].get(NAMED)))
    shot("named_last.png")
    key("right", COMMIT)
    s = settle(NAMED, 0)
    check("RIGHT from the last: the first option again, row and projector", idx(s, NAMED) == 0 and s["echo"].get(NAMED) == first,
          (s["all"].get(NAMED), s["echo"].get(NAMED)))
    key("right", 0.6)
    s = settle(NAMED, 1)
    check("RIGHT steps to the second option (left to right in every language)", idx(s, NAMED) == 1, s["all"].get(NAMED))
    for _ in range(n - 3):
        key("right", 0.5)
    s = settle(NAMED, n - 2)
    check("RIGHT to the last but one", idx(s, NAMED) == n - 2, s["all"].get(NAMED))
    key("right", 1.0, long=True)
    s = stable(NAMED)
    check("held RIGHT rests on the last option (no spin round)", idx(s, NAMED) == n - 1, s["all"].get(NAMED))
    key("right", COMMIT)
    s = settle(NAMED, 0)
    check("the next press gives the first option", idx(s, NAMED) == 0 and s["echo"].get(NAMED) == first, (s["all"].get(NAMED), s["echo"].get(NAMED)))
    # --- the ordered list stops at its ends
    check("DOWN or UP reaches %s" % ORDERED, walk_to(title(ro)), state()["focus"])
    low = state()["echo"].get(ORDERED)
    key("left", COMMIT)
    s = state()
    check("LEFT on the first level stays, nothing sent", idx(s, ORDERED) == 0 and s["echo"].get(ORDERED) == low,
          (s["all"].get(ORDERED), s["echo"].get(ORDERED)))
    for _ in range(o - 1):
        key("right", 0.5)
    time.sleep(COMMIT)
    s = settle(ORDERED, o - 1)
    top = s["echo"].get(ORDERED)
    check("RIGHT to the last level", idx(s, ORDERED) == o - 1 and top != low, (s["all"].get(ORDERED), top))
    key("right", COMMIT)
    s = state()
    check("RIGHT on the last level stays there", idx(s, ORDERED) == o - 1 and s["echo"].get(ORDERED) == top,
          (s["all"].get(ORDERED), s["echo"].get(ORDERED)))
    shot("ordered_last.png")
    check("back to %s" % NAMED, walk_to(title(rn), limit=40), state()["focus"])
    key("left", COMMIT)
    shot("named_wrapped.png")
    for _ in range(8):
        if "showing=true" not in state()["menu"]:
            break
        key("back", 1.0)
    check("BACK closes the menu", "showing=true" not in state()["menu"], state()["menu"])


if __name__ == "__main__":
    main()
    print("choice wrap walk%s: %s" % (" (%s)" % LOCALE if LOCALE else "", "PASS" if not FAILS else "FAIL %d" % len(FAILS)))
    sys.exit(1 if FAILS else 0)
