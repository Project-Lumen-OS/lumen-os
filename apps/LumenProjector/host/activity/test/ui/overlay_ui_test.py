#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Developer overlays under the quick menu, key walk on an emulator (test APK of test/ui/build.sh, never a projector).
Every overlay (signal card, full signal panel, pinned signal card, sensor card, full sensor sheet, diagnostics sheet)
is opened, then the quick menu over it, and a virtual HID remote (the `hid` tool, so the keys pass the accessibility
key filter as a real remote's do) moves to the gear and presses OK: All settings must open. Also OK on another tile
opens its popup and BACK closes the menu with the overlay still on screen. Both menu hosts: an overlay window (Z9X,
HB, Play 6) and PanelActivity (X50 family). State from `dumpsys activity org.lumen.x50.projector/.OverlayWalkActivity`.
python3 overlay_ui_test.py SERIAL [--only host:case,...]   (adb from $ADB). PASS/FAIL lines, exit 1 on any failure."""
import json
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
SERIAL = sys.argv[1] if len(sys.argv) > 1 else "emulator-5554"
ONLY = set(sys.argv[sys.argv.index("--only") + 1].split(",")) if "--only" in sys.argv else None
PKG = "org.lumen.x50.projector"
ACT = PKG + "/.OverlayWalkActivity"
FILTER = PKG + "/org.lumen.remote.keys.KeyFilterService"
HID_USAGE = {"ok": 0x41, "up": 0x42, "down": 0x43, "left": 0x44, "right": 0x45, "back": 0x224}
HID_DESC = [0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x19, 0x00, 0x2A, 0x3C, 0x02, 0x15, 0x00, 0x26, 0x3C, 0x02,
            0x95, 0x01, 0x75, 0x10, 0x81, 0x00, 0xC0]
FAILS = []


def sh(cmd, timeout=40):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True,
                          timeout=timeout).stdout.replace("\r", "")


class Remote:
    """A virtual HID remote that stays plugged in (consumer page: 0x41 = DPAD_CENTER by Generic.kl)."""

    def __init__(self):
        self.p = subprocess.Popen([ADB, "-s", SERIAL, "shell", "hid", "-"], stdin=subprocess.PIPE,
                                  stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, text=True)
        self.send({"id": 3, "command": "register", "name": "Lumen overlay walk remote", "vid": 0x18d1, "pid": 0x7a13,
                   "bus": "usb", "descriptor": HID_DESC})
        time.sleep(2)

    def send(self, o):
        self.p.stdin.write(json.dumps(o) + "\n")
        self.p.stdin.flush()

    def tap(self, name, hold=0.08):
        u = HID_USAGE[name]
        self.send({"id": 3, "command": "report", "report": [u & 0xFF, u >> 8]})
        time.sleep(hold)
        self.send({"id": 3, "command": "report", "report": [0, 0]})
        time.sleep(0.7)


_REMOTE = []


def remote():
    if not _REMOTE:
        _REMOTE.append(Remote())
    return _REMOTE[0]


def fields(rest):
    out = {}
    parts = re.split(r"(?:^| )([a-zA-Z]+)=", rest)
    for i in range(1, len(parts) - 1, 2):
        out[parts[i]] = parts[i + 1]
    return out


def state():
    s = {"rows": []}
    for line in sh("dumpsys activity " + ACT).splitlines():
        line = line.strip()
        if line.startswith("walk.row "):
            s["rows"].append(line[len("walk.row "):].split(","))
        for tag in ("menu", "overlay", "keys"):
            if line.startswith("walk.%s " % tag):
                s[tag] = fields(line[len("walk.%s " % tag):])
    return s


def windows():
    """Overlay windows on screen, top first, with the one that has the input focus."""
    out = sh("dumpsys window windows")
    names = re.findall(r"Window #\d+ Window\{[0-9a-f]+ u0 ([^}]+)\}", out)
    focus = re.search(r"mCurrentFocus=Window\{[0-9a-f]+ u0 ([^}]+)\}", out)
    return names, focus.group(1) if focus else None


def check(name, ok, got=None):
    print(("PASS " if ok else "FAIL ") + name + ("" if ok else "  [got %s]" % (got,)), flush=True)
    if not ok:
        FAILS.append(name)
    return ok


def do(what, wait=1.5):
    sh("am start -n %s --es do %s" % (ACT, what))
    time.sleep(wait)


def start(host):
    sh("am force-stop " + PKG)
    sh("settings delete secure enabled_accessibility_services")
    time.sleep(0.5)
    sh("am start -n %s --es host %s" % (ACT, host))
    time.sleep(3)


def cell(rows, key):
    for r, row in enumerate(rows):
        if key in row:
            return r, row.index(key)
    return None


def focus_tile(key):
    """Moves the quick card's focus to the tile {@code key} with the remote, one step at a time toward its cell."""
    for _ in range(14):
        s = state()
        f = s.get("menu", {}).get("focus")
        if f == key:
            return True
        at, to = cell(s["rows"], f), cell(s["rows"], key)
        if at is None or to is None:
            return False
        if at[0] != to[0]:
            remote().tap("down" if at[0] < to[0] else "up")
        else:
            remote().tap("right" if at[1] < to[1] else "left")
    return state().get("menu", {}).get("focus") == key


def to_gear():
    return focus_tile("general")


POPUP_TILES = ("picture", "sound", "projection", "screen", "keystone")


def overlay_open(s, case):
    o = s.get("overlay", {})
    if case.startswith("signal"):
        return o.get("signal") not in (None, "HIDDEN")
    if case.startswith("sensors"):
        return o.get("sensors") not in (None, "HIDDEN")
    return o.get("diag") == "DETAIL"


def open_overlay(case):
    """signal: the card; signal_full: the full panel; signal_pin: the card pinned; sensors, sensors_full; diag."""
    sh("am start -n %s --es do close" % ACT)
    time.sleep(1)
    if case == "diag":
        do("diag")
        return
    name = case.split("_")[0]
    do(name)
    if case.endswith("_full"):
        do(name)


def walk(host, case):
    t = host + ":" + case
    start(host)
    open_overlay(case)
    s = state()
    if not check(t + " the overlay is on screen", overlay_open(s, case), s.get("overlay")):
        return
    do("menu", 2.5)
    s = state()
    check(t + " the quick menu opens over it", s.get("menu", {}).get("showing") == "true", s.get("menu"))
    check(t + " the gear has the focus", to_gear(), (state().get("menu"), windows()))
    remote().tap("ok")
    time.sleep(1.2)
    s = state()
    check(t + " OK on the gear opens All settings", s.get("menu", {}).get("all") == "true",
          (s.get("menu"), s.get("overlay"), windows()))
    check(t + " the overlay stays", overlay_open(s, case), s.get("overlay"))
    remote().tap("back")
    time.sleep(1.2)
    s = state()
    check(t + " BACK leaves All settings for the card on the gear", s.get("menu", {}).get("all") != "true"
          and s.get("menu", {}).get("showing") == "true" and s.get("menu", {}).get("focus") == "general", s.get("menu"))
    s0 = state()
    tile = next((k for k in POPUP_TILES if cell(s0["rows"], k)), None)
    check(t + " the tile %s has the focus" % tile, tile is not None and focus_tile(tile), (tile, s0["rows"]))
    remote().tap("ok")
    time.sleep(1.2)
    s = state()
    check(t + " OK on the tile %s opens its popup" % tile, s.get("menu", {}).get("depth", "1") != "1"
          and s.get("menu", {}).get("all") != "true", s.get("menu"))
    for _ in range(3):
        if state().get("menu", {}).get("showing") != "true":
            break
        remote().tap("back")
        time.sleep(0.6)
    s = state()
    check(t + " BACK closes the quick menu", s.get("menu", {}).get("showing") != "true", s.get("menu"))
    check(t + " the overlay is still on screen after the menu", overlay_open(s, case), s.get("overlay"))


CASES = ["signal", "signal_full", "sensors", "sensors_full", "diag"]


def main():
    sh("cmd locale set-app-locales %s --locales en-US" % PKG)
    for host in ("overlay", "activity"):
        for case in CASES:
            if ONLY and host + ":" + case not in ONLY:
                continue
            print("== %s:%s" % (host, case), flush=True)
            try:
                walk(host, case)
            except Exception as e:  # a broken step fails its case, the next one starts clean
                check(host + ":" + case + " ran without error", False, repr(e))
    sh("am force-stop " + PKG)
    sh("settings delete secure enabled_accessibility_services")
    print("overlay walk: %d failed" % len(FAILS))
    return 1 if FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
