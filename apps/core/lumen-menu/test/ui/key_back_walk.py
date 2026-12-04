#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""BACK on a place a remote key opened closes the menu at once, on an EMULATOR (test APK of test/ui/build.sh with
WALK=QuickWalkActivity, never a projector). TITAN Noir Max user (beta19): "the quick settings buttons 1-4 work, but BACK
has to be pressed twice to close the menu, BACK returns to the main menu first"; and "the settings button goes straight
into Picture > Brightness". Stock newsettings SettingTreeCell.pageBack closes the settings window when its stack holds
the one page an outside caller opened (a remote key, a custom key's function); a page the user opens from there goes
back to it first. The owner (2026-12-03): the settings button opens the quick menu as on X50 and Z9X.

    python3 key_back_walk.py SERIAL PACKAGE [--locale TAG] [--iris] [--shots DIR]

The remote keys are handed to the menu as the projector app's receivers do (QuickWalkActivity KEY_ACTION: a key action
of the stock custom keys through MenuRequest.place, or the place a picture or keystone key opens, MenuRequest.key).
Checks, from a closed menu and from the card: each key action (3D, Professional settings, game, and iris with --iris:
only a model with an iris row) and the picture and keystone keys open their page and ONE BACK closes the menu (and it
stays closed); a page the user opens from the key's page goes back to it, the next BACK closes (the first row of the
page that opens a menu page: a row that opens another app's screen, as Professional settings on Z9X, or a question is
passed over); the card's side (LEFT, RIGHT in a right-to-left language) from the key's popup goes to the card, a popup
opened from there goes back to the card; a Home tile's place (no key) still goes back to the card first; keys pressed in
quick succession right after a key's page opened all take effect; the settings button opens the card on a fresh install.
One PASS/FAIL line per check, exit 1 on any failure.
"""
import json
import os
import re
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
A = sys.argv[1:]
LOCALE = next((A[i + 1] for i, a in enumerate(A) if a == "--locale"), "en-US")
IRIS = "--iris" in A
# a right-to-left language puts the card on the right of a popup: RIGHT goes back to it (the card's own rows keep LEFT and
# RIGHT, quick_walk.card_go)
RTL = LOCALE.split("-")[0] in ("ar", "fa", "he", "iw", "ur")
TO_CARD = "right" if RTL else "left"
sys.argv = [sys.argv[0], A[0], A[1], "-", "-"] + (["--shots", A[A.index("--shots") + 1]] if "--shots" in A else [])
import quick_walk as q  # noqa: E402  (the shared key and dump helpers)

THREE_D, PICTURE = "picture.3d", "picture"
ACT = "org.lumen.projector.action."
# (name, how the receiver hands it on): a key action of the stock custom keys (the TITAN keys 1-4 can be given these),
# the X50 family's picture key (TITAN / X50 remote PICTURE_MODE, RS30 PICTURE_MODE: the picture popup) and keystone key
KEYS = [("3D action", ("act", ACT + "QUICK_3D")), ("Professional settings action", ("act", ACT + "PICTURE_PRO")),
        ("iris action", ("act", ACT + "IRIS")), ("game action", ("act", ACT + "GAME_MODE")),
        ("picture key", ("place", "key:picture")), ("keystone key", ("place", "key:keystone"))]
if not IRIS:                                                   # no iris row on the model (Z9X): no iris place
    KEYS = [k for k in KEYS if k[0] != "iris action"]


def seed():
    items = [{"id": "theme", "as": "round"}, {"id": "edit", "as": "round"}, {"id": "general", "as": "round"},
             {"id": PICTURE, "as": "wide"}, {"id": THREE_D, "as": "small"}]
    return json.dumps({"v": 1, "density": "tiles", "items": items, "seen": []}, separators=(",", ":"))


def send(how, wait=1.8):
    kind, value = how
    q.sh("am broadcast -a org.lumen.menu.walk.KEY_ACTION -p %s --es %s %s" % (q.PKG, kind, value))
    time.sleep(wait)


def depth(s):
    m = re.search(r"depth=(\d+)", s.get("menu", ""))
    return int(m.group(1)) if m else None


def showing(s):
    return "showing=true" in s.get("menu", "")


def wait_card():
    for _ in range(10):
        if showing(q.st()):
            return
        time.sleep(0.8)


def restart(clear=False):
    q.sh("am force-stop " + q.PKG)
    if clear:
        q.sh("pm clear %s" % q.PKG)                            # a fresh install: no choice of the settings button stored
        q.sh("pm grant %s android.permission.WRITE_SECURE_SETTINGS" % q.PKG)
        q.sh("cmd locale set-app-locales %s --locales %s" % (q.PKG, LOCALE))
    q.sh("settings put secure lumen_quick_menu '%s'" % seed())
    q.open_menu()
    wait_card()


def focus_key(s):
    m = re.search(r"key=(\S+)", s.get("focus", ""))
    return m.group(1) if m else None


def closes(tag, s0):
    """One BACK on the key's page closes the menu, and it stays closed."""
    q.key("back", 1.4)
    s = q.st()
    q.check(tag + ": ONE BACK closes the menu", not showing(s), (s0.get("menu"), s0.get("page"), s.get("menu"), s.get("page")))
    time.sleep(1.2)
    q.check(tag + ": the menu stays closed", not showing(q.st()), q.st().get("menu"))


def key_case(tag, how, start):
    restart()
    if start == "closed":
        q.close_menu()
        q.check("%s from %s: the menu is closed first" % (tag, start), not showing(q.st()), q.st().get("menu"))
    else:
        q.check("%s from %s: the card shows first" % (tag, start), showing(q.st()) and depth(q.st()) == 1, q.st().get("menu"))
    send(how)
    s = q.st()
    q.shot("%s_%s.png" % (re.sub(r"\W+", "_", tag), start))
    q.check("%s from %s: its page shows" % (tag, start), showing(s) and (depth(s) or 0) >= 2, (s.get("menu"), s.get("page")))
    closes("%s from %s" % (tag, start), s)


def deeper():
    """A page the user opens from the key's page: BACK goes back to the key's page, the next BACK closes."""
    restart()
    q.close_menu()
    send(("act", ACT + "PICTURE_PRO"))
    s = q.st()
    entry = depth(s) or 0
    q.check("deeper: the Professional settings page shows", showing(s) and entry >= 2, (s.get("menu"), s.get("page")))
    found, tried = False, []
    for _ in range(40):                                       # the first row that opens a menu page above this one
        s = q.st()
        f = s.get("focus", "")
        if "class=NavRow" in f and focus_key(s) not in tried:
            tried.append(focus_key(s))
            q.key("ok", 1.6)
            s = q.st()
            if not showing(s) or depth(s) != entry:
                found = True
                break
            if s.get("focus", "") != f:                       # a question or a sheet of the page: not a page
                break
        q.key("down", 0.5)
        if q.st().get("focus", "") == f:                      # the end of the page
            break
    q.check("deeper: the page has a row that opens a page of its own", found, (tried, q.st().get("focus")))
    if not found:
        q.close_menu()
        return
    q.check("deeper: OK opens that page above the key's page", showing(s) and depth(s) == entry + 1,
            (entry, tried[-1], s.get("menu"), s.get("page")))
    q.key("back", 1.4)
    s = q.st()
    q.check("deeper: BACK goes back to the key's page", showing(s) and depth(s) == entry, (entry, s.get("menu"), s.get("page")))
    closes("deeper: the next BACK", s)


def left_to_card():
    """The card's side (LEFT, RTL: RIGHT) from the key's popup goes to the card; from there the menu is the user's own
    (BACK goes up one level)."""
    restart()
    q.close_menu()
    send(("act", ACT + "QUICK_3D"))
    s = q.st()
    q.check("left: the 3D window shows", showing(s) and depth(s) == 2, s.get("menu"))
    q.key(TO_CARD, 1.4)
    s = q.st()
    q.check("left: %s goes to the card" % TO_CARD.upper(), showing(s) and depth(s) == 1, s.get("menu"))
    q.check("left: the focus goes to the picture tile", q.card_go(PICTURE), (q.st().get("cell"), q.st().get("cardrows")))
    q.key("ok", 1.6)
    s = q.st()
    q.check("left: OK on the picture tile opens its popup", showing(s) and depth(s) == 2, s.get("menu"))
    q.key("back", 1.4)
    s = q.st()
    q.check("left: BACK from that popup goes back to the card", showing(s) and depth(s) == 1, s.get("menu"))
    q.key("back", 1.4)
    q.check("left: BACK on the card closes", not showing(q.st()), q.st().get("menu"))


def home_tile():
    """A Home tile's place carries no key: BACK still goes back to the card first."""
    restart()
    q.close_menu()
    send(("place", PICTURE))
    s = q.st()
    q.check("home tile: the picture popup shows", showing(s) and depth(s) == 2, s.get("menu"))
    q.key("back", 1.4)
    s = q.st()
    q.check("home tile: BACK goes back to the card", showing(s) and depth(s) == 1, s.get("menu"))
    q.close_menu()


def burst():
    """Keys pressed in quick succession (one `input keyevent` with several codes: tens of ms apart) right after a key's
    page opened and inside it all take effect, none is dropped (beta19 user: "key presses must be repeated several
    times until recognised, e.g. BACK inside the menus")."""
    restart()
    q.close_menu()
    send(("act", ACT + "PICTURE_PRO"), 0.25)                 # BACK at once, the page still coming in
    q.key("back", 1.6)
    q.check("burst: BACK right after the key closes the menu", not showing(q.st()), q.st().get("menu"))
    send(("act", ACT + "PICTURE_PRO"))
    f0 = q.st().get("focus")
    q.key("down", 0.8)
    q.key("down", 0.8)
    f2 = q.st().get("focus")
    q.key("up", 0.8)
    q.key("up", 0.8)
    q.check("burst: two slow DOWN move the focus and two UP bring it back", f2 != f0 and q.st().get("focus") == f0,
            (f0, f2, q.st().get("focus")))
    q.sh("input keyevent 20 20")
    time.sleep(1.2)
    q.check("burst: two quick DOWN move the focus as far as two slow ones", q.st().get("focus") == f2,
            (f2, q.st().get("focus")))
    q.sh("input keyevent 19 19 4")
    time.sleep(1.6)
    q.check("burst: quick UP UP BACK: the menu is closed", not showing(q.st()), (q.st().get("menu"), q.st().get("focus")))


def gear_card():
    """The settings button on a fresh install opens the card (2026-12-03: as on X50 and Z9X), not All settings."""
    restart(clear=True)
    q.close_menu()
    send(("act", "gear"), 2.2)
    s = q.st()
    q.shot("gear_fresh.png")
    q.check("settings button: a fresh install opens the quick menu card", showing(s) and depth(s) == 1, (s.get("menu"), s.get("page")))
    q.key("back", 1.4)
    q.check("settings button: BACK closes the card", not showing(q.st()), q.st().get("menu"))


def main():
    q.sh("am force-stop " + q.PKG)
    q.sh("pm grant %s android.permission.WRITE_SECURE_SETTINGS" % q.PKG)
    q.sh("cmd locale set-app-locales %s --locales %s" % (q.PKG, LOCALE))
    q.sh("settings put global lumen_walk_hide ''")
    q.sh("settings delete global lumen_walk_async_read")
    gear_card()
    for tag, how in KEYS:
        for start in ("closed", "card"):
            key_case(tag, how, start)
    deeper()
    burst()
    left_to_card()
    home_tile()
    q.sh("settings delete secure lumen_quick_menu")
    q.sh("am force-stop " + q.PKG)
    print("key back walk (%s): %d failed" % (LOCALE, len(q.FAILS)))
    return 1 if q.FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
