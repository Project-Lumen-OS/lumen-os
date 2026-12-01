#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The iris of the quick menu in every look on an EMULATOR (test APK of test/ui/build.sh with WALK=QuickWalkActivity,
never a projector), for a model with a lens iris (X50 family, TITAN, RS30). A tester saw nothing when he pressed OK
on the iris put on the card as a circle or a tile, while the brightness opens its panel in every look: OK on the iris
in a tile look must show its setting beside the card (the row of the picture page alone, as the brightness shows its
panel) and change nothing by itself; LEFT / RIGHT there step the iris, BACK comes back to the tile. The slider look
keeps its inline slider.

    python3 iris_tile_walk.py SERIAL PACKAGE [--locale TAG] [--shots DIR]

--locale sets the app's language first (en-US when absent). One PASS/FAIL line per check, exit 1 on any failure."""
import json
import os
import re
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
A = sys.argv[1:]
LOCALE = next((A[i + 1] for i, a in enumerate(A) if a == "--locale"), "en-US")
sys.argv = [sys.argv[0], A[0], A[1], "-", "-"] + (["--shots", A[A.index("--shots") + 1]] if "--shots" in A else [])
import quick_walk as q  # noqa: E402  (the shared key and dump helpers)

IRIS, LAMP = "picture.iris", "lamp"
LOOKS = ["round", "small", "wide"]                           # circle, tile, wide tile (the editor's names)


def seed(look):
    """A card with the iris and the brightness in one look (the pinned circles kept), the menu as the editor stores it."""
    items = [{"id": "theme", "as": "round"}, {"id": "edit", "as": "round"}, {"id": "general", "as": "round"},
             {"id": IRIS, "as": look}, {"id": LAMP, "as": look}]
    return json.dumps({"v": 1, "density": "tiles", "items": items, "seen": []}, separators=(",", ":"))


def iris_sets(s):
    return re.findall(r"picture\.iris=(\w+)", s.get("sets", ""))


def depth(s):
    m = re.search(r"depth=(\d+)", s.get("menu", ""))
    return int(m.group(1)) if m else None


def row_title(text):
    """The title of a row as the dump prints it (ChoiceRow title=... enabled=...)."""
    m = re.search(r"ChoiceRow title=(.*?) enabled=", text or "")
    return m.group(1) if m else None


def row_text(text):
    """The value a choice row shows, as the dump prints it last (text=...)."""
    m = re.findall(r" text=(.*?)(?= \w+=|$)", text or "")
    return m[-1] if m else None


def open_card():
    """Opens the card and waits until it shows (a cold start in another language can take longer)."""
    q.open_menu()
    for _ in range(10):
        if "showing=true" in q.st().get("menu", ""):
            return
        time.sleep(0.8)


def restart(look):
    q.sh("am force-stop " + q.PKG)
    q.sh("settings put secure lumen_quick_menu '%s'" % seed(look))
    open_card()


def tile_look(look):
    restart(look)
    s = q.st()
    q.check("%s: the iris and the brightness are on the card" % look, q.tile(s, IRIS) is not None
            and q.tile(s, LAMP) is not None, (s.get("cardrows"), sorted(s["tiles"])))
    row = s["watch"].get(IRIS, "")
    title = row_title(row)
    q.check("%s: the picture page has its iris row, open now" % look, "ChoiceRow" in row and "enabled=true" in row, row)
    before = iris_sets(s)
    q.check("%s: the focus goes to the iris" % look, q.card_go(IRIS), (s.get("cell"), s.get("cardrows")))
    q.key("ok", 1.6)
    s = q.st()
    q.shot("iris_%s.png" % look)
    q.check("%s: OK on the iris shows its setting beside the card (a panel, not nothing)" % look, depth(s) == 2,
            (s.get("menu"), s.get("page")))
    q.check("%s: the iris row itself has the focus there" % look, "class=ChoiceRow" in s.get("focus", "")
            and title is not None and row_title(s.get("focus")) == title, (s.get("focus"), title))
    q.check("%s: OK alone changes no iris (no blind step)" % look, iris_sets(s) == before, (before, s.get("sets")))
    q.check("%s: no adjustment strip instead" % look, "active=false" in s.get("adjust", ""), s.get("adjust"))
    shown = row_text(s.get("focus"))
    q.key("right", 1.4)
    s = q.st()
    if iris_sets(s) == before:                                 # a mirrored page steps the other way
        q.key("left", 1.4)
        s = q.st()
    after = iris_sets(s)
    q.check("%s: one step there sends one iris value" % look, len(after) == len(before) + 1, (before, s.get("sets")))
    now = row_text(s.get("focus"))
    q.check("%s: the row shows the new value" % look, now not in (None, "null", shown), (shown, now))
    q.shot("iris_%s_step.png" % look)
    q.key("back", 1.2)
    s = q.st()
    t = q.tile(s, IRIS)
    q.check("%s: BACK goes back to the iris on the card" % look, depth(s) == 1 and t is not None and t["focused"] == "true",
            (s.get("menu"), t))
    if look == "wide":
        q.check("wide: the tile shows the value of its row", t is not None and t["value"] == now, (t, now))
    q.close_menu()
    open_card()
    s = q.st()
    q.check("%s: the focus goes to the brightness" % look, q.card_go(LAMP), s.get("cardrows"))
    q.key("ok", 1.6)
    s = q.st()
    q.shot("lamp_%s.png" % look)
    q.check("%s: OK on the brightness opens its panel too (the same behaviour)" % look, depth(s) == 2, s.get("menu"))
    q.close_menu()


def slider_look():
    q.sh("am force-stop " + q.PKG)
    q.sh("settings delete secure lumen_quick_menu")            # layout D: the iris slider under the brightness
    open_card()
    s = q.st()
    before = iris_sets(s)
    q.check("slider: the iris slider is on the card", any(IRIS in r for r in s["grid"]), s.get("cardrows"))
    q.check("slider: the focus goes to the iris slider", q.card_go(IRIS), s.get("cardrows"))
    q.shot("iris_slider.png")
    q.key("right", 1.4)
    s = q.st()
    if iris_sets(s) == before:
        q.key("left", 1.4)
        s = q.st()
    q.check("slider: the slider steps the iris in place", len(iris_sets(s)) == len(before) + 1 and depth(s) == 1,
            (before, s.get("sets"), s.get("menu")))
    q.close_menu()


def main():
    q.sh("am force-stop " + q.PKG)
    q.sh("pm grant %s android.permission.WRITE_SECURE_SETTINGS" % q.PKG)
    q.sh("cmd locale set-app-locales %s --locales %s" % (q.PKG, LOCALE))
    q.sh("settings put global lumen_walk_hide ''")
    q.sh("settings put global lumen_walk_watch %s" % IRIS)
    for look in LOOKS:
        tile_look(look)
    slider_look()
    q.sh("settings delete secure lumen_quick_menu")
    print("iris tile walk (%s): %d failed" % (LOCALE, len(q.FAILS)))
    return 1 if q.FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
