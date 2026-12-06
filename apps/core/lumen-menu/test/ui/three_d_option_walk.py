#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Key walk of a Lumen 3D option on an emulator (test APK of test/ui/build.sh with MenuWalkActivity, never a projector),
remote keys through adb: Turn off Original frame rate in 3D (--option native_fps, the default: picture.native_fps_off_3d,
the Z9X and RS 20, the X50 Ultra, Ultra Max, RS30 Ultra Max and the TITANs) or Turn off rainbow reduction in 3D
(--option anti_rbe: picture.anti_rbe_off_3d, the models with 3D and the rainbow reduction row).

    python3 three_d_option_walk.py SERIAL PACKAGE TREE [--option native_fps|anti_rbe] [--absent] [--shot FILE]
                                                        (adb from $ADB; TREE: the assembled app of build.sh)

The stand-in adapter (MenuWalkActivity extra echo) answers the option as the family adapters do (a switch, off first,
a write read back). Checks, on All settings > Picture: the option is listed with its label right under the 3D option
before it (Turn off DBLE in 3D, or Turn off Original frame rate in 3D where the model has it; only that row's note
between); it reads off (stock); DOWN reaches it; OK turns it on, the focus stays on it; OK turns it off again, the focus
stays; BACK closes the menu. --absent: a model without the option (MIRA: no original frame and no rainbow reduction;
the Z9X: no rainbow reduction): Picture has no such row. The labels are the app's strings of the language set. One
PASS/FAIL line per check, exit 1 on any failure.
"""
import os
import subprocess
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import rbe_mode_walk as w  # noqa: E402  (the same adb, state and string helpers)

# the option: its row, its label, the 3D options it may stand under (the nearest one the model has)
OPTIONS = {
    "native_fps": ("picture.native_fps_off_3d", "lumen_m_native_fps_off_3d", ("picture.dble_off_3d",)),
    "anti_rbe": ("picture.anti_rbe_off_3d", "lumen_m_anti_rbe_off_3d", ("picture.native_fps_off_3d", "picture.dble_off_3d")),
}
OPTION = sys.argv[sys.argv.index("--option") + 1] if "--option" in sys.argv else "native_fps"
ROW, LABEL, ABOVE = OPTIONS[OPTION]


def shot(path):
    with open(path, "wb") as o:
        o.write(subprocess.run([w.ADB, "-s", w.SERIAL, "exec-out", "screencap", "-p"], capture_output=True).stdout)


def main(out, absent):
    st = w.strings()
    label = st.get(LABEL)
    w.check("the app has the option's text", bool(label), label)
    w.sh("am force-stop " + w.PKG)
    w.sh("input keyevent 3")
    time.sleep(1)
    w.sh("am start -n %s/%s --es section page:picture --es echo %s" % (w.PKG, w.ACT, ",".join(r + "=off" for r in (ROW,) + ABOVE)))
    time.sleep(4)
    s = w.state()
    w.check("All settings opens on Picture", "showing=true" in s["menu"], s["menu"])
    rows = s["rows"]
    titles = [w.title(r) for r in rows]
    if absent:
        w.check("Picture has no " + ROW + " row", label not in titles and ROW not in s["all"], titles)
        if out:
            shot(out)
        w.key("back", 1.2)
        return
    at = titles.index(label) if label in titles else -1
    w.check("Picture lists the option with its label", at >= 0, titles)
    above = next((w.title(s["all"][a]) for a in ABOVE if a in s["all"] and w.title(s["all"][a]) in titles
                  and w.title(s["all"][a])), "")
    td = titles.index(above) if above else -1
    w.check("the option stands right under the 3D option before it (" + above + ", only its note rows between)",
            0 <= td < at and all(t == "" and "TextRow" in r for t, r in zip(titles[td + 1:at], rows[td + 1:at])),
            (above, titles))
    w.check("the option reads off (stock)", w.field(s["all"].get(ROW), "checked") == "false", s["all"].get(ROW))
    w.check("DOWN reaches the option", w.walk_to(label, 60), w.state()["focus"])
    if out:                                    # the option focused, the 3D option before it above it
        shot(out)
    w.key("ok", 1.8)
    s = w.state()
    w.check("OK turns the option on", w.field(s["all"].get(ROW), "checked") == "true", s["all"].get(ROW))
    w.check("the focus stays on the option", w.title(s["focus"]) == label, s["focus"])
    if out:                                    # on, focus moved up: the unfocused look of the row switched on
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
    print("%s walk: %s" % (ROW, "PASS" if not w.FAILS else "FAIL %d" % len(w.FAILS)))
    sys.exit(1 if w.FAILS else 0)
