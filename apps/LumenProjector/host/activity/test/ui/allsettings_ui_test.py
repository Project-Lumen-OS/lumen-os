#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""X50 All settings key walk on an emulator (test APK of test/ui/build.sh, never a projector), X50 live audit
2026-11-24: the rail as stock 1.3.38 (Picture correction with the projection rows, Picture, Network, Input source,
Bluetooth, Sound, General with Eye protection, For developers), no Projection and no Eye protection category. Presses
remote keys with adb and CHECKS the rail, the General entry to the eye page and BACK from it.
python3 allsettings_ui_test.py SERIAL   (adb from $ADB). One PASS/FAIL line per check, exit 1 on any failure."""
from walk import check, done, keys, row, sh, start, state, to_round, PKG

sh("cmd locale set-app-locales %s --locales en-US" % PKG)
start(eye="on", mode=0)
check("focus on the gear", to_round("general"))
keys("ok")
s = state()
cats = s["cats"].get("keys", "").split(",")
want = ["keystone", "picture", "network", "source", "bluetooth", "sound", "general", "developer"]
check("the rail is the stock one (%s)" % ",".join(cats), [c for c in cats if c != "focus"] == want)
check("no Projection category (its rows are on Picture correction)", "projection" not in cats)
check("no Eye protection category (it is in General, stock more_eye_state)", "eye" not in cats)
for _ in range(len(cats)):                              # down the rail to General (All settings opens on Picture)
    if state()["menu"].get("page") == "All settings":
        break
    keys("down")
s = state()
check("General shown (%s)" % s["menu"].get("page"), s["menu"].get("page") == "All settings")
eye = next((r for r in s["rows"] if r.get("value") == "Follow mode"), {})
check("General has the Eye protection entry with its state (Follow mode)", bool(eye))
keys("right")
for _ in range(12):
    if state()["focus"].get("value") == "Follow mode":
        break
    keys("down")
s = state()
check("focus on the eye entry", s["focus"].get("value") == "Follow mode")
keys("ok")
s = state()
check("OK opens the eye page with the switch on and the modes", s["menu"].get("page") == eye.get("title")
      and any(r.get("class") == "ToggleRow" and r.get("checked") == "true" for r in s["rows"]))
keys("back")
s = state()
check("BACK: General again, focus on the entry", s["menu"].get("page") == "All settings" and s["focus"].get("value") == "Follow mode")
check("nothing written by the walk", s["hal"].get("writes") == "0")
done("allsettings")
