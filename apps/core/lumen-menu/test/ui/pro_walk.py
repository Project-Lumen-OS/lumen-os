#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The professional settings and iris places on an EMULATOR (test APK of test/ui/build.sh with WALK=QuickWalkActivity,
never a projector): the remote's Professional settings action (stock custom key 1010, image/mode_setting) opens the
professional settings page above the picture page, not the whole picture page; the iris action (stock 1009) focuses
the iris row; BACK on the page the action opened closes the menu, as stock (key_back_walk.py); a Professional settings
tile of the quick menu opens the same page.

    python3 pro_walk.py SERIAL PACKAGE PRO_ID [--iris] [--page] [--shots DIR]

PRO_ID is the model's page (picture.settings on the X50 family, picture.pro on Z9X, HB, Play 6). --page: the walk's
stand-in adapter builds that page in the menu (X50 family), else only its row is checked (a device page). --iris: the
model has an iris. One PASS/FAIL line per check, exit 1 on any failure."""
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
A = sys.argv[1:]
PRO = A[2]
IRIS = "--iris" in A
PAGE = "--page" in A
sys.argv = [sys.argv[0], A[0], A[1], "-", "-"] + (["--shots", A[A.index("--shots") + 1]] if "--shots" in A else [])
import quick_walk as q  # noqa: E402  (the shared key and dump helpers)

PRO_TITLE, PICTURE_TITLE, IRIS_TITLE = "Professional settings", "Picture", "Iris"
ACT = "org.lumen.projector.action."


def act(name):
    q.sh("am start -n %s/%s --es act %s%s" % (q.PKG, q.ACT, ACT, name))
    time.sleep(2.2)
    return q.st()


def page(s):
    return s.get("page", "").replace("title=", "", 1)


def main():
    q.sh("am force-stop " + q.PKG)
    q.sh("pm grant %s android.permission.WRITE_SECURE_SETTINGS" % q.PKG)
    q.sh("settings delete secure lumen_quick_menu")
    q.sh("settings put global lumen_walk_hide ''")
    q.open_menu()
    q.close_menu()
    s = act("PICTURE_PRO")
    q.shot("pro_action.png")
    if PAGE:
        q.check("Professional settings action: the professional settings page (stock image/mode_setting)",
                page(s) == PRO_TITLE, (s.get("page"), s.get("menu")))
        q.key("back", 1.2)
        s = q.st()
        q.check("BACK closes the menu the remote's action opened (as stock, key_back_walk.py)",
                "showing=true" not in s.get("menu", ""), (s.get("page"), s.get("menu")))
    else:
        q.check("Professional settings action: the picture page on the Professional settings row, not its first row",
                PRO_TITLE in s.get("focus", ""), (s.get("page"), s.get("focus")))
    q.close_menu()
    s = act("IRIS")
    q.shot("iris_action.png")
    if IRIS:
        q.check("Iris setting action: the iris row is focused", ("title=%s " % IRIS_TITLE) in s.get("focus", "") + " ",
                (s.get("page"), s.get("focus")))
    else:
        q.check("Iris setting action on a model without an iris: the card, nothing else", "depth=1" in s.get("menu", ""),
                (s.get("menu"), s.get("page")))
    q.close_menu()
    if PAGE:                                                     # the quick menu tile of the same page
        seed = ('{"v":1,"density":"tiles","items":[{"id":"theme","as":"round"},{"id":"edit","as":"round"},'
                '{"id":"general","as":"round"},{"id":"%s","as":"wide"}],"seen":[]}' % PRO)
        q.sh("am force-stop " + q.PKG)
        q.sh("settings put secure lumen_quick_menu '%s'" % seed)
        q.open_menu()
        q.check("the Professional settings tile is on the card", q.card_go(PRO), q.st().get("cardrows"))
        q.key("ok", 1.6)
        s = q.st()
        q.shot("pro_tile.png")
        q.check("the Professional settings tile opens the professional settings page", page(s) == PRO_TITLE,
                (s.get("page"), s.get("menu")))
        q.close_menu()
        q.sh("settings delete secure lumen_quick_menu")
    print("pro walk: %d failed" % len(q.FAILS))
    return 1 if q.FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
