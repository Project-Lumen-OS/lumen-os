#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Key walk of the Lumen option Allow original frame rate in game mode (game.native_fps: the X50 Ultra, Ultra Max,
RS30 Ultra Max and the TITANs with the Original frame) on an emulator (test APK of test/ui/build.sh with
MenuWalkActivity, never a projector), remote keys through adb.

    python3 game_native_fps_walk.py SERIAL PACKAGE TREE [--absent] [--shot FILE]   (adb from $ADB; TREE: the
                                                                                    assembled app of build.sh)

The stand-in adapter (MenuWalkActivity extra echo) answers the option as the family adapter does (a switch, off first,
a write read back). Checks, on the Game page (opened on Allow picture mode in game mode): the option is listed with
its label right under Allow picture mode in game mode (only that row's note between); it reads off (stock); DOWN
reaches it; OK turns it on, the focus stays on it; OK turns it off again, the focus stays; BACK closes the menu.
--absent: a model whose motion row has no Original frame (the gmpf line, MIRA): the Game page has no such row. The
labels are the app's strings of the language set. One PASS/FAIL line per check, exit 1 on any failure.
"""
import os
import subprocess
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import rbe_mode_walk as w  # noqa: E402  (the same adb, state and string helpers)

ROW, FREE = "game.native_fps", "game.picture_free"


def shot(path):
    with open(path, "wb") as o:
        o.write(subprocess.run([w.ADB, "-s", w.SERIAL, "exec-out", "screencap", "-p"], capture_output=True).stdout)


def main(out, absent):
    st = w.strings()
    label = st.get("lumen_m_game_native_fps")
    w.check("the app has the option's text", bool(label), label)
    w.sh("am force-stop " + w.PKG)
    w.sh("input keyevent 3")
    time.sleep(1)
    w.sh("am start -n %s/%s --es section row:%s --es echo %s=off,%s=off" % (w.PKG, w.ACT, FREE, ROW, FREE))
    time.sleep(4)
    s = w.state()
    for _ in range(8):                       # a cold first start builds the menu and focuses a row later
        if w.title(s["focus"]):
            break
        time.sleep(1)
        s = w.state()
    w.check("All settings opens on the Game page", "showing=true" in s["menu"], s["menu"])
    rows = s["rows"]
    titles = [w.title(r) for r in rows]
    if absent:
        w.check("the Game page has no Allow original frame rate in game mode row",
                label not in titles and ROW not in s["all"], titles)
        if out:
            shot(out)
        w.key("back", 1.2)
        return
    at = titles.index(label) if label in titles else -1
    w.check("the Game page lists the option with its label", at >= 0, titles)
    free = w.title(s["all"].get(FREE, ""))
    tf = titles.index(free) if free and free in titles else -1
    w.check("the option stands right under Allow picture mode in game mode (" + free + ", only its note rows between)",
            0 <= tf < at and all(t == "" and "TextRow" in r for t, r in zip(titles[tf + 1:at], rows[tf + 1:at])),
            (free, titles))
    w.check("the option reads off (stock)", w.field(s["all"].get(ROW), "checked") == "false", s["all"].get(ROW))
    w.check("DOWN reaches the option", w.walk_to(label, 60), w.state()["focus"])
    if out:                                  # the option focused, Allow picture mode in game mode above it
        shot(out)
    w.key("ok", 1.8)
    s = w.state()
    w.check("OK turns the option on", w.field(s["all"].get(ROW), "checked") == "true", s["all"].get(ROW))
    w.check("the focus stays on the option", w.title(s["focus"]) == label, s["focus"])
    if out:                                  # on, focus moved up: the unfocused look of the row switched on
        w.key("up", 0.8)
        shot(out.replace(".png", "_on.png"))
        w.key("down", 0.8)
    w.key("ok", 1.8)
    s = w.state()
    w.check("OK turns the option off again", w.field(s["all"].get(ROW), "checked") == "false", s["all"].get(ROW))
    w.check("the focus stays on the option", w.title(s["focus"]) == label, s["focus"])
    for _ in range(6):
        if "showing=true" not in w.state()["menu"]:
            break
        w.key("back", 1.2)
    w.check("BACK closes the menu", "showing=true" not in w.state()["menu"], w.state()["menu"])


if __name__ == "__main__":
    main(sys.argv[sys.argv.index("--shot") + 1] if "--shot" in sys.argv else None, "--absent" in sys.argv)
    print("original frame rate in game mode walk: %s" % ("PASS" if not w.FAILS else "FAIL %d" % len(w.FAILS)))
    sys.exit(1 if w.FAILS else 0)
