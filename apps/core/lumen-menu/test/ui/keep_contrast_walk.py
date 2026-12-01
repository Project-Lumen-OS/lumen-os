#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Key walk of the Lumen option Same contrast and DBLE everywhere (picture.keep_contrast, MT9681 family) on an emulator (test
APK of test/ui/build.sh with MenuWalkActivity, never a projector), remote keys through adb.

    python3 keep_contrast_walk.py SERIAL PACKAGE TREE [--shot FILE]   (adb from $ADB; TREE: the assembled app of
                                                                     build.sh, its strings are the labels)

The stand-in adapter (MenuWalkActivity extra echo) answers the option as the X50 family adapter does (a switch, off
first, a write read back). Checks, from All settings > Picture: DOWN reaches Professional settings and OK opens it; the
page lists the option with its label after the contrast rows, and right under it the note row with the app's text
(one value everywhere: SDR and HDR, every picture mode and every input); the option reads off (stock); DOWN reaches it;
OK turns it on, the focus stays on it; OK turns it off again, the focus stays; BACK leaves the page and BACK closes the
menu. The labels are the app's strings of the language set. One PASS/FAIL line per check, exit 1 on any failure.
"""
import os
import subprocess
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import rbe_mode_walk as w  # noqa: E402  (the same adb, state and string helpers)

ROW, PAGE = "picture.keep_contrast", "picture.settings"
CONTRAST = ("picture.local_contrast", "picture.dynamic_contrast", "picture.ai_contrast", "picture.db_page",
            "picture.dynamic_black", "picture.black_tuning")


def main(shot):
    st = w.strings()
    want = {"row": st.get("lumen_m_keep_contrast"), "note": st.get("lumen_m_keep_contrast_note"),
            "page": st.get("lumen_m_picture_settings")}
    w.check("the app has the option, its note and the page label", all(want.values()), want)
    w.sh("am force-stop " + w.PKG)
    w.sh("input keyevent 3")
    time.sleep(1)
    w.sh("am start -n %s/%s --es section page:picture --es echo %s=off" % (w.PKG, w.ACT, ROW))
    time.sleep(4)
    s = w.state()
    w.check("All settings opens on Picture", "showing=true" in s["menu"], s["menu"])
    w.check("DOWN reaches " + str(want["page"]), w.walk_to(want["page"]), w.state()["focus"])
    w.key("ok", 2.0)
    s = w.state()
    w.check("OK opens the page", (want["page"] or "?") in s["menu"], s["menu"])
    rows = s["rows"]
    titles = [w.title(r) for r in rows]
    at = titles.index(want["row"]) if want["row"] in titles else -1
    w.check("the page lists the option with its label", at >= 0, titles)
    note = rows[at + 1] if 0 <= at < len(rows) - 1 else ""
    w.check("the note row right under it carries the app's text", "TextRow" in note and want["note"] in note, note)
    labels = [w.title(s["all"].get(f, "")) for f in CONTRAST if f in s["all"]]
    w.check("the option stands after the contrast rows of the page", at >= 0 and all(
        t in titles and titles.index(t) < at for t in labels if t), (labels, titles))
    w.check("the option reads off (stock)", w.field(s["all"].get(ROW), "checked") == "false", s["all"].get(ROW))
    w.check("DOWN reaches the option", w.walk_to(want["row"], 60), w.state()["focus"])
    if shot:                                   # the option focused, its note under it
        with open(shot, "wb") as o:
            o.write(subprocess.run([w.ADB, "-s", w.SERIAL, "exec-out", "screencap", "-p"], capture_output=True).stdout)
    w.key("ok", 1.8)
    s = w.state()
    w.check("OK turns the option on", w.field(s["all"].get(ROW), "checked") == "true", s["all"].get(ROW))
    w.check("the focus stays on the option", w.title(s["focus"]) == want["row"], s["focus"])
    if shot:                                   # on, focus moved off the row: the unfocused look of the row and note
        w.key("up", 0.8)
        with open(shot.replace(".png", "_on.png"), "wb") as o:
            o.write(subprocess.run([w.ADB, "-s", w.SERIAL, "exec-out", "screencap", "-p"], capture_output=True).stdout)
        w.key("down", 0.8)
    w.key("ok", 1.8)
    s = w.state()
    w.check("OK turns the option off again", w.field(s["all"].get(ROW), "checked") == "false", s["all"].get(ROW))
    w.check("the focus stays on the option", w.title(s["focus"]) == want["row"], s["focus"])
    w.key("back", 1.5)
    s = w.state()
    w.check("BACK leaves the page", (want["page"] or "?") not in s["menu"] or "showing=false" in s["menu"], s["menu"])
    for _ in range(6):
        if "showing=true" not in w.state()["menu"]:
            break
        w.key("back", 1.2)
    w.check("BACK closes the menu", "showing=true" not in w.state()["menu"], w.state()["menu"])


if __name__ == "__main__":
    main(sys.argv[sys.argv.index("--shot") + 1] if "--shot" in sys.argv else None)
    print("keep contrast walk: %s" % ("PASS" if not w.FAILS else "FAIL %d" % len(w.FAILS)))
    sys.exit(1 if w.FAILS else 0)
