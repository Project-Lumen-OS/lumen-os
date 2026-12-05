#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""X50 quick menu key walk of eye protection on an emulator (test APK of test/ui/build.sh, never a projector): presses
remote keys with adb and CHECKS the tile, the eye page, the stock question and the fake vendor store after each step,
read from `dumpsys activity org.lumen.x50.projector/.MenuWalkActivity` (MenuWalkActivity.dump).
python3 eye_ui_test.py SERIAL   (adb from $ADB). One PASS/FAIL line per check, exit 1 on any failure."""
from walk import check, done, goto, keys, row, sh, start, state, PKG

sh("cmd locale set-app-locales %s --locales en-US" % PKG)
# ---- the tile: OK turns protection off only after the stock question, Cancel / BACK sends nothing
start(eye="on", mode=0)
goto("eye")
s = state()
check("focus on the eye tile, value Follow mode (stock name)", s["focus"].get("key") == "eye" and s["tile"].get("value") == "Follow mode")
keys("ok")
s = state()
check("tile OK while on: the stock question, nothing written", s["menu"].get("page") == "Turn off eye protection?"
      and s["hal"]["on"] == "true" and s["hal"]["writes"] == "0" and s["focus"].get("title") == "Cancel")
check("while asked the tile still shows the device value", s["tile"].get("value") == "Follow mode" and s["menu"].get("value") == "follow")
keys("back")
s = state()
check("BACK on the question: card again, nothing written, still Follow mode", s["menu"].get("depth") == "1"
      and s["hal"]["writes"] == "0" and s["hal"]["on"] == "true" and s["tile"].get("value") == "Follow mode")
keys("ok", "up", "ok")
s = state()
check("Turn off: vendor off, installer copy 0, tile Off with the crossed eye", s["hal"]["on"] == "false" and s["hal"]["prop"] == "0"
      and s["tile"].get("value") == "Off" and s["menu"].get("eyeoff") == "true" and s["menu"].get("depth") == "1")
keys("ok")
s = state()
check("tile OK while off: the turn on question", s["menu"].get("page") == "Turn on eye protection?" and s["hal"]["on"] == "false")
keys("up", "ok")
s = state()
check("Turn on: vendor on in the mode used last, installer copy 1 at once, tile Follow mode", s["hal"]["on"] == "true"
      and s["hal"]["mode"] == "0" and s["hal"]["prop"] == "1" and s["tile"].get("value") == "Follow mode" and s["menu"].get("eyeoff") == "false")
# ---- the eye page: the switch and the two stock modes, no second row with the page's name
keys("right")
s = state()
titles = [r.get("title") for r in s["rows"] if r.get("title")]
check("eye page = switch + Follow mode + Peace of mind mode (stock more_eye_state)", s["menu"].get("page") == "Eye protection"
      and titles == ["Eye protection", "Follow mode", "Peace of mind mode"])
check("switch on, Follow mode checked, focus on it", row(s, "Eye protection").get("checked") == "true"
      and row(s, "Follow mode").get("checked") == "true" and s["focus"].get("title") == "Follow mode")
keys("down", "ok")
s = state()
check("Peace of mind mode while on: 126(1), no question", s["hal"]["mode"] == "1" and s["menu"].get("page") == "Eye protection"
      and row(s, "Peace of mind mode").get("checked") == "true" and row(s, "Follow mode").get("checked") == "false")
keys("up", "up", "ok")
s = state()
check("the switch asks before off", s["menu"].get("page") == "Turn off eye protection?" and s["hal"]["on"] == "true")
keys("back")
s = state()
check("BACK: still on, the modes still there", s["hal"]["on"] == "true" and row(s, "Peace of mind mode").get("visible") == "true")
keys("ok", "up", "ok")
s = state()
check("switch off: vendor off, modes hidden, copy 0", s["hal"]["on"] == "false" and s["hal"]["prop"] == "0"
      and row(s, "Eye protection").get("checked") == "false" and row(s, "Follow mode").get("visible") == "false"
      and row(s, "Peace of mind mode").get("visible") == "false")
keys("ok", "up", "ok")
s = state()
check("switch on again: the mode used last (Peace of mind) comes back", s["hal"]["on"] == "true" and s["hal"]["mode"] == "1"
      and row(s, "Peace of mind mode").get("checked") == "true" and row(s, "Peace of mind mode").get("visible") == "true")
done("eye")
