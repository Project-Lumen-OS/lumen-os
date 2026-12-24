#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Replay of the vendor's STR resume key on every family (the rule: this key only wakes).

The captured wake (G0111 x50-1.0.10-beta16, devices/g0111/test/fixtures/x50_resume_key_1126.txt): the BT remote's
power key wakes Android at once (WAKE_REASON_WAKE_KEY), 7.3 s later the vendor power HAL ends its resume and writes
KEY_POWER 116 into "MTK Smart TV IR Receiver" (Vendor_3697_Product_0001.kl), and the awake projector took it as a power
key press and slept. Every MTK family's stock power HAL writes the same event after every resume (FAMILIES).

For each family this test takes the key layouts of its images: the ones that the recipe places, and over them the ones that
the build edits, as it leaves them (vendors/xgimi/image/test/keylayout, held to the edit by layerEditsTest of image-plan). It
replays the capture through the framework rules that decide it (Lineage 21 PhoneWindowManager: STB_POWER = the
projector app's global power key while awake, wake while asleep with WAKE; POWER while awake = the family's
config_shortPressOnPowerBehavior; WAKEUP wakes and does nothing while awake; a scancode without a line does nothing).
The vendor's key must do nothing to an awake projector (no sleep, no press of the app's power key, whose own wake guard
is only PowerKey.WAKE_GUARD_MS) and still wake a sleeping one. Every remote power key keeps what it does: the BT power
on / power off pair of the XGIMI remotes (113 KPPOWER and 185 SECONDARY_POWER, stock kPPowerPress for both keycodes
2100 / 2130), the c081 / af02 power key (116 KPPOWER), the IR power and sleep keys (190 / 75), the keypad (30 / 116 /
260), Generic KEY_SLEEP (142).

  python3 tools/devices/test/resume_key_test.py
"""
import glob
import os
import re
import sys

sys.dont_write_bytecode = True
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
sys.path.insert(0, os.path.join(ROOT, "tools", "devices"))
import image_plan  # noqa: E402

LOG = os.path.join(ROOT, "devices", "g0111", "test", "fixtures", "x50_resume_key_1126.txt")
V1 = sorted(glob.glob(os.path.join(ROOT, "vendors", "*", "image", "keylayout")))[0]   # the shared key layouts
POWERKEY = os.path.join(ROOT, "apps", "LumenProjector", "core", "src", "org", "lumen", "projector", "power", "PowerKey.java")
IR, KEYPAD = "Vendor_3697_Product_0001.kl", "Vendor_3697_Product_0002.kl"   # "MTK Smart TV IR Receiver" and the keypad
VENDOR = (IR, 116)                       # KEY_POWER of the event table of the power HAL
USER = "STB_POWER WAKE"                  # the power key of the projector app
EDITED = os.path.join(ROOT, "vendors", "xgimi", "image", "test", "keylayout")
# family -> (its stock power HAL sends the resume key, evidence: the start of the SHA-256 of the stock
# mediatek.hardware.power-service and the offset of its EV_KEY 116 down event, MSC_SCAN 255 before it)
FAMILIES = {
    "z9x": (True, "G0082 v6.15.19 / 6.15.58 / 6.15.62: 96f09d53 @0x3ef8"),
    "rs20": (True, "v1.6.50 / 1.6.55: 96f09d53 @0x3ef8 (= Z9X), v1.6.52: 1c5a4cd1 @0x3e88"),
    "hb": (True, "G0130: c24ca389, G0148: ffdb44b8 @0x2c90 (arm32)"),
    "x50": (True, "G0111 v1.2.64: 4ce049ba, v1.3.38: 8339556f @0x4328"),
    "titan": (True, "H0062 v1.2.54 / 1.2.99: c5a1afe4 / e15afda4, H0063 v1.3.38: 8339556f @0x4328"),
    "rs30": (True, "G0155 / G0169 / G0171: b2135eea, G0170: c7085bf3 @0x36ac (arm32)"),
    "mira": (True, "MIRA / AURA v1.3.1: befdb23d @0x36ac (arm32)"),
    "play6": (False, "G0058 v1.7.116 / 1.8.127: 7c030c42 (MStar): no sendPowerKeyToAndroid, no event table"),
}
# family -> (one of its models, the layouts that the build edits, the framework overlay with the POWER rule)
MT9681 = "vendors/xgimi/platforms/mt9681/overlays/framework/res/values/config.xml"
FAM = {
    "z9x": ("g0082", None, "vendors/xgimi/lines/z9x/overlays/framework/res/values/config.xml"),
    "hb": ("g0130", None, "vendors/xgimi/lines/hb/overlays/framework/res/values/config.xml"),
    "rs20": ("g0063", None, "vendors/xgimi/lines/z9x/overlays/framework/res/values/config.xml"),
    "play6": ("g0058", "play6", "devices/g0058/overlays/framework/res/values/config.xml"),
    "x50": ("g0111", "mt9681", MT9681),
    "titan": ("h0062", "mt9681", MT9681),
    "rs30": ("g0155", "mt9681", MT9681),
    "mira": ("g0114", "mt9681", MT9681),
}
SHORT = {0: "nothing", 1: "sleep"}
# remote power keys: (file, scancode) -> what a press does while awake, per app kind ("app" = the projector app's
# power key rule: short press per the user's setting, held = the other action). Unmapped = the line is absent.
BT_PAIR = [("Vendor_000d_Product_%s.kl" % p, sc) for p in ("3838", "3840", "3841", "3842") for sc in (113, 185)]
USER_KEYS = {
    "gmpf": dict([(k, "app") for k in BT_PAIR]
                 + [(("Vendor_000d_Product_3843.kl", 113), "app"), (("Vendor_1d5a_Product_c081.kl", 116), "app"),
                    (("Vendor_1d5a_Product_c081.kl", 185), "nothing"), (("Vendor_26e3_Product_af02.kl", 116), "app"),
                    ((IR, 190), "app"), ((IR, 75), "app"), ((KEYPAD, 30), "app"), ((KEYPAD, 116), "app"),
                    ((KEYPAD, 260), "app")]),
    "x50": dict([(k, "app") for k in BT_PAIR]
                + [(("Vendor_000d_Product_3843.kl", 113), "app"), (("Vendor_1d5a_Product_c081.kl", 116), "sleep"),
                   (("Vendor_1d5a_Product_c081.kl", 185), "nothing"), (("Vendor_26e3_Product_af02.kl", 116), "sleep"),
                   ((IR, 190), "sleep"), ((IR, 75), "sleep"), ((KEYPAD, 30), "sleep"), ((KEYPAD, 116), "sleep"),
                   ((KEYPAD, 260), "sleep"), (("Generic.kl", 142), "sleep")]),
}

fails = []


def check(name, ok):
    print(("PASS " if ok else "FAIL ") + name)
    if not ok:
        fails.append(name)


def layouts(fam):
    model, edited, _ = FAM[fam]
    plan = image_plan.plan(model)
    edits = {(r["by"], r["value"]) for r in plan.has("edit") if r["path"] == "product/usr/keylayout" and r["by"] in ("power-keys", "resume-key")}
    want = {None: set(), "mt9681": {("power-keys", "-")}, "play6": {("resume-key", "play6")}}[edited]
    check("%s: the image has the edit of the layouts that this test takes %s" % (fam, sorted(edits)), edits == want)
    out = {}
    for path, source in plan.files().items():
        n = os.path.basename(path)
        if not path.startswith("product/usr/keylayout/") or not n.endswith(".kl"):
            continue
        done = os.path.join(EDITED, edited or "-", n)
        for line in open(done if os.path.isfile(done) else os.path.join(ROOT, source), encoding="utf-8"):
            m = re.match(r"^key[ \t]+(\d+)[ \t]+(\S+)((?:[ \t]+[A-Z_]+)*)", line.split("#", 1)[0])
            if m:
                out[(n, int(m.group(1)))] = (m.group(2), m.group(3).split())
    check("%s: %d keys" % (fam, len(out)), len(out) > 100)
    return out


def short_behavior(fam):
    m = re.search(r'<integer name="config_shortPressOnPowerBehavior">(\d+)</integer>',
                  open(os.path.join(ROOT, FAM[fam][2]), encoding="utf-8").read())
    return int(m.group(1)) if m else 0


def framework(kl, k, interactive, short):
    if k not in kl:
        return "nothing"
    key, flags = kl[k]
    if key == "STB_POWER":
        return "app" if interactive else ("wake" if "WAKE" in flags else "nothing")
    if key == "POWER":
        return SHORT.get(short, "other") if interactive else "wake"
    if key == "WAKEUP":
        return "nothing" if interactive else "wake"
    return "nothing"


def ts(line):
    m = re.match(r"^\d\d-\d\d (\d\d):(\d\d):(\d\d)\.(\d{3})", line)
    return ((int(m.group(1)) * 60 + int(m.group(2))) * 60 + int(m.group(3))) * 1000 + int(m.group(4))


def capture():
    lines = open(LOG, encoding="utf-8").read().splitlines()
    i_res = next(i for i, l in enumerate(lines) if "APM_NORMAL_RESUME" in l)
    i_wake = next(i for i, l in enumerate(lines) if i > i_res and "Waking up from Asleep" in l and "WAKE_KEY" in l)
    i_vendor = next(i for i, l in enumerate(lines) if i > i_wake and "sendPowerKeyToAndroid write event to" in l)
    check("fixture: the captured run slept on the vendor's key", any("Going to sleep due to power_button" in l
                                                                     for l in lines[i_vendor:]))
    return ts(lines[i_vendor]) - ts(lines[i_wake])


def main():
    delay = capture()
    guard = int(re.search(r"WAKE_GUARD_MS = (\d+)", open(POWERKEY, encoding="utf-8").read()).group(1))
    print("vendor key %d ms after the remote's wake, the projector app's wake guard %d ms" % (delay, guard))
    check("the capture's vendor key comes after the app's wake guard (a STB_POWER there is a real press)", delay > guard)
    check("every family of this replay has a row in FAMILIES and back", set(FAM) == set(FAMILIES))
    line = [l for l in open(os.path.join(V1, IR), encoding="utf-8") if re.match(r"key\s+116\s", l)]
    check("the layout that every image installs carries the rule (%s)" % line, len(line) == 1 and line[0].split()[2] == "WAKEUP")
    for fam in sorted(FAM):
        injects, why = FAMILIES[fam]
        print("== %s (stock power HAL sends the resume key: %s; %s)" % (fam, "yes" if injects else "no", why))
        kl, short = layouts(fam), short_behavior(fam)
        kind = "x50" if FAM[fam][1] == "mt9681" else "gmpf"
        v = kl.get(VENDOR, ("-", []))
        if injects:
            a = framework(kl, VENDOR, True, short)
            print("  vendor resume key: IR %d -> %s %s, Android awake -> %s" % (VENDOR[1], v[0], " ".join(v[1]), a))
            check("%s: the vendor's resume key does nothing to the awake projector (no sleep, no app power key press)" % fam,
                  a == "nothing")
            check("%s: the vendor's resume key wakes a sleeping Android (stock: it is the wake)" % fam,
                  framework(kl, VENDOR, False, short) == "wake")
        else:
            check("%s: stock sends no resume key, IR %d stays the user power key it was (%s)" % (fam, VENDOR[1], USER),
                  v == ("STB_POWER", ["WAKE"]))
        if fam == "play6":   # pinned apart from the table: the Play 6 power HAL (MStar) has no resume key at all
            check("play6: IR %d is the user power key of every Lumen Play 6 image so far (STB_POWER WAKE)" % VENDOR[1],
                  v == ("STB_POWER", ["WAKE"]))
        keys = dict(USER_KEYS[kind])
        if fam == "play6":   # its own layout of this remote leaves 185 out on purpose, see the note there
            keys[("Vendor_000d_Product_3841.kl", 185)] = "nothing"
        for k, want in sorted(keys.items()):
            if k[0] == "Generic.kl" and kind != "x50":
                continue
            got = framework(kl, k, True, short)
            check("%s: remote key %s %d while awake -> %s" % (fam, k[0], k[1], want), got == want)
            if want != "nothing":
                check("%s: remote key %s %d while asleep -> wake" % (fam, k[0], k[1]), framework(kl, k, False, short) == "wake")
    print("resume_key_test: %s" % ("GREEN" if not fails else "RED (%d)" % len(fails)))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
