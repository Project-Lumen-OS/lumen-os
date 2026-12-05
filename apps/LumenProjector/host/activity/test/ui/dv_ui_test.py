#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""X50 quick menu key walk of the picture mode list with a faked Dolby Vision signal, on an emulator (test APK of
test/ui/build.sh, never a projector). The fake vendor answers getHdrType with the hdr extra: with Dolby Vision the list
offers Dolby Vision Bright and Dark and closes the normal modes (stock image_mode_4_state, support DOLBY, PictureFactory
handleDolbyVideo), a choice goes to setDolbyVisionPicMode; with any other content it is the other way round. Presses
remote keys with adb and CHECKS the tile, the list, the check marks, the focus and the fake vendor store after each
step, read from `dumpsys activity org.lumen.x50.projector/.MenuWalkActivity`.
python3 dv_ui_test.py SERIAL   (adb from $ADB). One PASS/FAIL line per check, exit 1 on any failure."""
from walk import check, done, goto, keys, row, sh, start, state, tile, PKG

NORMAL = ["AI picture", "Sport", "Soft", "Filmmaker Mode", "ISF Day", "ISF Night", "Color accuracy", "Office"]
DV = ["Dolby Vision Bright", "Dolby Vision Dark"]


def enabled(s, titles):
    return all(row(s, t).get("enabled") == "true" for t in titles)


def greyed(s, titles):
    return all(row(s, t).get("enabled") == "false" for t in titles)


sh("cmd locale set-app-locales %s --locales en-US" % PKG)
# ---- Dolby Vision: the picture tile names it, the list is Dolby Vision Bright and Dark, the normal modes greyed
start(hdr=2, dv=0)
s = state()
check("Dolby Vision: the picture tile reads Dolby Vision (stock row text)", tile(s, "picture").get("value") == "Dolby Vision"
      and s["menu"].get("signal") == "dolby" and s["menu"].get("picture") == "dv_bright")
check("focus moved onto the picture tile", goto("picture"))
keys("ok")
s = state()
check("the picture mode list opens (not locked), focus on the checked Dolby Vision Bright",
      s["menu"].get("page") == "Picture mode" and s["focus"].get("title") == "Dolby Vision Bright"
      and row(s, "Dolby Vision Bright").get("checked") == "true")
check("Dolby Vision Bright and Dark usable, every normal mode greyed", enabled(s, DV) and greyed(s, NORMAL))
check("no new user mode while Dolby Vision plays, the picture settings stay", row(s, "Custom").get("visible") != "true"
      and row(s, "Picture settings").get("enabled") == "true")
keys("down", "ok")
s = state()
check("Dolby Vision Dark: setDolbyVisionPicMode(1), the check moves, the list stays", s["hal"].get("dv") == "1"
      and s["hal"].get("writes") == "1" and s["menu"].get("picture") == "dv_dark" and s["menu"].get("page") == "Picture mode"
      and row(s, "Dolby Vision Dark").get("checked") == "true" and row(s, "Dolby Vision Bright").get("checked") == "false"
      and s["focus"].get("title") == "Dolby Vision Dark")
keys("up", "ok")
s = state()
check("back to Dolby Vision Bright: setDolbyVisionPicMode(0), the vendor picture mode untouched", s["hal"].get("dv") == "0"
      and s["hal"].get("writes") == "2" and s["hal"].get("pm") == "10" and row(s, "Dolby Vision Bright").get("checked") == "true")
keys("up", "ok")
s = state()
check("OK on the greyed mode above changes nothing", s["hal"].get("writes") == "2" and s["hal"].get("pm") == "10"
      and s["menu"].get("picture") == "dv_bright")
keys("back")
s = state()
check("BACK: the card again, focus on the picture tile, still Dolby Vision", s["menu"].get("depth") == "1"
      and s["focus"].get("key") == "picture" and tile(s, "picture").get("value") == "Dolby Vision")
# ---- SDR, HDR10, HLG, HDR10+: the normal modes, Dolby Vision Bright and Dark greyed, a normal choice is sent
for hdr, name in ((0, "SDR"), (1, "HDR10"), (4, "HLG"), (5, "HDR10+")):
    start(hdr=hdr, dv=0)
    goto("picture")
    keys("ok")
    s = state()
    check(name + ": the normal modes usable, Dolby Vision Bright and Dark greyed, AI checked, Custom back",
          s["menu"].get("page") == "Picture mode" and greyed(s, DV) and enabled(s, ["AI picture", "Sport", "Office"])
          and row(s, "AI picture").get("checked") == "true" and s["menu"].get("signal") != "dolby"
          and row(s, "Custom").get("visible") == "true")
    keys("down", "ok")
    s = state()
    check(name + ": Sport is sent (setPictureMode), no Dolby Vision call", s["hal"].get("pm") != "10"
          and s["hal"].get("dv") == "0" and row(s, "Sport").get("checked") == "true")
done("dv")
