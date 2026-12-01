#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Key walk of the page Picture on every input (InputPictures over InputCopy: Same settings on all inputs, Copy to all
inputs, Undo copy; rule 2.0, off = stock) on an emulator (test APK of test/ui/build.sh with MenuWalkActivity,
never a projector), remote keys through adb.

    python3 inputs_walk.py SERIAL PACKAGE TREE [--shots DIR]   (adb from $ADB; TREE: the assembled app of build.sh,
                                                                its strings are the labels)

The stand-in adapter (MenuWalkActivity extras echo, format, input) answers the picture mode, the colour temperature
and the picture sliders as an adapter does, the signal is SDR on HDMI 1. Checks, from All settings > Picture (through
Picture settings where the model's page has it): the page row is listed with its label and opens the page; the switch
is off (stock), Copy to all inputs is there and Undo copy is hidden; OK on Copy asks first (the title, the question
naming this mode and the signal type, OK and Cancel, the focus on Cancel) and Cancel changes nothing; OK there copies:
Undo copy shows; OK on Undo asks, OK there hides it again; OK on the switch asks first and OK there turns it on; OK
again turns it off at once; BACK closes. The labels are the app's strings of the language set. --shots DIR: the page,
the copy question and the switch question as PNG. One PASS/FAIL line per check, exit 1 on any failure."""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = os.environ.get("ADB", "adb")
SERIAL, PKG, TREE = sys.argv[1], sys.argv[2], sys.argv[3]
SHOTS = sys.argv[sys.argv.index("--shots") + 1] if "--shots" in sys.argv else None
ACT = "org.lumen.menu.walk.MenuWalkActivity"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
PAGE, SAME, COPY, UNDO = "picture.inputs", "picture.inputs.same", "picture.inputs.copy", "picture.inputs.undo"
ECHO = "picture.mode,picture.color_temp,picture.memc,picture.pq.brightness=50,picture.pq.contrast=50"
FAILS = []


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True, timeout=40).stdout.replace("\r", "")


def key(n, wait=0.8):
    sh("input keyevent %d" % KEY[n])
    time.sleep(wait)


def state():
    s = {"rows": [], "all": {}, "menu": "", "focus": ""}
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


def text(line):
    m = re.search(r" text=(.*?)(?: checked=| index=| known=| desc=|$)", line or "")
    return m.group(1).strip() if m else ""


def page_title(s):
    m = re.search(r" page=(.*)$", s["menu"])
    return m.group(1).strip() if m else ""


def lang():
    m = re.search(r"\[([a-z]{2})", sh("cmd locale get-app-locales %s" % PKG))
    return m.group(1) if m else ""


def strings():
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
                        out[e.get("name")] = "".join(e.itertext()).replace("\\'", "'").replace('\\"', '"')
    for _ in range(4):
        out = {k: out.get(v[8:], v) if v.startswith("@string/") else v for k, v in out.items()}
    return out


def walk_to(t, limit=45):
    for _ in range(limit):
        if title(state()["focus"]) == t:
            return True
        key("down", 0.45)
    return title(state()["focus"]) == t


def shot(name):
    if not SHOTS:
        return
    os.makedirs(SHOTS, exist_ok=True)
    with open(os.path.join(SHOTS, name + ".png"), "wb") as o:
        o.write(subprocess.run([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"], capture_output=True).stdout)


def asks(st, what, template):
    """The question page: its title, the message of the template with the mode and the format, OK, Cancel focused."""
    s = state()
    rows = s["rows"]
    rx = "^" + re.escape(template).replace(re.escape("%1$s"), ".+").replace(re.escape("%2$s"), ".+") + "$"
    msg = text(rows[0]) if rows else ""
    check(what + ": the question opens with its title", page_title(s) == st[TITLES[what]], (s["menu"], st[TITLES[what]]))
    check(what + ": the message names the mode and the signal type", re.match(rx, msg) is not None
          and "()" not in msg, (msg, template))
    check(what + ": OK and Cancel, the focus on Cancel", len(rows) == 3 and title(s["focus"]) == st["lumen_m_cancel"],
          (rows, s["focus"]))
    return s


TITLES = {"copy": "lumen_m_inputs_copy", "undo": "lumen_m_inputs_undo", "switch": "lumen_m_inputs"}


def main():
    st = strings()
    need = ["lumen_m_inputs", "lumen_m_inputs_same", "lumen_m_inputs_copy", "lumen_m_inputs_undo", "lumen_m_inputs_copy_ask",
            "lumen_m_inputs_undo_ask", "lumen_m_inputs_same_ask", "lumen_m_cancel", "lumen_turn_on"]
    check("the app has the labels", all(st.get(n) for n in need), [n for n in need if not st.get(n)])
    sh("am force-stop " + PKG)
    sh("run-as %s rm -f shared_prefs/lumen_input_pictures.xml" % PKG)
    sh("input keyevent 3")
    time.sleep(1)
    sh("am start -n %s/%s --es section page:picture --es echo %s --es format SDR --ei input 1" % (PKG, ACT, ECHO))
    time.sleep(4)
    s = state()
    check("All settings opens on Picture", "showing=true" in s["menu"] and "depth=0" not in s["menu"], s["menu"])
    row = s["all"].get(PAGE, "")
    check("the page row is listed with its label", title(row) == st["lumen_m_inputs"], (row, st["lumen_m_inputs"]))
    settings = title(s["all"].get("picture.settings", ""))
    if settings:                                       # the X50 family, RS30, MIRA, AURA 3: inside Picture settings
        check("DOWN reaches Picture settings", walk_to(settings), state()["focus"])
        key("ok", 1.5)
    check("DOWN reaches the page row", walk_to(st["lumen_m_inputs"]), state()["focus"])
    key("ok", 1.5)
    s = state()
    check("OK opens the page", page_title(s) == st["lumen_m_inputs"], s["menu"])
    same, copy, undo = s["all"].get(SAME, ""), s["all"].get(COPY, ""), s["all"].get(UNDO, "")
    check("the switch is off (stock)", title(same) == st["lumen_m_inputs_same"] and field(same, "checked") == "false", same)
    check("Copy to all inputs is there", title(copy) == st["lumen_m_inputs_copy"] and field(copy, "vis") == "true", copy)
    check("Undo copy is hidden without a copy", field(undo, "vis") == "false", undo)
    shot("page")

    check("DOWN reaches Copy to all inputs", walk_to(st["lumen_m_inputs_copy"]), state()["focus"])
    key("ok", 1.5)
    asks(st, "copy", st["lumen_m_inputs_copy_ask"])
    shot("copy_ask")
    key("ok", 1.5)                                     # Cancel
    s = state()
    check("Cancel: back on the page, Undo still hidden", page_title(s) == st["lumen_m_inputs"]
          and field(s["all"].get(UNDO), "vis") == "false", (s["menu"], s["all"].get(UNDO)))
    walk_to(st["lumen_m_inputs_copy"])
    key("ok", 1.5)
    key("up", 0.6)
    check("UP reaches OK", title(state()["focus"]) == st["lumen_m_inputs_copy"], state()["focus"])
    key("ok", 2.5)
    s = state()
    check("OK copies: Undo copy shows", page_title(s) == st["lumen_m_inputs"] and field(s["all"].get(UNDO), "vis") == "true",
          (s["menu"], s["all"].get(UNDO)))
    shot("page_undo")

    check("DOWN reaches Undo copy", walk_to(st["lumen_m_inputs_undo"]), state()["focus"])
    key("ok", 1.5)
    asks(st, "undo", st["lumen_m_inputs_undo_ask"])
    key("up", 0.6)
    key("ok", 2.5)
    s = state()
    check("OK undoes: Undo copy hidden again", field(s["all"].get(UNDO), "vis") == "false", s["all"].get(UNDO))

    for _ in range(4):
        key("up", 0.4)
    check("UP reaches the switch", title(state()["focus"]) == st["lumen_m_inputs_same"], state()["focus"])
    key("ok", 1.5)
    asks(st, "switch", st["lumen_m_inputs_same_ask"])
    s = state()
    check("the switch question's OK says Turn on", title(s["rows"][1]) == st["lumen_turn_on"] if len(s["rows"]) > 1 else False,
          s["rows"])
    shot("same_ask")
    key("up", 0.6)
    key("ok", 2.5)
    s = state()
    check("OK turns the switch on", field(s["all"].get(SAME), "checked") == "true", s["all"].get(SAME))
    if title(s["focus"]) != st["lumen_m_inputs_same"]:
        walk_to(st["lumen_m_inputs_same"])
    key("ok", 1.5)
    s = state()
    check("OK again turns it off at once (no question)", page_title(s) == st["lumen_m_inputs"]
          and field(s["all"].get(SAME), "checked") == "false", (s["menu"], s["all"].get(SAME)))
    for _ in range(7):
        if "showing=true" not in state()["menu"]:
            break
        key("back", 1.2)
    check("BACK closes the menu", "showing=true" not in state()["menu"], state()["menu"])


if __name__ == "__main__":
    main()
    print("inputs walk: %s" % ("PASS" if not FAILS else "FAIL %d" % len(FAILS)))
    sys.exit(1 if FAILS else 0)
