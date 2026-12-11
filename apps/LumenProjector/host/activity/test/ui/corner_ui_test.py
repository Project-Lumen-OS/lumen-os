#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Four-corner keystone key walk on an EMULATOR (test APK of test/ui/build_corner.sh, never a projector): the real X50
CornerActivity over CornerWalkVendor (the FPGA units' four corners in 3840x2160 output pixels, in memory). A virtual HID
remote (the `hid` tool: real key repeats, so a held OK is a hold) and adb keys walk the page; CHECKS the corners the
vendor got after each step, and with SHOTS=DIR saves the page in the stock and in the 1-pixel step.
The user report it guards (AVS 2026-12-11, two stacked TITAN Noir Max): the stock step (6 x 3.375 pixels a press) is too
coarse to line two pictures up; hold OK switches 1-pixel steps, a short OK is still the next corner.
  python3 corner_ui_test.py SERIAL PACKAGE   (adb from $ADB; PACKAGE: build_corner.sh's OUT/cornerwalk.package).
One PASS/FAIL line per check, exit 1 on any failure."""
import json
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
SERIAL = sys.argv[1]
SHOTS = os.environ.get("SHOTS", "")
PKG = sys.argv[2]
ACT = PKG + "/.CornerActivity"
STATE = PKG + "/.CornerWalkVendor\\$State"
KEY = {"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4}
HID_OK = 0x41                                     # consumer page 0x41 = DPAD_CENTER (Generic.kl)
HID_DESC = [0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x19, 0x00, 0x2A, 0x3C, 0x02, 0x15, 0x00, 0x26, 0x3C, 0x02,
            0x95, 0x01, 0x75, 0x10, 0x81, 0x00, 0xC0]
W, H = 3840, 2160
FAILS = []


def sh(cmd, timeout=40):
    return subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, text=True,
                          timeout=timeout).stdout.replace("\r", "")


def check(name, ok, detail=""):
    print(("PASS " if ok else "FAIL ") + name + ("" if ok else "  [" + detail + "]"))
    if not ok:
        FAILS.append(name)


class Remote:
    """A virtual HID remote that stays plugged in for the whole walk."""

    def __init__(self):
        self.p = subprocess.Popen([ADB, "-s", SERIAL, "shell", "hid", "-"], stdin=subprocess.PIPE,
                                  stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, text=True)
        assert self.p.stdin is not None
        self.stdin = self.p.stdin
        self.send({"id": 7, "command": "register", "name": "Lumen corner walk remote", "vid": 0x18d1, "pid": 0x7a17,
                   "bus": "usb", "descriptor": HID_DESC})
        time.sleep(2.0)

    def send(self, o):
        self.stdin.write(json.dumps(o) + "\n")
        self.stdin.flush()

    def ok(self, ms):
        """OK held for ms (Android's own repeats while it is down)."""
        self.send({"id": 7, "command": "report", "report": [HID_OK, 0x00]})
        time.sleep(ms / 1000.0)
        self.send({"id": 7, "command": "report", "report": [0x00, 0x00]})
        time.sleep(1.2)

    def close(self):
        try:
            self.stdin.close()
            self.p.wait(timeout=5)
        except Exception:
            self.p.kill()


def key(n, wait=1.0):
    sh("input keyevent %d" % KEY[n])
    time.sleep(wait)


def state(reset=False):
    out = sh("am broadcast -n %s%s" % (STATE, " --ez reset true" if reset else ""))
    m = re.search(r'data="corners=([-\d,;]+) sets=(\d+)"', out)
    if not m:
        return None, -1
    return [tuple(int(v) for v in p.split(",")) for p in m.group(1).split(";")], int(m.group(2))


def log(pattern):
    return re.findall(pattern, sh("logcat -d -s LumenProj:I"))


def shot(name):
    if not SHOTS:
        return
    os.makedirs(SHOTS, exist_ok=True)
    png = subprocess.run([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout
    open(os.path.join(SHOTS, name + ".png"), "wb").write(png)


FRAME = [(0, 0), (W - 1, 0), (W - 1, H - 1), (0, H - 1)]


def main():
    sh("settings put global verifier_verify_adb_installs 0")
    sh("am force-stop " + PKG)
    sh("logcat -c")
    state(reset=True)
    sh("am start -W -n " + ACT)
    time.sleep(3.0)
    c, n = state()
    check("the page opens on the vendor's full frame, nothing sent", c == FRAME and n == 0, "%s %d" % (c, n))
    steps = log(r"corner step (standard [\d.]+ / [\d.]+) \(")
    check("the page reads the model's stock step (no feature.xml on the emulator: 6.0 / 3.375)",
          steps[-1:] == ["standard 6.0 / 3.375"], str(steps))
    shot("corner_standard")

    key("right")
    c, n = state()
    check("standard: RIGHT moves the top left corner 6 pixels", c and c[0] == (6, 0) and n == 1, "%s %d" % (c, n))
    key("down")
    c, _ = state()
    check("standard: DOWN moves it round(3.375) = 3 pixels", c and c[0] == (6, 3), str(c))

    rc = Remote()
    try:
        rc.ok(1300)
        on = log(r"corner step pixel [\d.]+ \(pixel steps on\)")
        check("hold OK: 1-pixel steps on", len(on) == 1, str(on))
        shot("corner_pixel")
        key("right")
        c, _ = state()
        check("pixel: the held OK stayed on the top left corner, RIGHT moves it 1 pixel", c and c[0] == (7, 3), str(c))
        key("down")
        key("down")
        c, _ = state()
        check("pixel: DOWN twice moves it 2 pixels", c and c[0] == (7, 5), str(c))
        key("left")
        c, _ = state()
        check("pixel: LEFT moves it back 1 pixel", c and c[0] == (6, 5), str(c))

        rc.ok(120)
        key("left")
        c, _ = state()
        check("short OK: the next corner (top right), still 1 pixel", c and c[1] == (W - 2, 0) and c[0] == (6, 5), str(c))

        rc.ok(1300)
        off = log(r"corner step standard [\d.]+ / [\d.]+ \(pixel steps off\)")
        check("hold OK again: back to the stock step", len(off) == 1, str(off))
        key("left")
        c, _ = state()
        check("standard again: LEFT moves the top right corner 6 pixels", c and c[1] == (W - 8, 0), str(c))
    finally:
        rc.close()

    key("back", 2.0)
    top = sh("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'")
    check("BACK closes the page", "CornerActivity" not in top, top.strip())
    print("corner walk: " + ("all green" if not FAILS else "%d FAILED" % len(FAILS)))
    return 1 if FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
