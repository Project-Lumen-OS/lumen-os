#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Remote keys given a professional picture setting on an EMULATOR (test APK of test/ui/build.sh with
WALK=ProKeysWalkActivity, never a projector): the real menu and lumen-menu ProKeys of a model whose professional page
is built from its profile (the X50 family's picture.settings), the keys as the app's key receiver passes them on.

    python3 prokeys_walk.py SERIAL PACKAGE [--expect TABLE MODEL] [--shots DIR] [--renders DIR]
    python3 prokeys_walk.py SERIAL PACKAGE --pages family|play6 [--shots DIR]

  1. every row of the page is one "Remote buttons" action, none missing, none twice (--expect: the same rows and
     kinds as the host test's table of the profile, test/ProKeyRuleTest);
  2. a switch: the key flips it, again flips it back, nothing shows;
  3. a slider: the key shows the small bar, RIGHT / LEFT write the value through the menu's setter, it goes 3 s after
     the last key; the same key again, BACK and OK close it; keys go back to the picture;
  4. a choice: the bar steps through its values;
  5. a row stock keeps closed (locked, greyed, hidden): the key changes nothing and shows nothing;
  6. --renders: the two looks (BAR, PILL) in English, Russian and Arabic over the film frame.
--pages: a model whose professional page its own code builds (family: Z9X and HB, the gmpf ProPicture page; play6: the
Play 6 page), the menu and window host as its app builds them, over the walk's HAL stand-in (WalkHal: every read
answered, every write recorded): the actions equal the page rows; a switch key writes and shows nothing; a slider or
choice key shows the bar, RIGHT writes, it goes 3 s after the last key, the same key, BACK and OK close it; a page row
opens the menu there and BACK leads to the professional page; with the HAL not answering the keys write nothing and
show nothing.
One PASS/FAIL line per check, exit 1 on any failure."""
import os
import re
import subprocess
import sys
import time

A = sys.argv[1:]
SERIAL, PKG = A[0], A[1]
ADB = os.environ.get("ADB", "adb")
ACT = "org.lumen.menu.walk.ProKeysWalkActivity"
SHOTS = next((A[i + 1] for i, a in enumerate(A) if a == "--shots"), None)
RENDERS = next((A[i + 1] for i, a in enumerate(A) if a == "--renders"), None)
EXPECT = next(((A[i + 1], A[i + 2]) for i, a in enumerate(A) if a == "--expect"), None)
PAGES = next((A[i + 1] for i, a in enumerate(A) if a == "--pages"), None)
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
MACRO_1, MACRO_2, MACRO_3, MACRO_4 = 313, 314, 315, 316
SWITCH, SLIDER, CHOICE, PAGE_ROW = "picture.dynamic_contrast", "picture.pq.contrast", "picture.gamma", "picture.wb"
PRO_TITLE = "Professional settings"
FAILS = []


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True).stdout


def check(name, ok, detail=None):
    print(("PASS " if ok else "FAIL ") + name + ("" if ok or detail is None else "  (" + str(detail)[:500] + ")"))
    if not ok:
        FAILS.append(name)


def st():
    t = sh("dumpsys activity %s/%s" % (PKG, ACT))
    s = {"raw": t}
    for line in t.splitlines():
        line = line.strip()
        m = re.match(r"walk\.(\w+) ?(.*)$", line)
        if m:
            s[m.group(1)] = m.group(2)
    return s


def bar(s):
    return s.get("bar", "none")


def sets(s):
    return [x.strip() for x in s.get("sets", "[]").strip("[]").split(",") if x.strip()]


def key(n, wait=0.5):
    sh("input keyevent %d" % KEY[n])
    time.sleep(wait)


def press(code, wait=1.0):
    """The bound remote key, as a global key reaches the app's key receiver."""
    sh("am broadcast -a org.lumen.menu.walk.GLOBAL_KEY -p %s --ei code %d" % (PKG, code))
    time.sleep(wait)


def bind(code, value):
    sh("am broadcast -a org.lumen.menu.walk.BIND -p %s --ei code %d --es value %s" % (PKG, code, value))
    time.sleep(0.3)


def shot(dirname, name):
    if not dirname:
        return
    os.makedirs(dirname, exist_ok=True)
    sh("screencap -p /sdcard/pk.png")
    subprocess.run([ADB, "-s", SERIAL, "pull", "/sdcard/pk.png", os.path.join(dirname, name)], capture_output=True)


def start(locale="en-US"):
    sh("am force-stop " + PKG)
    sh("cmd locale set-app-locales %s --locales %s" % (PKG, locale))
    for g in ("lumen_walk_hide", "lumen_walk_grey", "lumen_walk_lock", "lumen_walk_hal_down"):
        sh("settings put global %s ''" % g)
    sh("settings put global lumen_walk_pages " + (PAGES or "''"))
    # the HAL stand-in's answers: Play 6 shows its professional rows only in the Custom picture mode (666 = 3), the
    # white balance rows with the custom colour temperature (684 = 3), the light RGB rows with the custom style (175 = 6)
    sh("settings put global lumen_walk_hal " + ("666=3,684=3,175=6" if PAGES == "play6" else "''"))
    sh("am start -n %s/%s" % (PKG, ACT))
    time.sleep(3.0)


def items_and_actions():
    s = st()
    items = [x.split(":") for x in s.get("items", "").split()]
    acts = [a.split("~", 1) for a in s.get("actions", "").split(" | ") if a.startswith("do:pro:")]
    return s, items, acts


def writes(s):
    return int((s.get("writes", "0") + " ").split(" ", 1)[0])


def new_writes(s, n):
    """The HAL writes after the first n (their HalCodes name or AIDL method and arguments)."""
    w = (s.get("writes", "0") + " ").split(" ", 1)[1].strip()
    return [x.strip() for x in w.split(" | ") if x.strip()][n:]


def device_main():
    """--pages: the model's own professional page over the HAL stand-in."""
    sh("settings put global lumen_walk_look BAR")
    sh("appops set %s SYSTEM_ALERT_WINDOW allow" % PKG)         # the family's overlay window host, as on the unit
    start()
    s, items, acts = items_and_actions()
    keys = [k for k, _ in items]
    check("%s: the professional page has rows a key can take (%d)" % (PAGES, len(items)), len(items) >= 3, s.get("items"))
    check("every row is one Remote buttons action, in page order, none twice",
          [a[0] for a in acts] == ["do:pro:" + k for k in keys] and len(set(keys)) == len(keys),
          ([a[0] for a in acts], keys))
    check("every action reads Professional: <row>", all(a[1].startswith("Professional: ") for a in acts), acts[:4])
    kinds = dict((k, v) for k, v in items)
    pro = s.get("protitle")
    # one press reads the page (its own HAL read): the rows open after it
    bind(MACRO_4, "do:pro:" + keys[0])
    press(MACRO_4, 1.5)
    for _ in range(6):                                           # its bar or the menu (a page row) closes again
        s = st()
        if bar(s) == "none" and "showing=true" not in s.get("panel", ""):
            break
        key("back", 0.9)
    s = st()
    shown = [x.split(":") for x in s.get("shown", "").split()]
    flip = [k for k, c in shown if kinds.get(k) == "FLIP"]
    slider = [k for k, c in shown if kinds.get(k) == "BAR" and c.endswith("SliderRow")]
    choice = [k for k, c in shown if kinds.get(k) == "BAR" and not c.endswith("SliderRow")]
    opens = [k for k, c in shown if kinds.get(k) == "OPEN"]
    check("after the page's read: a switch and a slider or choice row are open (%s)" % s.get("shown"),
          flip and (slider or choice), s.get("shown"))
    if not flip or not (slider or choice):
        print("prokeys walk: %d failed" % len(FAILS))
        return 1
    sw, lv = flip[0], (slider or choice)[0]

    # ---- a switch: one write, nothing on screen
    bind(MACRO_1, "do:pro:" + sw)
    n = writes(st())
    press(MACRO_1, 1.5)
    s = st()
    shot(SHOTS, "switch_pressed.png")
    check("switch key (%s): written to the HAL %s" % (sw, new_writes(s, n)), writes(s) > n, s.get("writes"))
    check("switch key: nothing shows (no bar, no menu)", bar(s) == "none" and "showing=false" in s.get("panel", "")
          and s.get("panel", "").startswith("null"), (bar(s), s.get("panel")))
    n = writes(s)
    press(MACRO_1, 1.5)
    s = st()
    check("switch key again: written again, still nothing shows", writes(s) > n and bar(s) == "none", (s.get("writes"), bar(s)))

    # ---- a level: the bar, RIGHT writes, auto hide, closes
    bind(MACRO_2, "do:pro:" + lv)
    press(MACRO_2)
    s = st()
    shot(SHOTS, "level_bar.png")
    check("level key (%s): the small bar of the setting shows" % lv, ("key=" + lv) in bar(s)
          and s.get("panel", "").startswith("ProBar"), (bar(s), s.get("panel")))
    n = writes(s)
    key("right", 1.5)
    s = st()
    check("RIGHT: written to the HAL through the page's own setter %s" % new_writes(s, n), writes(s) > n, s.get("writes"))
    time.sleep(0.3)
    check("1.8 s after the last key the bar is still there", "key=" in bar(st()))
    time.sleep(2.0)
    s = st()
    check("about 3 s after the last key the bar is gone", bar(s) == "none" and not s.get("panel", "").startswith("ProBar"),
          (bar(s), s.get("panel")))
    n = writes(s)
    key("right", 1.0)
    check("after it went, RIGHT is the picture's again (nothing written)", writes(st()) == n, st().get("writes"))
    press(MACRO_2)
    check("the key again: the bar again", "key=" in bar(st()))
    press(MACRO_2)
    check("the same key while the bar shows: it closes", bar(st()) == "none")
    press(MACRO_2)
    key("back", 1.0)
    check("BACK closes the bar", bar(st()) == "none")
    press(MACRO_2)
    key("ok", 1.0)
    check("OK closes the bar", bar(st()) == "none")
    if slider and choice:
        bind(MACRO_3, "do:pro:" + choice[0])
        press(MACRO_3)
        s = st()
        shot(SHOTS, "choice_bar.png")
        n = writes(s)
        check("choice key (%s): its bar" % choice[0], ("key=" + choice[0]) in bar(s), bar(s))
        key("right", 1.5)
        check("choice RIGHT: written to the HAL", writes(st()) > n, st().get("writes"))
        key("back", 1.0)

    # ---- a row with a page of its own
    if opens:
        bind(MACRO_4, "do:pro:" + opens[0])
        press(MACRO_4, 2.0)
        s = st()
        shot(SHOTS, "page_row.png")
        check("page row key (%s): the menu opens on that row's page" % opens[0], "showing=true" in s.get("panel", "")
              and s.get("page") not in (None, "None", pro), (s.get("panel"), s.get("page")))
        key("back", 1.2)
        s = st()
        check("BACK from it: the professional settings page (%s)" % pro, s.get("page") == pro, s.get("page"))
        for _ in range(6):
            if "showing=true" not in st().get("panel", ""):
                break
            key("back", 0.9)
        check("the menu closes again", "showing=true" not in st().get("panel", ""))

    # ---- the HAL not answering: the page shows nothing open, the keys change nothing
    sh("settings put global lumen_walk_hal_down 1")
    n = writes(st())
    press(MACRO_1, 1.5)
    press(MACRO_2, 1.5)
    s = st()
    check("HAL not answering: the keys write nothing and show no bar", writes(s) == n and bar(s) == "none",
          (s.get("writes"), bar(s)))
    sh("settings put global lumen_walk_hal_down ''")
    press(MACRO_2, 1.5)
    check("the HAL back: the key shows its bar again", "key=" in bar(st()), bar(st()))
    key("back", 0.8)
    print("prokeys walk: %d failed" % len(FAILS))
    return 1 if FAILS else 0


def main():
    if PAGES:
        return device_main()
    sh("settings put global lumen_walk_look BAR")
    start()
    s, items, acts = items_and_actions()
    keys = [k for k, _ in items]
    check("the professional page has rows a key can take (%d)" % len(items), len(items) >= 10, s.get("items"))
    check("every row is one Remote buttons action, in page order, none twice",
          [a[0] for a in acts] == ["do:pro:" + k for k in keys] and len(set(keys)) == len(keys),
          ([a[0] for a in acts], keys))
    check("every action reads Professional: <row>", all(a[1].startswith("Professional: ") and len(a[1]) > 15 for a in acts),
          acts[:4])
    if EXPECT:
        want = None
        for line in open(EXPECT[0], encoding="utf-8"):
            m, _, rest = line.rstrip("\n").partition("\t")
            if m == EXPECT[1]:
                want = [x.split("=") for x in rest.split()]
        want = [[k, v] for k, v in (want or []) if v != "none"]
        got = [[k, v] for k, v in items]
        check("the rows and kinds are the host test's table of %s (%d)" % (EXPECT[1], len(want)), got == want,
              ("only device:", [x for x in got if x not in want], "only table:", [x for x in want if x not in got]))
    kinds = dict((k, v) for k, v in items)
    check("a switch, a slider, a choice and a page row of the page", kinds.get(SWITCH) == "FLIP" and kinds.get(SLIDER) == "BAR"
          and kinds.get(CHOICE) == "BAR" and kinds.get(PAGE_ROW) == "OPEN", kinds)

    # ---- a switch: flips, nothing shows
    bind(MACRO_1, "do:pro:" + SWITCH)
    before = len(sets(st()))
    press(MACRO_1)
    s = st()
    shot(SHOTS, "switch_pressed.png")
    check("switch key: the setting turns on through the menu's setter", sets(s)[before:] == [SWITCH + "=on"], sets(s))
    check("switch key: nothing shows (no bar, no menu)", bar(s) == "none" and "showing=false" in s.get("panel", "")
          and s.get("panel", "").startswith("null"), (bar(s), s.get("panel")))
    press(MACRO_1)
    s = st()
    check("switch key again: it turns off, still nothing shows", sets(s)[before:] == [SWITCH + "=on", SWITCH + "=off"]
          and bar(s) == "none", (sets(s), bar(s)))

    # ---- a slider: the bar, LEFT / RIGHT write, auto hide, closes
    bind(MACRO_2, "do:pro:" + SLIDER)
    press(MACRO_2)
    s = st()
    shot(SHOTS, "slider_bar.png")
    check("slider key: the small bar of the setting shows", ("key=" + SLIDER) in bar(s) and "panel" in s
          and s.get("panel", "").startswith("ProBar"), (bar(s), s.get("panel")))
    check("slider key: the bar shows the name and the value read", re.search(r"text=Contrast = 50\b", bar(s)) is not None, bar(s))
    n = len(sets(s))
    key("right", 0.25)
    key("right", 0.25)
    key("right", 1.2)
    s = st()
    check("RIGHT x3: the bar shows 53", "text=Contrast = 53" in bar(s), bar(s))
    check("RIGHT x3: the value is written through the menu's setter", (SLIDER + "=53") in sets(s)[n:], sets(s)[n:])
    key("left", 1.2)
    s = st()
    check("LEFT: back to 52, written", "text=Contrast = 52" in bar(s) and (SLIDER + "=52") in sets(s)[n:], (bar(s), sets(s)[n:]))
    time.sleep(1.5)
    check("1.5 s after the last key the bar is still there", "key=" in bar(st()))
    time.sleep(2.3)
    s = st()
    shot(SHOTS, "slider_hidden.png")
    check("about 3 s after the last key the bar is gone", bar(s) == "none" and not s.get("panel", "").startswith("ProBar"),
          (bar(s), s.get("panel")))
    n = len(sets(s))
    key("right", 0.8)
    check("after it went, RIGHT is the picture's again (nothing written)", sets(st())[n:] == [], sets(st())[n:])
    press(MACRO_2)
    check("the key again: the bar again", "key=" in bar(st()))
    press(MACRO_2)
    check("the same key while the bar shows: it closes", bar(st()) == "none")
    press(MACRO_2)
    key("back", 1.0)
    check("BACK closes the bar", bar(st()) == "none")
    press(MACRO_2)
    key("ok", 1.0)
    check("OK closes the bar", bar(st()) == "none")

    # ---- a choice: the bar steps through its values
    bind(MACRO_3, "do:pro:" + CHOICE)
    press(MACRO_3)
    s = st()
    shot(SHOTS, "choice_bar.png")
    check("choice key: the bar of the choice", ("key=" + CHOICE) in bar(s), bar(s))
    first = re.sub(r".*text=", "", bar(s))
    n = len(sets(s))
    key("right", 1.5)
    s = st()
    now = re.sub(r".*text=", "", bar(s))
    check("choice RIGHT: the next value, written through the menu's setter", now != first
          and any(x.startswith(CHOICE + "=") for x in sets(s)[n:]), (first, now, sets(s)[n:]))
    key("back", 1.0)

    # ---- a row that opens a page of its own: the menu there, BACK to the professional page
    bind(MACRO_4, "do:pro:" + PAGE_ROW)
    press(MACRO_4, 2.0)
    s = st()
    shot(SHOTS, "page_row.png")
    check("page row key: the menu opens on that row's page (%s)" % PAGE_ROW, "showing=true" in s.get("panel", "")
          and s.get("page") not in (None, "None", PRO_TITLE), (s.get("panel"), s.get("page")))
    key("back", 1.2)
    s = st()
    check("BACK from it: the professional settings page", s.get("page") == PRO_TITLE, s.get("page"))
    for _ in range(6):                                           # close the menu
        if "showing=true" not in st().get("panel", ""):
            break
        key("back", 0.9)
    check("the menu closes again", "showing=true" not in st().get("panel", ""))

    # ---- rows stock keeps closed: nothing changes, nothing shows
    for how, g in (("locked", "lumen_walk_lock"), ("greyed", "lumen_walk_grey"), ("hidden", "lumen_walk_hide")):
        sh("settings put global %s %s,%s" % (g, SLIDER, SWITCH))
        n = len(sets(st()))
        press(MACRO_2)
        press(MACRO_1)
        s = st()
        check("%s rows: the keys change nothing and show no bar" % how, sets(s)[n:] == [] and bar(s) == "none",
              (sets(s)[n:], bar(s)))
        sh("settings put global %s ''" % g)
    press(MACRO_2)
    check("open again: the key works once the lock is gone", "key=" in bar(st()))
    sh("settings put global lumen_walk_hide " + SLIDER)
    key("right", 1.5)
    s = st()
    check("the row closes while its bar shows (a new read): the bar goes with it", bar(s) == "none", bar(s))
    sh("settings put global lumen_walk_hide ''")
    key("back", 0.8)

    # ---- the maintainer's two looks, three languages
    if RENDERS:
        for look in ("BAR", "PILL"):
            for loc, tag in (("en-US", "en"), ("ru-RU", "ru"), ("ar", "ar")):
                sh("settings put global lumen_walk_look " + look)
                start(loc)
                bind(MACRO_2, "do:pro:" + SLIDER)
                bind(MACRO_3, "do:pro:" + CHOICE)
                press(MACRO_2, 0.6)
                key("right", 0.2)
                key("right", 0.2)
                key("right", 0.9)
                shot(RENDERS, "%s_slider_%s.png" % (look.lower(), tag))
                check("render %s %s: the bar shows" % (look, tag), "look=" + look in bar(st()), bar(st()))
                key("back", 0.6)
                press(MACRO_3, 0.6)
                key("right", 0.9)
                shot(RENDERS, "%s_choice_%s.png" % (look.lower(), tag))
                key("back", 0.6)
        sh("settings put global lumen_walk_look BAR")
    print("prokeys walk: %d failed" % len(FAILS))
    return 1 if FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
