#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Two wide tiles side by side, quick menu key walk on an EMULATOR (test APK of test/ui/build.sh with
WALK=QuickWalkActivity, never a projector). TITAN Noir Max user 2026-12-01: only one wide tile fitted a line.

    python3 two_wide_walk.py SERIAL PACKAGE [--locale TAG] [--shots DIR]

A stored menu (secure lumen_quick_menu) of two wide tiles, then two small ones: the card shows the two wide tiles on
one line, each half the card (design 264 + 16 + 264 = 544, the slots of QpdCard and the views laid out there), the small
line under them as before (120 + 16 + 120). Keys on the card: RIGHT from the first wide tile gives the second, DOWN
goes to the tile under (the first small tile under the left one, the nearest under the right one), UP back to the wide
tile above. The pencil editor: the two small tiles made wide from their inspector (Look: Wide tile) join on one line,
nothing refused as full; in the editor's card UP and DOWN go by place too; BACK stores the four wide tiles and the card
shows two lines of two. The stored menu keeps its format (version 1, items with their look). The card stays left to
right in every language (QpdPanel root LTR): the same keys along it in ar. With no side stored the menu starts where
reading starts (MenuLook.side: on the right in ar, the editor's sheet then left of the card), so the key from the
sheet back to the card is the one towards the card's side (walk.menu right=). One PASS/FAIL line per check, exit 1 on
any failure."""
import json
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
A = sys.argv[1:]
SERIAL, PKG = A[0], A[1]
LOCALE = next((A[i + 1] for i, a in enumerate(A) if a == "--locale"), None)
SHOTS = next((A[i + 1] for i, a in enumerate(A) if a == "--shots"), None)
ACT = "org.lumen.menu.walk.QuickWalkActivity"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
# items every model shows on the emulator too: the mirroring tile needs the receiver app (MenuController builds it only
# when QpdMirror.installed), so on a bare emulator a stored mirroring tile is left out and its line packs differently
W1, W2, S1, S2 = "network", "input", "settings.date_time", "settings.language"
SEED = {"v": 1, "density": "tiles", "items": [{"id": "theme", "as": "round"}, {"id": "edit", "as": "round"},
        {"id": "general", "as": "round"}, {"id": W1, "as": "wide"}, {"id": W2, "as": "wide"}, {"id": S1, "as": "small"},
        {"id": S2, "as": "small"}], "seen": []}
FAILS = []


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True, timeout=60).stdout.replace("\r", "")


def key(n, wait=0.8):
    sh("input keyevent %d" % KEY[n])
    time.sleep(wait)


def check(name, ok, detail: object = ""):
    print(("PASS " if ok else "FAIL ") + name + ("" if ok or not detail else "  (" + str(detail)[:400] + ")"))
    if not ok:
        FAILS.append(name)
    return ok


def st():
    t = sh("dumpsys activity %s/%s" % (PKG, ACT))
    s = {"tiles": {}, "picks": []}
    for line in t.splitlines():
        line = line.strip()
        for tag in ("menu", "focus", "cell", "edit", "cardrows"):
            if line.startswith("walk.%s " % tag):
                s[tag] = line[len(tag) + 6:]
        if line.startswith("walk.tile "):
            m = dict(re.findall(r"(\w+)=(.*?)(?= \w+=|$)", line[10:]))
            s["tiles"][m["key"]] = m
        elif line.startswith("walk.picks "):
            s["picks"] = [p.split("~") for p in line[11:].split(" | ") if p]
    s["grid"] = [[k.strip() for k in r.split(",") if k.strip()] for r in re.findall(r"\[([^\[\]]*)\]", s.get("cardrows", ""))]
    return s


def mode(s):
    m = re.search(r"mode=(\d+)", s.get("edit", ""))
    return int(m.group(1)) if m else None


def to_card(s):
    """The key from the editor's sheet to the card: the card is on the menu's side (QuickEditMode.sheetMove)."""
    return "right" if "right=true" in s.get("menu", "") else "left"


def focused_pick(s):
    return next((p[0] for p in s["picks"] if p[-1] == "FOCUS"), None)


def cell(s):
    c = s.get("cell", "none")
    return None if c == "none" else tuple(map(int, c.split(",")))


def at(s, k):
    return next(((r, c) for r, row in enumerate(s["grid"]) for c, x in enumerate(row) if x == k), None)


def nums(t, field):
    v = (t or {}).get(field, "none")
    return None if v == "none" else [int(x) for x in v.split(",")]


def card_go(target, tries=24):
    for _ in range(tries):
        s = st()
        c, p = cell(s), at(s, target)
        if c is None or p is None:
            return False
        if c == p:
            return True
        if c[0] != p[0]:
            key("down" if p[0] > c[0] else "up", 0.6)
        else:
            key("right" if p[1] > c[1] else "left", 0.6)
    return False


def sheet_go(target, tries=60):
    last, direction = None, "down"
    for _ in range(tries):
        f = focused_pick(st())
        if f == target:
            return True
        if f == last and direction == "down":
            direction = "up"
        last = f
        key(direction, 0.3)
    return False


def shot(name):
    if SHOTS:
        sh("screencap -p /sdcard/tw.png")
        subprocess.run([ADB, "-s", SERIAL, "pull", "/sdcard/tw.png", os.path.join(SHOTS, name)], capture_output=True)


def pair_line(s, a, b, what):
    """a and b side by side on one line, each half the card (design px), the views laid out where the slots say."""
    check("%s: %s and %s on one line" % (what, a, b), [a, b] in s["grid"], s["grid"])
    sa, sb = nums(s["tiles"].get(a), "slot"), nums(s["tiles"].get(b), "slot")
    ba, bb = nums(s["tiles"].get(a), "box"), nums(s["tiles"].get(b), "box")
    ok = sa and sb and sa[2] - sa[0] == 264 and sb[2] - sb[0] == 264 and sb[0] - sa[0] == 280 and sa[1] == sb[1]
    check("%s: each wide tile half the card (264 + 16 + 264 design px)" % what, bool(ok), (sa, sb))
    ok = ba and bb and ba[2] == bb[2] > 0 and ba[1] == bb[1] and bb[0] > ba[0] + ba[2] and abs((bb[0] - ba[0]) * 264 - ba[2] * 280) <= 280
    check("%s: the views laid out side by side, equal width" % what, bool(ok), (ba, bb))


def main():
    sh("am force-stop " + PKG)
    sh("pm grant %s android.permission.WRITE_SECURE_SETTINGS" % PKG)
    if LOCALE:
        sh("cmd locale set-app-locales %s --locales %s" % (PKG, LOCALE))
    sh("settings put global lumen_walk_hide ''")
    sh("settings put secure lumen_quick_menu '%s'" % json.dumps(SEED, separators=(",", ":")))
    sh("input keyevent 3")
    time.sleep(1)
    sh("am start -n %s/%s" % (PKG, ACT))
    time.sleep(3)
    s = st()
    check("the card opens", "showing=true" in s.get("menu", ""), s.get("menu"))
    rtl = (LOCALE or "").split("-")[0] in ("ar", "fa", "he", "iw", "ur")
    check("the menu starts on the %s side (nothing stored: where reading starts)" % ("right" if rtl else "left"),
          ("right=true" if rtl else "right=false") in s.get("menu", ""), s.get("menu"))
    check("the stored tiles are all on the card", all(at(s, k) for k in (W1, W2, S1, S2)), s["grid"])
    pair_line(s, W1, W2, "stored menu")
    a1, a2 = at(s, S1), at(s, W1)
    check("the small tiles keep their line under them", [S1, S2] in s["grid"] and bool(a1 and a2 and a1[0] == a2[0] + 1), s["grid"])
    s1, s2 = nums(s["tiles"].get(S1), "slot"), nums(s["tiles"].get(S2), "slot")
    check("the small line keeps 120 + 16 + 120", bool(s1 and s2 and s1[2] - s1[0] == 120 and s2[0] - s1[0] == 136), (s1, s2))
    # --- keys on the card: along the pair, down and up by place
    check("keys reach the first wide tile", card_go(W1), st().get("cell"))
    shot("card_pair.png")
    key("right")
    s = st()
    check("RIGHT from the first wide tile: the second one", cell(s) == at(s, W2), (s.get("cell"), s["grid"]))
    key("down")
    s = st()
    check("DOWN from the right wide tile: the nearest tile under it", cell(s) == at(s, S2), (s.get("cell"), s["grid"]))
    key("up")
    s = st()
    check("UP from the small tile: the wide tile over it", cell(s) == at(s, W1), (s.get("cell"), s["grid"]))
    key("down")
    s = st()
    check("DOWN from the left wide tile: the first small tile under it", cell(s) == at(s, S1), (s.get("cell"), s["grid"]))
    # --- the pencil editor: two small tiles made wide join on one line
    check("keys reach the pencil", card_go("edit"), st().get("cell"))
    key("ok", 1.2)
    check("the pencil opens the editor", mode(st()) == 0, st().get("edit"))
    for item in (S1, S2):
        for _ in range(4):
            s = st()
            if focused_pick(s) is None:
                break
            key(to_card(s), 0.6)
        check("the editor's card reaches %s" % item, card_go(item), st().get("cell"))
        key("ok", 1.0)
        check("OK on %s opens its inspector" % item, mode(st()) == 1, st().get("edit"))
        check("the inspector offers the wide look", sheet_go("look.wide"), [p[0] for p in st()["picks"]])
        key("ok", 1.2)
        s = st()
        check("%s is wide now, nothing refused as full" % item, mode(s) == 1 and focused_pick(s) == "look.wide", (s.get("edit"), focused_pick(s)))
        key("back", 1.0)
    s = st()
    pair_line(s, W1, W2, "editor")
    pair_line(s, S1, S2, "editor, the tiles made wide")
    shot("editor_pairs.png")
    for _ in range(4):
        s = st()
        if focused_pick(s) is None:
            break
        key(to_card(s), 0.6)
    check("the editor's card reaches %s" % S2, card_go(S2), st().get("cell"))
    key("up")
    s = st()
    check("editor: UP from the right wide tile, the right one above", cell(s) == at(s, W2), (s.get("cell"), s["grid"]))
    key("down")
    s = st()
    check("editor: DOWN again, the right one under", cell(s) == at(s, S2), (s.get("cell"), s["grid"]))
    for _ in range(5):
        if mode(st()) is None:
            break
        key("back", 1.0)
    check("BACK closes the editor", mode(st()) is None, st().get("edit"))
    js = sh("settings get secure lumen_quick_menu").strip()
    try:
        m = json.loads(js)
        looks = {i["id"]: i["as"] for i in m["items"]}
        ok = m.get("v") == 1 and all(looks.get(k) == "wide" for k in (W1, W2, S1, S2))
    except (ValueError, KeyError, TypeError):
        ok = False
    check("the stored menu keeps its format, the four tiles wide", ok, js)
    sh("am force-stop " + PKG)
    sh("am start -n %s/%s" % (PKG, ACT))
    time.sleep(3)
    s = st()
    pair_line(s, W1, W2, "after a restart")
    pair_line(s, S1, S2, "after a restart")
    card_go(S1)
    shot("card_two_pairs.png")
    for _ in range(4):
        if "showing=true" not in st().get("menu", ""):
            break
        key("back", 0.8)
    sh("settings delete secure lumen_quick_menu")


if __name__ == "__main__":
    main()
    print("two wide walk%s: %s" % (" (%s)" % LOCALE if LOCALE else "", "PASS" if not FAILS else "FAIL %d" % len(FAILS)))
    sys.exit(1 if FAILS else 0)
