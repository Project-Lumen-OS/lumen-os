#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Key walk of the picture sliders (All settings > Picture: brightness, contrast, saturation, sharpness) on an emulator
(test APK of test/ui/build.sh with MenuWalkActivity, never a projector), remote keys through adb.

    python3 pq_walk.py SERIAL PACKAGE [--refuse]   (adb from $ADB)

Z9X HB G0130, 2026-11-30: the sharpness went 50 -> 13, then the brightness moved and the sharpness showed 50 again.
The HB adapter's gate checked the slider item itself (implemented() names the picture.pq row), so every slider step was
refused without a word, nothing reached the projector, and the menu kept the stepped value under the finger until
another row's read-back showed the device's 50. The stand-in adapter (MenuWalkActivity extras rows_gate, echo,
echo_refuse) answers as the adapters do: implemented() names rows only, a write is let through by
ProjectorFeatures.offers, stored and read back 150 ms later.
Checks (default): the four sliders read 50; on Sharpness (the X50 family: Picture > Professional settings) 7 single
LEFT steps (each its own commit) and 30 fast ones (one commit) give 13 on the row and on the device; UP reaches
Brightness, LEFT gives 49 on the row and the device while the
Sharpness row and the device keep 13; a contrast step (another read-back) keeps 13; BACK closes.
--refuse: the device refuses the sharpness (echo_refuse): after one LEFT step and after five more the row shows the
device's 50 at once (a step the device did not take, ChoiceStep.forget / MenuController.forgetSlide), the device
keeps 50; the brightness still takes 49 and the Sharpness row stays 50.
One PASS/FAIL line per check, exit 1 on any failure."""
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
SERIAL, PKG = sys.argv[1], sys.argv[2]
REFUSE = "--refuse" in sys.argv
ACT = "org.lumen.menu.walk.MenuWalkActivity"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
PQ = ["brightness", "contrast", "saturation", "sharpness"]
FAILS = []


def sh(cmd):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True, timeout=60).stdout.replace("\r", "")


def key(n, wait=0.8, times=1):
    sh("input keyevent " + " ".join([str(KEY[n])] * times))
    time.sleep(wait)


def state():
    s = {"all": {}, "echo": {}, "menu": "", "focus": ""}
    for line in sh("dumpsys activity %s/%s" % (PKG, ACT)).splitlines():
        line = line.strip()
        for k in ("menu", "focus"):
            if line.startswith("walk.%s " % k):
                s[k] = line
        m = re.match(r"walk\.all f=(\S+) (.*)$", line)
        if m:
            s["all"][m.group(1)] = m.group(2)
        m = re.match(r"walk\.echo f=(\S+) v=(\S*)$", line)
        if m:
            s["echo"][m.group(1)] = m.group(2)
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


def row(s, item):
    return s["all"].get("picture.pq." + item, "")


def shown(s, item):
    """The value the row draws (None while unknown)."""
    r = row(s, item)
    return field(r, "value") if field(r, "known") == "true" else None


def dev(s, item):
    return s["echo"].get("picture.pq." + item)


def walk_to(t, limit=40, k="down", via=None):
    """Move the focus with key k until the row titled t has it; on a page that holds the sliders one level down (the
    X50 family: Picture > Professional settings) OK on the row titled via opens it on the way."""
    for _ in range(limit):
        f = title(state()["focus"])
        if f == t:
            return True
        if via and f == via:
            key("ok", 1.5)
            via = None
            continue
        key(k, 0.5)
    return title(state()["focus"]) == t


def main():
    sh("am force-stop " + PKG)
    sh("input keyevent 3")
    time.sleep(1)
    echo = ",".join("picture.pq.%s=50" % i for i in PQ)
    extra = "--es echo %s --ez rows_gate true" % echo
    if REFUSE:
        extra += " --es echo_refuse picture.pq.sharpness"
    sh("am start -n %s/%s --es section page:picture %s" % (PKG, ACT, extra))
    time.sleep(4)
    s = state()
    check("All settings opens on Picture", "showing=true" in s["menu"] and "depth=0" not in s["menu"], s["menu"])
    check("the four sliders read 50 from the device", all(shown(s, i) == "50" for i in PQ), [row(s, i) for i in PQ])
    tb, tc, ts = title(row(s, "brightness")), title(row(s, "contrast")), title(row(s, "sharpness"))
    check("DOWN reaches Sharpness", walk_to(ts, via=title(s["all"].get("picture.settings")) or None), state()["focus"])
    if REFUSE:
        key("left", 1.5)
        s = state()
        check("a refused step: the row shows the device's 50 at once", shown(s, "sharpness") == "50" and dev(s, "sharpness") == "50",
              (row(s, "sharpness"), dev(s, "sharpness")))
        for _ in range(5):
            key("left", 0.7)
        time.sleep(0.8)
        s = state()
        check("five more refused steps: the row shows 50, the device keeps 50",
              shown(s, "sharpness") == "50" and dev(s, "sharpness") == "50", (row(s, "sharpness"), dev(s, "sharpness")))
        check("the focus stays on Sharpness", title(s["focus"]) == ts, s["focus"])
    else:
        for _ in range(7):                              # one commit each (200 ms after the step)
            key("left", 0.7)
        key("left", 1.5, times=30)                      # fast: one commit with the final value
        s = state()
        check("37 steps: Sharpness 13 on the row", shown(s, "sharpness") == "13", row(s, "sharpness"))
        check("37 steps: Sharpness 13 on the device", dev(s, "sharpness") == "13", s["echo"])
    check("UP reaches Brightness", walk_to(tb, limit=6, k="up"), state()["focus"])
    key("left", 1.5)
    s = state()
    want = "50" if REFUSE else "13"
    check("Brightness 49 on the row and the device", shown(s, "brightness") == "49" and dev(s, "brightness") == "49",
          (row(s, "brightness"), dev(s, "brightness")))
    check("after the brightness: Sharpness %s on the row and the device" % want,
          shown(s, "sharpness") == want and dev(s, "sharpness") == want, (row(s, "sharpness"), dev(s, "sharpness")))
    check("DOWN reaches Contrast", walk_to(tc, limit=4), state()["focus"])
    key("right", 1.5)
    s = state()
    check("Contrast 51, the next read-back keeps Sharpness %s and Brightness 49" % want,
          shown(s, "contrast") == "51" and dev(s, "contrast") == "51" and shown(s, "sharpness") == want
          and dev(s, "sharpness") == want and shown(s, "brightness") == "49", ([row(s, i) for i in PQ], s["echo"]))
    for _ in range(8):
        if "showing=true" not in state()["menu"]:
            break
        key("back", 1.2)
    check("BACK closes the menu", "showing=true" not in state()["menu"], state()["menu"])


if __name__ == "__main__":
    main()
    print("picture slider walk%s: %s" % (" (refused)" if REFUSE else "", "PASS" if not FAILS else "FAIL %d" % len(FAILS)))
    sys.exit(1 if FAILS else 0)
