#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The remote's 3D action opens the 3D window wherever the menu is, on an EMULATOR (test APK of test/ui/build.sh with
WALK=QuickWalkActivity, never a projector). A TITAN Noir Max user (beta18): "shortcut -> Professional settings, then
shortcut -> 3D: the quick settings hang on the 3D tile, the 3D menu is not opened". A key action that opens a place
while a page is beside the card takes the menu back to the card and pushes the new page in the same main thread turn:
the side panel then still played the fade out of the old page and the new page stayed invisible under it, with the
tile held and the keys going to rows nobody sees.

    python3 shortcut_3d_walk.py SERIAL PACKAGE [--locale TAG] [--shots DIR]

Each case starts from another menu state (closed, the card, the Professional settings page, the same page closed again,
the 3D window itself, the picture popup, the brightness bar, the settings key's place) and sends the 3D action as the
app's key receiver does (QuickWalkActivity.keyActions, the window stays in front). Then: the 3D window is the page shown
AND drawn (the side panel visible, not faded out), its tile is the held one, a 3D option has the focus, DOWN moves it,
opening sets no 3D mode, BACK closes the menu (the remote's key opened it, as stock; key_back_walk.py). The other way round too: the Professional settings action from
the 3D window shows its page. One PASS/FAIL line per check, exit 1 on any failure.
"""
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

THREE_D, PICTURE = "picture.3d", "picture"
ACT = "org.lumen.projector.action."
TITLE = {}                                                    # the 3D window's title, read from its own tile


def seed():
    """The card of the report: the pinned circles, the picture tile and the 3D tile."""
    items = [{"id": "theme", "as": "round"}, {"id": "edit", "as": "round"}, {"id": "general", "as": "round"},
             {"id": PICTURE, "as": "wide"}, {"id": THREE_D, "as": "small"}]
    return json.dumps({"v": 1, "density": "tiles", "items": items, "seen": []}, separators=(",", ":"))


def remote(action, wait=1.8):
    """A remote key action as the projector app's receiver passes it to the menu (the menu window stays in front)."""
    act = action if action == "gear" else ACT + action
    q.sh("am broadcast -a org.lumen.menu.walk.KEY_ACTION -p %s --es act %s" % (q.PKG, act))
    time.sleep(wait)


def depth(s):
    m = re.search(r"depth=(\d+)", s.get("menu", ""))
    return int(m.group(1)) if m else None


def popup(s):
    """The side panel as drawn (walk.popup): visible, alpha, held tile."""
    for line in s["raw"].splitlines():
        line = line.strip()
        if line.startswith("walk.popup "):
            return dict(re.findall(r"(\w+)=(\S+)", line[11:]))
    return {}


def drawn(s):
    p = popup(s)
    return p.get("visible") == "true" and p.get("shown") == "true" and float(p.get("alpha", "0")) > 0.99


def page(s):
    return s.get("page", "").replace("title=", "", 1)


def focus_title(s):
    m = re.search(r"title=(.*?) enabled=", s.get("focus", ""))
    return m.group(1) if m else None


def sets_3d(s):
    return re.findall(r"picture\.3d=(\w+)", s.get("sets", ""))


def showing(s):
    return "showing=true" in s.get("menu", "")


def wait_card():
    for _ in range(10):
        if showing(q.st()):
            return
        time.sleep(0.8)


def restart():
    q.sh("am force-stop " + q.PKG)
    q.sh("settings put secure lumen_quick_menu '%s'" % seed())
    q.open_menu()
    wait_card()


def three_d_window(tag, before, by_key=True):
    """The 3D window is open, drawn and takes the keys; BACK closes the menu when the remote's 3D action opened it (as
    stock, test/ui/key_back_walk.py), else (OK on its tile) BACK comes back to its tile."""
    s = q.st()
    q.shot("%s.png" % re.sub(r"\W+", "_", tag))
    q.check(tag + ": the 3D window is the page shown", showing(s) and depth(s) == 2
            and page(s) == TITLE.get("3d"), (s.get("menu"), s.get("page"), TITLE.get("3d")))
    q.check(tag + ": the 3D window is drawn beside the card (not faded out under it)", drawn(s), popup(s))
    q.check(tag + ": the 3D tile is the one held", popup(s).get("held") == THREE_D, popup(s))
    first = focus_title(s)
    q.check(tag + ": a 3D option has the focus", "class=CheckRow" in s.get("focus", "") and first is not None,
            s.get("focus"))
    q.check(tag + ": opening it sets no 3D mode", sets_3d(s) == before, (before, s.get("sets")))
    q.key("down", 0.9)
    s = q.st()
    q.check(tag + ": DOWN moves the focus to the next 3D option", "class=CheckRow" in s.get("focus", "")
            and focus_title(s) not in (None, first) and drawn(s), (first, s.get("focus"), popup(s)))
    q.key("back", 1.4)
    s = q.st()
    if by_key:
        q.check(tag + ": BACK closes the menu the 3D action opened (as stock)", not showing(s), s.get("menu"))
    else:
        t = q.tile(s, THREE_D)
        q.check(tag + ": BACK comes back to the 3D tile on the card", showing(s) and depth(s) == 1 and t is not None
                and t.get("focused") == "true", (s.get("menu"), t))
        q.check(tag + ": the side panel is gone after BACK", popup(s).get("visible") != "true", popup(s))
    q.check(tag + ": still no 3D mode set", sets_3d(s) == before, (before, s.get("sets")))


def reference():
    """OK on the 3D tile of a fresh card: the 3D window as the tile opens it (its title for the other cases)."""
    restart()
    s = q.st()
    q.check("tile: the 3D tile is on the card", q.tile(s, THREE_D) is not None, (s.get("cardrows"), sorted(s["tiles"])))
    q.check("tile: the focus goes to the 3D tile", q.card_go(THREE_D), s.get("cardrows"))
    before = sets_3d(q.st())
    q.key("ok", 1.8)
    s = q.st()
    TITLE["3d"] = page(s)
    q.check("tile: OK opens the 3D window", depth(s) == 2 and drawn(s), (s.get("menu"), popup(s)))
    three_d_window("tile", before, by_key=False)
    q.close_menu()


def case(tag, prepare):
    restart()
    q.close_menu()
    prepare()
    s = q.st()
    before = sets_3d(s)
    remote("QUICK_3D")
    three_d_window(tag, before)
    q.close_menu()


def pro_page():
    remote("PICTURE_PRO")
    s = q.st()
    q.check("pro: the Professional settings page shows first", showing(s) and (depth(s) or 0) >= 2 and drawn(s),
            (s.get("menu"), s.get("page"), popup(s)))


def pro_then_closed():
    pro_page()
    q.close_menu()
    q.check("pro, closed: the menu is closed before the 3D action", not showing(q.st()), q.st().get("menu"))


def card():
    q.open_menu()
    wait_card()
    q.check("card: the card shows first", showing(q.st()) and depth(q.st()) == 1, q.st().get("menu"))


def three_d_first():
    remote("QUICK_3D")
    s = q.st()
    q.check("3d twice: the 3D window shows first", depth(s) == 2 and drawn(s), (s.get("menu"), popup(s)))


def picture_popup():
    card()
    q.check("picture: the focus goes to the picture tile", q.card_go(PICTURE), q.st().get("cardrows"))
    q.key("ok", 1.6)
    s = q.st()
    q.check("picture: the picture popup shows first", depth(s) == 2 and drawn(s) and popup(s).get("held") == PICTURE,
            (s.get("menu"), popup(s)))


def brightness_bar():
    remote("BRIGHTNESS")
    q.check("bar: the brightness bar shows first", showing(q.st()), q.st().get("menu"))


def gear_place():
    remote("gear")
    q.check("gear: the settings key's place shows first", showing(q.st()), q.st().get("menu"))


def pro_from_3d():
    """The other way round: the Professional settings action while the 3D window shows draws its page."""
    restart()
    q.close_menu()
    remote("QUICK_3D")
    remote("PICTURE_PRO")
    s = q.st()
    q.shot("3d_then_pro.png")
    q.check("3d then pro: the Professional settings page is shown", showing(s) and (depth(s) or 0) >= 2
            and popup(s).get("held") != THREE_D,
            (s.get("menu"), s.get("page")))
    q.check("3d then pro: the Professional settings page is drawn (not faded out)", drawn(s), popup(s))
    q.check("3d then pro: a row of the page has the focus", "title=" in s.get("focus", ""), s.get("focus"))
    q.close_menu()


def no_pop_in():
    """After a key action brought the side panel back, a page change inside it slides the page and the panel does not
    pop in again (no blink on every BACK). Animations run 10 times slower here, so a pop-in is still on when read. The
    page change is the user's own (a row that opens a page of its own, then BACK to the key's page): BACK on the key's
    page itself closes the menu (key_back_walk.py)."""
    q.sh("settings put global animator_duration_scale 10")
    try:
        restart()
        q.close_menu()
        remote("QUICK_3D", 5.0)
        remote("PICTURE_PRO", 6.0)
        s = q.st()
        entry = depth(s) or 0
        q.check("slow: the Professional settings page is drawn", entry >= 3 and drawn(s), (s.get("menu"), popup(s)))
        for _ in range(30):                                    # a row of the page that opens a page of its own
            if "class=NavRow" in q.st().get("focus", ""):
                break
            q.key("down", 0.8)
        q.check("slow: the page has a row that opens a page of its own", "class=NavRow" in q.st().get("focus", ""),
                q.st().get("focus"))
        q.key("ok", 6.0)
        q.check("slow: OK opens that page in the side panel", depth(q.st()) == entry + 1, q.st().get("menu"))
        q.sh("input keyevent 4")                               # BACK: the key's page under it
        time.sleep(0.3)
        s = q.st()
        p = popup(s)
        q.check("slow: BACK inside the side panel slides the page, the panel does not pop in again",
                depth(s) == entry and drawn(s) and float(p.get("scale", "0")) > 0.999, (s.get("menu"), p))
    finally:
        q.sh("settings put global animator_duration_scale 1")
    q.close_menu()


def main():
    q.sh("am force-stop " + q.PKG)
    q.sh("pm grant %s android.permission.WRITE_SECURE_SETTINGS" % q.PKG)
    q.sh("cmd locale set-app-locales %s --locales %s" % (q.PKG, LOCALE))
    q.sh("settings put global lumen_walk_hide ''")
    q.sh("settings delete global lumen_walk_async_read")
    reference()
    case("closed", lambda: None)
    case("card", card)
    case("pro page", pro_page)                                 # the report: Professional settings, then 3D
    case("pro page closed", pro_then_closed)                   # the shortcut given another action in between
    case("3d twice", three_d_first)
    case("picture popup", picture_popup)
    case("brightness bar", brightness_bar)
    case("settings key", gear_place)
    pro_from_3d()
    no_pop_in()
    q.sh("settings delete secure lumen_quick_menu")
    q.sh("am force-stop " + q.PKG)
    print("shortcut 3d walk (%s): %d failed" % (LOCALE, len(q.FAILS)))
    return 1 if q.FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
