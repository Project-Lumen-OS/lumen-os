#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Key walk of the TITAN rainbow reduction mode (stock dianahy* picture_anti_rbe_entrance: the switch, then the
Standard and Enhanced cells, shown only while the switch is on, Enhanced greyed in the Boost brightness) on an
emulator (test APK of test/ui/build.sh with MenuWalkActivity, never a projector), remote keys through adb.

    python3 rbe_mode_walk.py SERIAL PACKAGE TREE [--boost] [--shot FILE]   (adb from $ADB; TREE: the assembled app
                                                                           of build.sh, its strings are the labels)

The stand-in adapter (MenuWalkActivity extras echo, echo_hide, echo_grey) answers the two rows as the X50 family
adapter does (X50PictureRows: the mode hidden while rainbow reduction is off; --boost: Enhanced closed by the device),
and the colour range row after them answers too (a row the focus can reach below them).
Checks, on All settings > Picture: the switch is off and both mode rows are hidden; DOWN from the switch skips them; OK
turns the switch on and both rows show with the read mode checked; DOWN reaches Standard; without Boost DOWN reaches
Enhanced and OK checks it (Standard unchecked), OK on Standard puts it back; with Boost Enhanced stays listed, grey,
unchecked and the focus skips it; OK on the switch hides both rows again with the focus kept on the switch; the row
labels are the app's strings of the language set (Arabic: the quick panel keeps its rows left to right by design,
QpdPanel, and sits on the right); BACK closes.
One PASS/FAIL line per check, exit 1 on any failure."""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = os.environ.get("ADB", "adb")
SERIAL, PKG, TREE = sys.argv[1], sys.argv[2], sys.argv[3]
BOOST = "--boost" in sys.argv
SHOT = sys.argv[sys.argv.index("--shot") + 1] if "--shot" in sys.argv else None
ACT = "org.lumen.menu.walk.MenuWalkActivity"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
SW, MODE, NEXT = "picture.anti_rbe", "picture.anti_rbe_mode", "hdmi.range"   # NEXT: the first row after them
FAILS = []


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True, timeout=40).stdout.replace("\r", "")


def key(n, wait=0.8):
    sh("input keyevent %d" % KEY[n])
    time.sleep(wait)


def state():
    s = {"rows": [], "all": {}, "radio": {}, "menu": "", "focus": ""}
    for line in sh("dumpsys activity %s/%s" % (PKG, ACT)).splitlines():
        line = line.strip()
        for k in ("menu", "focus"):
            if line.startswith("walk.%s " % k):
                s[k] = line
        if line.startswith("walk.row "):
            s["rows"].append(line)
        m = re.match(r"walk\.all f=(\S+) (.*)$", line)
        if m:
            s["all"][m.group(1)] = m.group(2)
        m = re.match(r"walk\.radio f=(\S+) i=(\d+) (.*)$", line)
        if m:
            s["radio"].setdefault(m.group(1), []).append(m.group(3))
    return s


def check(name, ok, detail: object = ""):
    print(("PASS " if ok else "FAIL ") + name + ("" if ok or not detail else "  (" + str(detail)[:400] + ")"))
    if not ok:
        FAILS.append(name)
    return ok


def field(line, name):
    m = re.search(r"(?:^| )%s=(\S+)" % name, line or "")
    return m.group(1) if m else None


def title(line):
    m = re.search(r" title=(.*?)(?: value=| text=| checked=| index=| known=| desc=|$)", line or "")
    return m.group(1).strip() if m else ""


def lang():
    """The language set for the app (cmd locale set-app-locales), e.g. 'ru', or '' for the system one."""
    m = re.search(r"\[([a-z]{2})", sh("cmd locale get-app-locales %s" % PKG))
    return m.group(1) if m else ""


def strings():
    """name -> text of the app's strings in the language set (every res folder of the assembled tree, values-<lang>
    over values)."""
    dirs = {"values": [], "values-" + lang(): []}
    for root, ds, _ in os.walk(TREE):
        for d in ds:
            if d in dirs:
                dirs[d].append(os.path.join(root, d))
    out = {}
    for d in ("values", "values-" + lang()):
        for path in sorted(dirs[d]):
            for f in sorted(os.listdir(path)):
                if f.endswith(".xml"):
                    for e in ET.parse(os.path.join(path, f)).getroot().iter("string"):
                        out[e.get("name")] = "".join(e.itertext()).replace("\\'", "'")
    for _ in range(4):
        out = {k: out.get(v[8:], v) if v.startswith("@string/") else v for k, v in out.items()}
    return out


def walk_to(t, limit=40):
    for _ in range(limit):
        if title(state()["focus"]) == t:
            return True
        key("down", 0.5)
    return title(state()["focus"]) == t


def main():
    st = strings()
    want = {"sw": st.get("lumen_m_anti_rbe"), "std": st.get("lumen_m_panel_pm_standard"), "enh": st.get("lumen_m_anti_rbe_enhanced")}
    check("the app has the three labels", all(want.values()), want)
    sh("am force-stop " + PKG)
    sh("input keyevent 3")
    time.sleep(1)
    extra = "--es echo %s=off,%s=standard,%s --es echo_hide %s:%s" % (SW, MODE, NEXT, MODE, SW)
    if BOOST:
        extra += " --es echo_grey '%s|enhanced'" % MODE
    sh("am start -n %s/%s --es section page:picture %s" % (PKG, ACT, extra))
    time.sleep(4)
    s = state()
    check("All settings opens on Picture", "showing=true" in s["menu"] and "depth=0" not in s["menu"], s["menu"])
    sw = s["all"].get(SW, "")
    radio = s["radio"].get(MODE, [])
    check("the switch row is listed with its label", title(sw) == want["sw"], (sw, want["sw"]))
    check("the mode is two radio rows: Standard, Enhanced", [title(r) for r in radio] == [want["std"], want["enh"]],
          [title(r) for r in radio])
    check("rainbow reduction off: switch unchecked, both mode rows hidden", field(sw, "checked") == "false"
          and len(radio) == 2 and all(field(r, "vis") == "false" for r in radio), (sw, radio))
    check("DOWN reaches the switch", walk_to(want["sw"]), state()["focus"])
    key("down", 0.6)
    f = title(state()["focus"])
    nxt = title(s["all"].get(NEXT))
    check("DOWN from the switch skips the hidden mode rows to " + nxt, f == nxt and nxt != "", (f, nxt))
    key("up", 0.6)
    check("UP is back on the switch", title(state()["focus"]) == want["sw"], state()["focus"])
    key("ok", 1.8)
    s = state()
    radio = s["radio"].get(MODE, [])
    check("OK turns rainbow reduction on", field(s["all"].get(SW), "checked") == "true", s["all"].get(SW))
    check("the focus stays on the switch", title(s["focus"]) == want["sw"], s["focus"])
    check("both mode rows show, Standard checked", len(radio) == 2 and all(field(r, "vis") == "true" for r in radio)
          and field(radio[0], "checked") == "true" and field(radio[1], "checked") == "false", radio)
    check("Enhanced is %s" % ("grey (closed in Boost)" if BOOST else "open"),
          len(radio) == 2 and field(radio[1], "on") == ("false" if BOOST else "true"), radio)
    key("down", 0.6)
    check("DOWN reaches Standard", title(state()["focus"]) == want["std"], state()["focus"])
    if SHOT:                                         # the switch and both mode rows on screen
        with open(SHOT, "wb") as o:
            o.write(subprocess.run([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"], capture_output=True).stdout)
    key("down", 0.6)
    s = state()
    if BOOST:
        check("DOWN skips the grey Enhanced", title(s["focus"]) == title(s["all"].get(NEXT)), s["focus"])
        radio = s["radio"].get(MODE, [])
        check("Enhanced stays listed, grey and unchecked", len(radio) == 2 and field(radio[1], "vis") == "true"
              and field(radio[1], "on") == "false" and field(radio[1], "checked") == "false", radio)
        key("up", 0.6)
    else:
        check("DOWN reaches Enhanced", title(s["focus"]) == want["enh"], s["focus"])
        key("ok", 1.8)
        s = state()
        radio = s["radio"].get(MODE, [])
        check("OK on Enhanced checks it, Standard unchecked", len(radio) == 2 and field(radio[1], "checked") == "true"
              and field(radio[0], "checked") == "false", radio)
        check("the focus stays on Enhanced", title(s["focus"]) == want["enh"], s["focus"])
        key("up", 0.6)
        key("ok", 1.8)
        radio = state()["radio"].get(MODE, [])
        check("OK on Standard puts it back", len(radio) == 2 and field(radio[0], "checked") == "true"
              and field(radio[1], "checked") == "false", radio)
    check("back on Standard", title(state()["focus"]) == want["std"], state()["focus"])
    key("up", 0.6)
    check("UP reaches the switch", title(state()["focus"]) == want["sw"], state()["focus"])
    key("ok", 1.8)
    s = state()
    radio = s["radio"].get(MODE, [])
    check("OK turns rainbow reduction off, both mode rows hidden again", field(s["all"].get(SW), "checked") == "false"
          and len(radio) == 2 and all(field(r, "vis") == "false" for r in radio), (s["all"].get(SW), radio))
    check("the focus stays on the switch", title(s["focus"]) == want["sw"], s["focus"])
    for _ in range(6):
        if "showing=true" not in state()["menu"]:
            break
        key("back", 1.2)
    check("BACK closes the menu", "showing=true" not in state()["menu"], state()["menu"])


if __name__ == "__main__":
    main()
    print("rainbow mode walk%s: %s" % (" (Boost)" if BOOST else "", "PASS" if not FAILS else "FAIL %d" % len(FAILS)))
    sys.exit(1 if FAILS else 0)
