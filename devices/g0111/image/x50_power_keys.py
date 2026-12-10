#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""x50_power_keys.py: the X50's power keys in the key layouts of the image (devices/g0111/README.md, "Power key").

The Z9X base maps every user power and sleep key to KEYCODE_STB_POWER WAKE, a global key that the framework RRO of
the Z9X sends to org.lumen.projector/.KeyReceiver (own standby). The X50 image has no org.lumen.projector, so those
keys did nothing (the design notes/B16). The stock X50 has these scancodes as the system power key
(vendor .kl: POWER or XGIMI's KPPOWER), and its PhoneWindowManager ends a short press in a plain
PowerManager.goToSleep (XgimiWindowManager.xgimiGotoSleep, no projector HAL call). So the X50 image turns exactly
those lines back into KEYCODE_POWER WAKE; LumenPowerOverlay makes the framework sleep on a short press and open
the power menu on a long one. rs30-power: the XGIMI BT remotes' own power keys (stock KPPOWER 113 and SECONDARY_POWER
185, services.jar XgimiWindowManagerDomestic.kPPowerPress: short = power menu, held = standby, with the light off = the
light back) stay or become KEYCODE_STB_POWER WAKE (REMOTE, ADD), which LumenPowerOverlay sends to
org.lumen.x50.projector/.KeyReceiver also while asleep; IR, keypad and the other remotes keep the system power key as
the fallback. t12 adds stock scancodes the base drops (ADD); GEAR_HOLD names the stock MENU scancodes
(the gear held): ALL_APPS in the published 1.0.9 base becomes the gear hold key, a gear hold line is kept as it is.

    x50_power_keys.py apply KL_DIR      edit the .kl files of KL_DIR in place (inode, owner, mode, label kept)
    x50_power_keys.py check BASE_DIR NEW_DIR
                                        NEW_DIR must be BASE_DIR with exactly these edits and nothing else
    x50_power_keys.py files             the file names that change, one per line

Exit 0 on success; every problem is printed. Refuses a base that does not have every expected line (another base
needs this table checked again).
"""
import os
import re
import sys

# file -> scancodes that must be "STB_POWER WAKE" in the base and become "POWER WAKE"; the stock X50 label of the
# same scancode in parentheses (dump ~/devices/g0111_mt9681/work/fs/vendor/usr/keylayout, v1.2.64)
TABLE = {
    "Vendor_3697_Product_0001.kl": (190, 75),        # IR: 190 KPPOWER, 75 DORMANCY (sleep key); 116: RESUME below
    "Vendor_3697_Product_0002.kl": (30, 116, 260),   # body keypad: 30 POWER, 116 POWER, 260 KPPOWER
    "Vendor_1d5a_Product_c081.kl": (116,),           # other XGIMI BT remotes: 116 KPPOWER
    "Vendor_26e3_Product_af02.kl": (116,),
    "Vendor_0001_Product_0001.kl": (116, 183),       # TV-style remote: 116 POWER, 183 KPPOWER
    "Generic.kl": (142,),                            # KEY_SLEEP of any other keyboard (stock Generic: SLEEP)
}
# file -> scancodes that must be "STB_POWER WAKE" in the base and become WAKEUP: the vendor power HAL's STR resume key.
# mediatek.hardware.power-service apm_thread_func, on every APM_NORMAL_RESUME: gmpf_resume (gmpf wakeUp waits for
# DisplayResumeThread, ~7.7 s, the light comes on), sys.xgimi.str, then sendPowerKeyToAndroid writes EV_KEY 116 down/up
# (DAT_00104300) into the input device named "MTK Smart TV IR Receiver" (= this file, dumpsys input 2026-11-26). Stock
# PhoneWindowManager takes it as the wake ("STR resume, always wake up", xgimiGotoSleep refused until the light reads
# on). The BT remote wakes Lumen's Android first, so a POWER here was a short press of an awake projector and slept it
# again on every wake (G0111 beta16, devices/g0111/test/x50_resume_key_test.py). KEYCODE_WAKEUP wakes a sleeping
# Android and does nothing while awake; the remote's own power keys (190 here, the BT 113 / 185) are not this one.
RESUME = {
    "Vendor_3697_Product_0001.kl": (116,),
}
RESUME_NOTE = "  # X50: the vendor power HAL's STR resume key, wake only (devices/g0111/image/x50_power_keys.py RESUME)"
# The shared rule of every model (devices/_image/resume_key.py) is in the base layouts since then (vendors/xgimi/image/keylayout:
# "key 116 WAKEUP"): a later base that has it keeps its line as it is; the 1.0.9 base gets the edit above.
RESUME_DONE = re.compile(r"^key[ \t]+(\d+)[ \t]+WAKEUP([ \t]+#.*)?$")
# rs30-power: file -> scancodes that must be "STB_POWER WAKE" in the base and stay so, the line's note rewritten: the
# stock KPPOWER of the XGIMI BT remotes (stock X50 / RS30 vendor .kl, the same lines on both), the remote power key of
# org.lumen.x50.projector KeyReceiver (lumen-menu PowerPress, the Z9X HB rule: short = sleep, held = the power menu).
REMOTE = {
    "Vendor_000d_Product_3838.kl": (113,),           # XGIMI BT remotes: 113 KPPOWER
    "Vendor_000d_Product_3840.kl": (113,),           # the X50 / RS30 remote "XGIMI RC Keyboard" (000d:3840)
    "Vendor_000d_Product_3841.kl": (113,),
    "Vendor_000d_Product_3842.kl": (113,),
    "Vendor_000d_Product_3843.kl": (113,),
}
REMOTE_NOTE = "  # XGIMI: KPPOWER (BT remote); the remote power key -> org.lumen.x50.projector (devices/g0111/image/x50_power_keys.py)"
SECONDARY = (185, "STB_POWER WAKE", "XGIMI: SECONDARY_POWER (BT remote); the remote power key, as KPPOWER (stock kPPowerPress)")
# t12: stock X50 scancodes the Z9X base layouts drop, added at the end of the file (the scancode must be absent in the
# base): file -> (scancode, Android key, comment). Routed by LumenPowerOverlay global_keys.xml to
# org.lumen.x50.projector/.KeyReceiver; rs30-power: 185 SECONDARY_POWER of the 000d remotes (stock 3838 / 3840 / 3841 /
# 3842) as the remote power key. Left unmapped on purpose (stock handler not proven or no Lumen function):
# 1d5a:c081 185 SECONDARY_POWER (its power key stays the system one), IR 0001 60/87 OSD, 63 ROTATE, 65 ZOOM_SHIFT,
# 79 SOURCE_USB, 184-189 picture / CAST keys, the 3843 picture mode keys (206 STANDARD_HW, 174 MOVIE, 234 VIVID, 210
# TV_HW, 130 PATTERN). The 3843 PICTURE_MODE key (172; stock TITAN 1.3.38 and X50 open Settings image/mode with it) is
# TV_ZOOM_MODE, the picture mode popup, as the RS30 remote's (devices/g0155/image/rs30_menu_keys.py; a TITAN Noir Max
# user, beta19: "the picture settings button does nothing"). The custom keys SHORTCUT_1..4 (3843, and 135 / 136 of
# the RS30's 3840) are MACRO_1..4 for "Remote buttons" (vendors/xgimi/remotes/keys.tsv, stock X50 / RS30 / Titan bind
# a function to them); a later base that already has the same line (vendors/xgimi/image/keylayout) keeps it as it is.
ADD = {
    "Vendor_000d_Product_3840.kl": ((64, "TV_AUDIO_DESCRIPTION", "XGIMI: MUSIC_SOUNDERMODE; stock Bluetooth speaker mode, not ported: a notice only"),
                                    (88, "TV_DATA_SERVICE", "XGIMI: RC_LOW_BATTERY; remote battery notice"),
                                    (135, "MACRO_1", "XGIMI: SHORTCUT_1 (RS30 remote); custom key 1, Remote buttons"),
                                    (136, "MACRO_2", "XGIMI: SHORTCUT_2 (RS30 remote); custom key 2, Remote buttons"), SECONDARY),
    "Vendor_000d_Product_3838.kl": (SECONDARY,),
    "Vendor_000d_Product_3841.kl": (SECONDARY,),
    "Vendor_000d_Product_3842.kl": (SECONDARY,),
    "Vendor_3697_Product_0001.kl": ((81, "TV_DATA_SERVICE", "XGIMI: IR_LOW_BATTERY; remote battery notice"),),
    "Vendor_000d_Product_3843.kl": ((87, "FOCUS", "XGIMI: FOCUS_AUTO_NEW; auto focus"),
                                    (62, "TV_CONTENTS_MENU", "XGIMI: FOCUS_MAN_NEW; manual focus"),
                                    (172, "TV_ZOOM_MODE", "XGIMI: PICTURE_MODE; the picture mode popup"),
                                    (135, "MACRO_1", "XGIMI: SHORTCUT_1; custom key 1, Remote buttons"),
                                    (136, "MACRO_2", "XGIMI: SHORTCUT_2; custom key 2, Remote buttons"),
                                    (217, "MACRO_3", "XGIMI: SHORTCUT_3; custom key 3, Remote buttons"),
                                    (354, "MACRO_4", "XGIMI: SHORTCUT_4; custom key 4, Remote buttons")),
}
# The gear held: the X50 remotes detect the hold themselves and send the stock MENU scancode once (stock X50 v1.2.64
# vendor/usr/keylayout: 000d:3840 / 3838 / 3843 "key 127 MENU", IR 3697:0001 and keypad 3697:0002 "key 139 MENU"; the
# remote B970C hint long_press_reset). Stock xhplayer InputActivity.dispatchKeyEvent opens the game menu on MENU UP and
# newsettings KeyStoneWind.onKey resets the corners on it. The base layouts (vendors/xgimi/image/keylayout, since the shared
# gear-hold fix, tools/devices/test/keylayout_gear_test.py) map every one of them to TV_MEDIA_CONTEXT_MENU, a global key
# that LumenPowerOverlay sends to org.lumen.x50.projector/.KeyReceiver = the long gear press (game menu on HDMI game
# mode, corner reset on the four-corner screen, else Android settings). The X50 image is composed from the PUBLISHED
# Z9X 1.0.9 image (base.sha256), whose layouts predate that fix and map all five to ALL_APPS (PhoneWindowManager
# consumes it, so the app in front never sees the hold). The edit turns exactly those ALL_APPS lines into the gear hold
# key, keeps a line that already is the gear hold key (a later base) byte for byte, and refuses any other key there.
GEAR_HOLD_KEY = "TV_MEDIA_CONTEXT_MENU"
GEAR_HOLD_BASE109 = "ALL_APPS"
GEAR_HOLD_WHY = "XGIMI: MENU (gear held); game menu on HDMI game mode, four-corner reset, else Android settings"
GEAR_HOLD = {
    "Vendor_000d_Product_3840.kl": (127,),
    "Vendor_000d_Product_3838.kl": (127,),
    "Vendor_000d_Product_3843.kl": (127,),
    "Vendor_3697_Product_0001.kl": (139,),
    "Vendor_3697_Product_0002.kl": (139,),
}
# The stock custom shortcut key (BT 184 SHORTCUT): ALL_APPS in the 1.0.9 base (PhoneWindowManager consumed it), the
# global key TV_RADIO_SERVICE since "Remote buttons" (vendors/xgimi/image/keylayout): the app or action the user gave it, else the app list
# (not FEATURED_APP_1: Android 14 PhoneWindowManager eats it before the global keys, apps/core/lumen-remote/test/keys/check_keys.py).
SHORTCUT_KEY = "TV_RADIO_SERVICE"
SHORTCUT_BASE109 = "ALL_APPS"
SHORTCUT_WHY = "XGIMI: SHORTCUT; stock custom shortcut key, Remote buttons (the app or action the user gave it, else the app list)"
SHORTCUT = {
    "Vendor_000d_Product_3838.kl": (184,),
    "Vendor_000d_Product_3840.kl": (184,),
    "Vendor_000d_Product_3841.kl": (184,),
    "Vendor_000d_Product_3842.kl": (184,),
}
ADD_NOTE = " -> org.lumen.x50.projector (devices/g0111/image/x50_power_keys.py)"
# The base's note above an unmapped 185 ("# key 185 SECONDARY_POWER (not mapped yet ... getevent ...)" plus its "#   "
# lines, vendors/xgimi/image/keylayout) is wrong once SECONDARY maps it: it goes with the addition (the design notes
# P3-4). Files that keep 185 unmapped (1d5a:c081) keep the note.
STALE_185 = re.compile(r"^#[ \t]*key[ \t]+185[ \t]+SECONDARY_POWER\b")
STALE_185_MORE = "#   "
# every file the edit touches (each ADD and GEAR_HOLD file is one of them)
FILES = sorted(set(TABLE) | set(REMOTE) | set(RESUME))
assert set(ADD) <= set(FILES) and set(GEAR_HOLD) <= set(FILES)
ANY_LINE = re.compile(r"^key([ \t]+)(\d+)([ \t]+)(\S+)")
KEY = re.compile(r"^key[ \t]+(\d+)([ \t]+)STB_POWER([ \t]+WAKE)([ \t#].*)?$")
NOTE = "  # X50: system power key (devices/g0111/image/x50_power_keys.py)"


def edit(text, name):
    """Return (new text, problems) for one file."""
    want = set(TABLE.get(name, ()))
    keep = set(REMOTE.get(name, ()))
    wake = set(RESUME.get(name, ()))
    # scancode -> (key, the 1.0.9 base's key, why, what): remapped in the 1.0.9 base, kept in a later base
    remap = {sc: (GEAR_HOLD_KEY, GEAR_HOLD_BASE109, GEAR_HOLD_WHY, "the X50 gear hold") for sc in GEAR_HOLD.get(name, ())}
    remap.update({sc: (SHORTCUT_KEY, SHORTCUT_BASE109, SHORTCUT_WHY, "the shortcut key") for sc in SHORTCUT.get(name, ())})
    out, seen, bad, held = [], set(), [], set()
    drop_185 = SECONDARY in ADD.get(name, ())
    added = {sc for sc, key, _ in ADD.get(name, ()) if key.split()[0] == "STB_POWER"}
    stale = False
    for line in text.split("\n"):
        if drop_185 and (STALE_185.match(line) or (stale and line.startswith(STALE_185_MORE))):
            stale = True
            continue
        stale = False
        r = ANY_LINE.match(line)
        if r and int(r.group(2)) in remap:
            sc = int(r.group(2))
            key, base, why, what = remap[sc]
            if r.group(4) not in (key, base) or sc in held:
                bad.append("%s: scancode %d is '%s', %s needs '%s' (or the 1.0.9 base's '%s') once"
                           % (name, sc, r.group(4), what, key, base))
            elif r.group(4) == base:                             # the published 1.0.9 base: remapped in place
                line = "key%s%d%s%s  # %s%s" % (r.group(1), sc, r.group(3), key, why, ADD_NOTE)
            held.add(sc)
            out.append(line)                                     # a line of a later base: kept as it is
            continue
        w = RESUME_DONE.match(line)
        if w and int(w.group(1)) in wake:                       # a later base has the shared rule: kept as it is
            if int(w.group(1)) in seen:
                bad.append("%s: scancode %s twice" % (name, w.group(1)))
            seen.add(int(w.group(1)))
            out.append(line)
            continue
        m = KEY.match(line)
        if m and int(m.group(1)) in want:
            sc = int(m.group(1))
            if sc in seen:
                bad.append("%s: scancode %d twice" % (name, sc))
            seen.add(sc)
            line = "key %s%sPOWER%s%s" % (m.group(1), m.group(2), m.group(3), NOTE)
        elif m and int(m.group(1)) in wake:
            sc = int(m.group(1))
            if sc in seen:
                bad.append("%s: scancode %d twice" % (name, sc))
            seen.add(sc)
            line = "key %s%sWAKEUP%s" % (m.group(1), m.group(2), RESUME_NOTE)
        elif m and int(m.group(1)) in keep:
            sc = int(m.group(1))
            if sc in seen:
                bad.append("%s: scancode %d twice" % (name, sc))
            seen.add(sc)
            line = "key %s%sSTB_POWER%s%s" % (m.group(1), m.group(2), m.group(3), REMOTE_NOTE)
        elif m and int(m.group(1)) in added:                    # a later base has the X50 addition: kept as it is
            if int(m.group(1)) in seen:
                bad.append("%s: scancode %s twice" % (name, m.group(1)))
            seen.add(int(m.group(1)))
        elif m:
            bad.append("%s: key %s is STB_POWER but not in the X50 table" % (name, m.group(1)))
        out.append(line)
    for sc in sorted((want | keep | wake) - seen):
        bad.append("%s: no 'key %d STB_POWER WAKE' line in the base" % (name, sc))
    for sc in sorted(set(remap) - held):
        bad.append("%s: no 'key %d %s' (or '%s') line in the base (%s)" % (name, sc, remap[sc][0], remap[sc][1], remap[sc][3]))
    if name in ADD:
        mapped = {int(m.group(2)): " ".join(l.split("#", 1)[0].split()[2:])
                  for m, l in ((ANY_LINE.match(l.split("#", 1)[0]), l) for l in out) if m}
        tail = []
        while out and out[-1] == "":
            tail.append(out.pop())
        for sc, key, why in ADD[name]:
            if sc in mapped and mapped[sc] == key:              # a later base has the line already: kept
                continue
            if sc in mapped:
                bad.append("%s: scancode %d already mapped in the base (the X50 addition expects it absent)" % (name, sc))
                continue
            out.append("key %d %s  # %s%s" % (sc, key, why, ADD_NOTE))
        out += tail
    return "\n".join(out), bad


def apply(d):
    bad = []
    for name in FILES:
        p = os.path.join(d, name)
        if not os.path.isfile(p):
            bad.append("missing " + p)
            continue
        new, b = edit(open(p, encoding="utf-8").read(), name)
        bad += b
        if not b:
            with open(p, "r+", encoding="utf-8") as f:   # in place: inode, owner, mode and label stay the base's
                f.truncate(0)
                f.write(new)
    # no other file of the folder may keep STB_POWER (it would go to the absent org.lumen.projector)
    for name in sorted(os.listdir(d)):
        if name.endswith(".kl") and name not in FILES and "STB_POWER" in strip_comments(os.path.join(d, name)):
            bad.append("%s maps STB_POWER, not in the X50 table" % name)
    return bad


def strip_comments(p):
    return "\n".join(l.split("#", 1)[0] for l in open(p, encoding="utf-8"))


def check(base, new, *refs):
    """NEW against BASE; a layout of a REF folder (the image's inputs: the layouts the image places itself before the
    edit, vendors/xgimi/image/arm64_layer.tsv) stands for the base's of that name"""
    bad = []
    names = sorted(n for n in set(os.listdir(base)) | set(os.listdir(new)) if n.endswith(".kl"))
    for name in names:
        pb, pn = next((os.path.join(r, name) for r in refs if os.path.isfile(os.path.join(r, name))),
                      os.path.join(base, name)), os.path.join(new, name)
        if not (os.path.isfile(pb) and os.path.isfile(pn)):
            bad.append("%s is not in both trees" % name)
            continue
        tb, tn = open(pb, encoding="utf-8").read(), open(pn, encoding="utf-8").read()
        if name not in FILES:
            if tb != tn:
                bad.append("%s differs from the base but is not in the X50 table" % name)
            continue
        want, b = edit(tb, name)
        bad += b
        if tn != want:
            bad.append("%s is not the base with exactly the X50 power-key edit" % name)
    for name in names:
        p = os.path.join(new, name)
        if not os.path.isfile(p):
            continue
        for sc in re.findall(r"(?m)^key[ \t]+(\d+)[ \t]+STB_POWER\b", strip_comments(p)):
            if int(sc) not in remote_keys(name):
                bad.append("%s still maps STB_POWER on %s (only the remote power keys may)" % (name, sc))
    return bad


def remote_keys(name):
    """The scancodes of a file that are the remote power key (STB_POWER) after the edit."""
    return set(REMOTE.get(name, ())) | {sc for sc, key, _ in ADD.get(name, ()) if key.split()[0] == "STB_POWER"}


def main(a):
    if a == ["files"]:
        print("\n".join(FILES))
        return 0
    if len(a) == 2 and a[0] == "apply":
        bad = apply(a[1])
        what = "applied to %d files" % len(FILES)
    elif len(a) >= 3 and a[0] == "check":
        bad = check(*a[1:])
        what = ("%d files are the base with the power-key edit (%d remote power keys kept, %d added stock keys, %d gear-hold keys, "
                "%d shortcut keys), the rest unchanged") % (len(FILES), sum(len(v) for v in REMOTE.values()),
                                                           sum(len(v) for v in ADD.values()), sum(len(v) for v in GEAR_HOLD.values()),
                                                           sum(len(v) for v in SHORTCUT.values()))
    else:
        print((__doc__ or "usage: see the source").strip(), file=sys.stderr)
        return 2
    for b in bad:
        print("x50_power_keys: ERROR " + b)
    print("x50_power_keys: " + ("OK, " + what if not bad else "FAILED (%d)" % len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
