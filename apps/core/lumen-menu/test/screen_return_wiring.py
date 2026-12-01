#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""BACK on a screen of another app the menu opens comes back to the menu page and row it came from, on every family
(TITAN tester 2026-11-30: BACK on System language left the menu; stock newsettings sits under the Android page). Source
wiring only: the menu hands the way back to ScreenReturnActivity for every Android settings page and other app's screen
(module rows, the Android settings row of each adapter), every projector manifest declares it so a new system language
does not restart it, and the input picker's rows keep Android's View.isSelected. On an emulator: ui/back_walk.py.
  python3 screen_return_wiring.py GSI_ROOT"""
import os
import re
import sys

G = sys.argv[1]
FAILS = []


def read(p):
    with open(os.path.join(G, p), encoding="utf-8") as f:
        return f.read()


def check(what, ok):
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        FAILS.append(what)


M = "apps/core/lumen-menu/src/org/lumen/projector/"
ms = read(M + "panel/ModuleScreens.java")
for line in ("        if (f == FeatureId.NETWORK_WIFI) return ScreenReturnActivity.open(c, ways(SettingsPage.NETWORK), back);",
             "        if (page(f) != null) return ScreenReturnActivity.open(c, ways(page(f)), back);",
             "        if (f == FeatureId.DEV_SYSTEM_INFO) return ScreenReturnActivity.open(c, java.util.Collections.singletonList(info(c)), back);",
             "        if (f == FeatureId.SETTINGS_CASTING) return ScreenReturnActivity.open(c, java.util.Collections.singletonList(screen(f)), back);",
             "        for (SystemIntent w : SystemIntent.chain(page)) {",
             "            return ScreenReturnActivity.open(c, java.util.Collections.singletonList(new android.content.Intent(c,",
             "                    org.lumen.remote.keys.KeyBindActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)), back);"):
    check("ModuleScreens: " + line.strip(), line in ms.splitlines())
check("ModuleScreens: no other app's screen started past the way back", "c.startActivity(" not in ms
      and "SystemPages.open(" not in ms)
mc = read(M + "panel/MenuController.java")
for line in ("            final Runnable back = held(screenBack(lastSectionOf(f)));",
             "    private Runnable held(Runnable back) { return back == null || screenHold == null ? back : screenHold.apply(back); }",
             "            closeThen(() -> { if (!ModuleScreens.open(app, f, back)) host.toast(R.string.lumen_m_toast_failed); });",
             "        final Runnable back = section != null ? screenBack(section) : () -> { if (!ours()) show(null, null); };",
             "            if (was.equals(locale())) { row.run(); return; }",
             "            app.sendBroadcast(new android.content.Intent(MenuRequest.SHOW_PANEL).setPackage(app.getPackageName())"):
    check("MenuController: " + line.strip(), line in mc.splitlines())
sr = read(M + "ui/ScreenReturnActivity.java")
for line in ("            c.startActivity(new Intent(c, ScreenReturnActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK",
             "                    | Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));",
             "                i.setFlags(w.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK);",
             "            if (startScreen()) return;",
             "        if (r != null) new Handler(Looper.getMainLooper()).postDelayed(r, BACK_DELAY_MS);",
             "        return open(c, java.util.Collections.singletonList(new Intent(android.provider.Settings.ACTION_SETTINGS)), back);"):
    check("ScreenReturnActivity: " + line.strip(), line in sr.splitlines())
# the Android settings row of every family's adapter: the shared way back, never its own start
ADAPTERS = ("apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java",
            "apps/LumenProjector/vendor/xgimi/aidl-gmpf/src/org/lumen/projector/panel/HbMenuFeatures.java",
            "apps/LumenProjector/vendor/xgimi/play6-hidl/src/org/lumen/projector/panel/Play6Features.java",
            "apps/LumenProjector/vendor/xgimi/hidl-gmpf/src/org/lumen/projector/panel/Z9xFeatures.java")
for a in ADAPTERS:
    if not os.path.isfile(os.path.join(G, a)):
        continue
    s = read(a)
    i = s.find("case SETTINGS_SYSTEM:")
    body = s[i:s.find("case ", i + 10)] if i >= 0 else ""
    check(os.path.basename(a) + ": Android settings through ScreenReturnActivity.androidSettings with the way back",
          re.search(r"ScreenReturnActivity\.androidSettings\(app, (Play6Menu\.holdFor\(app, )?back\)", body) is not None)
    check(os.path.basename(a) + ": no own start of Android settings", "ACTION_SETTINGS" not in s)
# Play 6 drops its controller when the menu window closes: it keeps it while such a screen is up (Play6Menu.holdFor)
P6M = "apps/LumenProjector/core/src/org/lumen/projector/panel/Play6Menu.java"
if os.path.isfile(os.path.join(G, P6M)):
    check("Play6Menu holds the controller for a screen the menu opened",
          "            sMenu.setScreenHold(back -> holdFor(app, back));         // an Android page opened from the menu, BACK"
          in read(P6M).splitlines())
    check("Play6Features: Android settings keeps the menu for BACK", "ScreenReturnActivity.androidSettings(app, Play6Menu.holdFor(app, back))"
          in read("apps/LumenProjector/vendor/xgimi/play6-hidl/src/org/lumen/projector/panel/Play6Features.java"))
# every app manifest with the menu's window activity declares the way back, never as noHistory, keeping a new locale
for root, dirs, files in os.walk(os.path.join(G, "apps")):
    dirs[:] = [d for d in dirs if d not in ("build", "test")]
    if "AndroidManifest.xml" not in files:
        continue
    m = open(os.path.join(root, "AndroidManifest.xml"), encoding="utf-8").read()
    m = re.sub(r"<!--.*?-->", "", m, flags=re.S)
    if "org.lumen.projector.ui.PanelActivity" not in m and "org.lumen.projector.panel.TextEditActivity" not in m:
        continue
    rel = os.path.relpath(os.path.join(root, "AndroidManifest.xml"), G)
    d = re.search(r"<activity[^>]*org\.lumen\.projector\.ui\.ScreenReturnActivity[^>]*/>", m, re.S)
    check(rel + ": declares ScreenReturnActivity", d is not None)
    if d:
        a = d.group(0)
        check(rel + ": ScreenReturnActivity keeps its history (BACK returns to it)", "noHistory" not in a)
        check(rel + ": ScreenReturnActivity takes a new language without a restart", re.search(r'configChanges="[^"]*\blocale\b', a) is not None)
        check(rel + ": ScreenReturnActivity in a task of its own", "taskAffinity=\"org.lumen.projector.screenreturn\"" in a)
    k = re.search(r"<activity[^>]*org\.lumen\.remote\.keys\.KeyBindActivity[^>]*/>", m, re.S)
    if k:   # Remote buttons in a task of its own: BACK on it comes back to the task under it, the menu's way back
        check(rel + ": KeyBindActivity in a task of its own", 'android:taskAffinity="org.lumen.remote.keybind"' in k.group(0))
walk = read("apps/core/lumen-menu/test/ui/build.sh")
check("walk APK declares ScreenReturnActivity", "org.lumen.projector.ui.ScreenReturnActivity" in walk)
# the input picker's rows: the radio's own selected state, Android's View.isSelected left alone
fr = read(M + "panel/QpdRowFrame.java")
sp = read(M + "panel/SourcePage.java")
check("QpdRowFrame.Radio: radioSelected, not View.isSelected", "        boolean radioSelected();" in fr.splitlines()
      and "boolean isSelected()" not in fr)
check("SourcePage.PortRow: the radio is selected while its port is on screen",
      "        @Override public boolean radioSelected() { return isChecked(); }" in sp.splitlines() and "isSelected()" not in sp)
check("QpdRowFrame draws a Radio row's selection from radioSelected",
      "boolean sel = row instanceof Radio ? ((Radio) row).radioSelected() : ((CheckRow) row).isChecked();" in fr)
print("screen return: %d problem(s)" % len(FAILS))
sys.exit(1 if FAILS else 0)
