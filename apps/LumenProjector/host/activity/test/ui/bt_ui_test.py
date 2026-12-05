#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""X50 quick menu key walk of the Bluetooth tile on an emulator (test APK of test/ui/build.sh, never a projector), X50
live audit 2026-11-24: the tile opened Android's Remotes and accessories and BACK did not come back. Presses remote
keys with adb and CHECKS: OK on the tile opens the menu's Bluetooth page (no other app in front), its first row is Add
more devices, OK on it opens the search page, BACK comes back to the page, BACK again to the card on the tile.
python3 bt_ui_test.py SERIAL   (adb from $ADB). One PASS/FAIL line per check, exit 1 on any failure."""
from walk import check, done, front, goto, keys, row, sh, start, state, PKG

sh("cmd locale set-app-locales %s --locales en-US" % PKG)
start()
check("focus on the Bluetooth tile", goto("bluetooth"))
keys("ok")
s = state()
check("OK opens the menu's Bluetooth page (%s)" % s["menu"].get("page"), s["menu"].get("page") == "Bluetooth"
      and s["menu"].get("showing") == "true" and s["menu"].get("depth") == "2")
check("no other app in front (%s)" % front(), front().startswith(PKG))
check("Add more devices is on the page", bool(row(s, "Add more devices")))
check("focus on the page's first row", s["focus"].get("title") == "Add more devices")
keys("ok")
s = state()
check("OK on Add more devices opens the search page", s["menu"].get("page") == "Add more devices" and s["menu"].get("depth") == "3")
check("still no other app in front", front().startswith(PKG))
keys("back")
s = state()
check("BACK: the Bluetooth page again", s["menu"].get("page") == "Bluetooth" and s["menu"].get("depth") == "2")
keys("back")
s = state()
check("BACK again: the card, focus on the Bluetooth tile", s["menu"].get("depth") == "1" and s["focus"].get("key") == "bluetooth")
done("bluetooth")
