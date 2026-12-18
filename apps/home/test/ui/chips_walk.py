#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Home's input chips say what the one HDMI port state says (emulator only, never a projector): the fake port app of
apps/core/lumen-hdmiports/test/ui/build_fake.sh answers as org.lumen.tvinput's hdmi_state provider, Home builds its
chips from it (InputSource: our ports from the provider alone) and dumps them (`lumen.chips` of dumpsys activity).

Replays a tester's X50 Ultra beta24 of 2026-11-30 (an LG soundbar on eARC HDMI 1, the Box R 4K Plus asleep on HDMI 2, a
CEC adapter that only listens on HDMI 3: Home said "Not connected" on HDMI 1 and 3, the HDMI page "Connected"), then
the other states, in English, Russian and Arabic, with a screenshot of each language into OUT.

    python3 chips_walk.py SERIAL GSI [OUT]   (adb from $ADB; Home and the fake port app installed, Home the HOME app)"""
import glob
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
SERIAL, GSI = sys.argv[1], sys.argv[2]
OUT = sys.argv[3] if len(sys.argv) > 3 else None
FAKE = "org.lumen.hdmiports.fake"
HOME = "org.lumen.home"
FAILS = []


def sh(cmd, timeout=40):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True,
                          timeout=timeout).stdout.replace("\r", "")


def check(name, ok, detail=None):
    print(("PASS " if ok else "FAIL ") + name + ("" if ok or detail is None else "  (" + str(detail)[:300] + ")"))
    if not ok:
        FAILS.append(name)
    return ok


def words(locale_dir):
    """The shared state words of one language (lumen-common-strings, as HdmiPorts.words resolves them)."""
    out = {}
    for f in glob.glob(os.path.join(GSI, "apps/core/lumen-common-strings/res", locale_dir, "*.xml")):
        for n, v in re.findall(r'<string name="(lumen_(?:connected|not_connected|asleep|no_signal))">([^<]*)</string>',
                               open(f, encoding="utf-8").read()):
            out[n] = v.replace("\\'", "'")
    return out


def chips():
    t = sh("dumpsys activity %s/.HomeActivity" % HOME)
    m = re.search(r"lumen\.chips n=\d+ (.*)", t)
    if not m:
        return []
    return [c.split("|") for c in m.group(1).strip().split(";") if c and c != "more"]


def fake(port, state=None, title=None):
    a = "am broadcast -n %s/.FakePortsReceiver --ei port %d" % (FAKE, port)
    if state:
        a += " --es state " + state
    if title is not None:
        a += " --es title '%s'" % title
    sh(a)


def wait_chip(i, want, secs=10.0):
    """The chip i as [title, line, on|off] once it equals want (Home reloads on the provider's announcement)."""
    end = time.time() + secs
    got = None
    while time.time() < end:
        c = chips()
        got = c[i] if i < len(c) else None
        if got == want:
            return got
        time.sleep(0.5)
    return got


def home(locale):
    sh("cmd locale set-app-locales %s --user 0 --locales %s" % (HOME, locale))
    sh("am force-stop " + HOME)
    sh("am start -W -n %s/.HomeActivity" % HOME)
    time.sleep(6)


def x50():
    """a tester's X50 ports at 19:31 as the HDMI app now reports them (PortRule names the eARC port after the bar)."""
    fake(1, "on", "LG WOWCAST")
    fake(2, "asleep", "Box R 4K Plus")
    fake(3, "on", "")


def shot(name):
    if not OUT:
        return
    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(subprocess.run([ADB, "-s", SERIAL, "exec-out", "screencap -p"], capture_output=True, timeout=40).stdout)


def walk(locale, d):
    w = words(d)
    on, off, asleep, nosig = w["lumen_connected"], w["lumen_not_connected"], w["lumen_asleep"], w["lumen_no_signal"]
    tag = "[%s] " % locale
    x50()
    home(locale)
    check(tag + "X50 HDMI 1 (eARC soundbar): its CEC name, not greyed",
          wait_chip(0, ["HDMI 1 (ARC)", "LG WOWCAST", "on"]) == ["HDMI 1 (ARC)", "LG WOWCAST", "on"], chips())
    check(tag + "X50 HDMI 2 (box asleep): its CEC name", wait_chip(1, ["HDMI 2", "Box R 4K Plus", "on"])
          == ["HDMI 2", "Box R 4K Plus", "on"], chips())
    check(tag + "X50 HDMI 3 (+5V, no CEC): %s" % on, wait_chip(2, ["HDMI 3", on, "on"]) == ["HDMI 3", on, "on"],
          chips())
    check(tag + "no chip says %s" % off, all(c[1] != off for c in chips()), chips())
    shot("x50_%s" % locale.split("-")[0])
    fake(1, title="")
    check(tag + "HDMI 1 without a name (an HDMI app before the soundbar rule): %s" % on,
          wait_chip(0, ["HDMI 1 (ARC)", on, "on"]) == ["HDMI 1 (ARC)", on, "on"], chips())
    fake(3, "no_signal")
    check(tag + "HDMI 3 +5V without a picture: %s" % nosig, wait_chip(2, ["HDMI 3", nosig, "on"])
          == ["HDMI 3", nosig, "on"], chips())
    fake(2, "asleep", "")
    check(tag + "HDMI 2 asleep without a name: %s" % asleep, wait_chip(1, ["HDMI 2", asleep, "on"])
          == ["HDMI 2", asleep, "on"], chips())
    fake(3, "disconnected")
    check(tag + "HDMI 3 unplugged: %s and greyed" % off, wait_chip(2, ["HDMI 3", off, "off"])
          == ["HDMI 3", off, "off"], chips())
    fake(1, "disconnected", "LG WOWCAST")
    check(tag + "HDMI 1 unplugged: %s, no stale name" % off, wait_chip(0, ["HDMI 1 (ARC)", off, "off"])
          == ["HDMI 1 (ARC)", off, "off"], chips())
    shot("states_%s" % locale.split("-")[0])


def main():
    sh("am force-stop " + FAKE)
    for locale, d in (("en-US", "values"), ("ru-RU", "values-ru"), ("ar", "values-ar")):
        walk(locale, d)
    sh("cmd locale set-app-locales %s --user 0 --locales ''" % HOME)
    x50()
    print("chips_walk: %s" % ("PASS" if not FAILS else "FAIL %d" % len(FAILS)))
    return 1 if FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
