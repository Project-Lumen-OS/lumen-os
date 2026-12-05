#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""X50 quick menu key walk of the theme button on an emulator (test APK of test/ui/build.sh, never a projector), X50
live audit 2026-11-24: after a theme press All settings of the same window stayed in the old theme, and the line under
the clock kept the old mode. Presses remote keys with adb and CHECKS after each step: the line under the clock is the
theme button's name, All settings opened from the same window has the rail card in the theme's panel colour now.
python3 theme_ui_test.py SERIAL   (adb from $ADB). One PASS/FAIL line per check, exit 1 on any failure."""
from walk import check, done, keys, sh, start, state, to_round, PKG

sh("cmd locale set-app-locales %s --locales en-US" % PKG)
sh("am force-stop com.google.android.katniss")          # an assistant setup screen left from another walk
start()
check("focus on the theme button", to_round("theme"))
for press in range(3):                                  # Light, Dark, Auto in some order: every mode once
    before = state()["theme"].get("mode")
    keys("ok")
    s = state()
    t = s["theme"]
    check("press %d: the mode changed (%s -> %s)" % (press + 1, before, t.get("mode")), t.get("mode") != before)
    check("press %d: the line under the clock is the button's name now (%s)" % (press + 1, t.get("clock")),
          t.get("clock") not in (None, "None", "null") and t.get("clock") == t.get("tile"))
    check("press %d: the menu stays open, focus on the theme button" % (press + 1),
          s["menu"].get("showing") == "true" and s["focus"].get("key") == "theme")
    check("press %d: to the gear" % (press + 1), to_round("general"))
    keys("ok")
    s = state()
    t = s["theme"]
    check("press %d: All settings opened from the same window" % (press + 1), t.get("allmode") == "true")
    check("press %d: its rail card in the theme's colour now (%s, theme %s)" % (press + 1, t.get("allpanel"), t.get("stylepanel")),
          t.get("allpanel") not in (None, "None", "0") and t.get("allpanel") == t.get("stylepanel"))
    keys("back")                                        # All settings -> the card on the gear
    check("press %d: BACK lands on the card" % (press + 1), state()["menu"].get("depth") == "1")
    to_round("theme")
done("theme")
