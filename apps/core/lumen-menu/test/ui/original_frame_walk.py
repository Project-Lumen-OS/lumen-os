#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Key walk of the Original frame of motion compensation on a TITAN (picture.memc, the X50 family adapter's
X50PictureRows.original) on an EMULATOR (test APK of test/ui/build.sh with MenuWalkActivity, never a projector), remote
keys through adb. an earlier change: the TITAN v1.2.99 offers the Original frame too, with the stock timing step after it.

    python3 original_frame_walk.py SERIAL PACKAGE TREE [--firmware v1.3.38|v1.2.99] [--refused imax|video] [--shot FILE]
                                                        (adb from $ADB; TREE: the assembled app of build.sh)

The stand-in adapter (MenuWalkActivity extras echo, echo_toast) answers the row as the X50 family adapter does on that
firmware: v1.3.38 (real_cinema_mode 1) and v1.2.99 with the timing taken answer the pick done; --refused (v1.2.99, the
vendor refused setOutputTiming(6)) answers it done with the stock toast (imax: lumen_m_original_imax, video:
lumen_m_original_video). Checks, with the menu opened on Picture, DOWN to
Professional settings, OK, DOWN to the motion row: it lists five options (Original frame the
last) and reads High; RIGHT gives the Original frame on the row and on the projector with the focus
kept; the toast text of the language shows only after a refused timing step; LEFT gives High again with no toast; BACK
closes the menu. One PASS/FAIL line per check, exit 1 on any failure.
"""
import os
import re
import subprocess
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import rbe_mode_walk as w  # noqa: E402  (the same adb, state and string helpers)

ROW = "picture.memc"
A = sys.argv
FIRMWARE = A[A.index("--firmware") + 1] if "--firmware" in A else "v1.3.38"
REFUSED = A[A.index("--refused") + 1] if "--refused" in A else None
SHOT = A[A.index("--shot") + 1] if "--shot" in A else None
TOAST = {"imax": "lumen_m_original_imax", "video": "lumen_m_original_video"}


def notes():
    return [l.strip()[len("walk.note "):] for l in w.sh("dumpsys activity %s/%s" % (w.PKG, w.ACT)).splitlines()
            if l.strip().startswith("walk.note ")]


def echo():
    m = re.search(r"walk\.echo f=%s v=(\S*)" % re.escape(ROW), w.sh("dumpsys activity %s/%s" % (w.PKG, w.ACT)))
    return m.group(1) if m else None


def idx(s):
    v = w.field(s["all"].get(ROW, ""), "index")
    return int(v) if v is not None else None


def settle(want, limit=6.0):
    end = time.time() + limit
    while True:
        s = w.state()
        if idx(s) == want or time.time() > end:
            return s
        time.sleep(0.4)


def shot(path):
    with open(path, "wb") as o:
        o.write(subprocess.run([w.ADB, "-s", w.SERIAL, "exec-out", "screencap", "-p"], capture_output=True).stdout)


def main():
    st = w.strings()
    want = {"row": st.get("lumen_m_panel_memc"), "original": st.get("lumen_m_memc_original"),
            "page": st.get("lumen_m_picture_settings")}
    toast = st.get(TOAST[REFUSED]) if REFUSED else None
    w.check("the app has the row and option texts" + (" and the toast" if REFUSED else ""),
            all(want.values()) and (toast if REFUSED else True), (want, toast))
    w.sh("am force-stop " + w.PKG)
    w.sh("input keyevent 3")
    time.sleep(1)
    extra = "--es echo %s=high" % ROW
    if REFUSED:
        extra += " --es echo_toast %s=original:%s" % (ROW, TOAST[REFUSED])
    w.sh("am start -n %s/%s --es section page:picture %s" % (w.PKG, w.ACT, extra))
    time.sleep(4)
    s = w.state()
    w.check("All settings opens on Picture", "showing=true" in s["menu"], s["menu"])
    w.check("DOWN reaches " + str(want["page"]), w.walk_to(want["page"]), w.state()["focus"])
    w.key("ok", 2.0)
    s = w.state()
    w.check("OK opens the page", (want["page"] or "?") in s["menu"], s["menu"])
    w.check("DOWN reaches the motion row", w.walk_to(want["row"], 60), w.state()["focus"])
    s = w.state()
    row = s["all"].get(ROW, "")
    w.check("the motion row is a choice of five", "class=ChoiceRow" in row and w.field(row, "count") == "5", row)
    w.check("it reads High (the stand-in's value)", idx(s) == 3, row)
    before = len(notes())
    w.key("right", 2.2)
    s = settle(4)
    w.check("RIGHT: the Original frame on the row (the last of the five)", idx(s) == 4, s["all"].get(ROW))
    w.check("RIGHT: the Original frame on the projector", echo() == "original", echo())
    w.check("the focus stays on the motion row", w.title(s["focus"]) == want["row"], s["focus"])
    time.sleep(0.6)
    got = notes()[before:]
    if REFUSED:
        w.check("%s %s, timing refused: the stock toast '%s'" % ("TITAN", FIRMWARE, toast), got == [toast], got)
    else:
        w.check("%s %s: no toast" % ("TITAN", FIRMWARE), got == [], got)
    if SHOT:
        shot(SHOT)
    before = len(notes())
    w.key("left", 2.2)
    s = settle(3)
    w.check("LEFT: High again on the row and the projector, no toast", idx(s) == 3 and echo() == "high"
            and notes()[before:] == [], (s["all"].get(ROW), echo(), notes()[before:]))
    for _ in range(6):
        if "showing=true" not in w.state()["menu"]:
            break
        w.key("back", 1.2)
    w.check("BACK closes the menu", "showing=true" not in w.state()["menu"], w.state()["menu"])


if __name__ == "__main__":
    main()
    print("original frame walk %s%s: %s" % (FIRMWARE, " refused " + REFUSED if REFUSED else "",
                                           "PASS" if not w.FAILS else "FAIL %d" % len(w.FAILS)))
    sys.exit(1 if w.FAILS else 0)
