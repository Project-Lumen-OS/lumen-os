#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The projector's autofocus tips (focus event 336, core AfTips / AfTipsOverlay) in the MT9681 app: the family's focus
sink hands 336 to the tips after the keystone screen and before the card, the app takes both classes, every autofocus
the app starts shows its notice through focusNotice (the stock pill on the models whose projector draws the tips, the
short notice elsewhere) and nothing else shows the short notice, and the window is the passive overlay (never
focusable). Files are found by what they hold, so a renamed class keeps the check.  python3 check_wiring.py GSI_ROOT"""
import os
import re
import sys

G = sys.argv[1]
FAILS = []


def read(*p):
    with open(os.path.join(G, *p), encoding="utf-8") as f:
        return f.read()


def sources(*top):
    out = {}
    for d, _, files in os.walk(os.path.join(G, *top)):
        for f in files:
            if f.endswith(".java"):
                out[os.path.relpath(os.path.join(d, f), G)] = open(os.path.join(d, f), encoding="utf-8").read()
    return out


def check(what, ok):
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        FAILS.append(what)


family = sources("vendors", "xgimi", "hal", "mt9681-aidl", "src")
sinks = [p for p, s in family.items() if "AfTipsOverlay.onFocusEvent(" in s]
check("one focus sink hands events to the tips: %s" % sinks, len(sinks) == 1)
if sinks:
    fe = family[sinks[0]]
    ak = fe.find("if (AkScreen.onFocusEvent(type, value)) return;")
    tips = fe.find("AfTipsOverlay.onFocusEvent(app, type, value)")
    card = fe.find("AfCardOverlay.onFocusEvent(type);")
    check("focus sink: 336 to the tips after the keystone screen, before the card", 0 < ak < tips < card)
    check("focus sink: the tips take the app context set at install",
          "sApp = c.getApplicationContext();" in fe
          and "if (app != null && AfTipsOverlay.onFocusEvent(app, type, value)) return;" in fe)
core = read("vendors", "xgimi", "platforms", "mt9681", "app", "LumenProjector.core").split()
check("the MT9681 app takes AfTips and AfTipsOverlay",
      "src/org/lumen/projector/AfTips.java" in core and "src/org/lumen/projector/AfTipsOverlay.java" in core)
host = sources("apps", "LumenProjector", "host", "activity", "src")
owner = [p for p, s in host.items() if "static void focusNotice(Context c)" in s]
check("one focusNotice: %s" % owner, len(owner) == 1)
if owner:
    s = host[owner[0]]
    check("focusNotice: the pill on the tips models, the short notice elsewhere",
          "if (ModelMenu.AF_TIPS.contains(ModelMenu.of(App.bootModel()))) AfTipsOverlay.started(c);" in s
          and "else TvFocus.toast(c, R.string.focusing, false);" in s)
menus = [p for p, s in host.items() if "static final java.util.Set<ModelMenu> AF_TIPS =" in s]
check("the tips models are the family's model data (ModelMenu.AF_TIPS): %s" % menus, len(menus) == 1)
toasts = sum(s.count("R.string.focusing") for s in host.values())
check("the short notice only in focusNotice (%d)" % toasts, toasts == 1)
pair = re.compile(r"focusNotice\((?:c|app|this)\);\n\s*(?:KeyReceiver\.)?autoFocus\((?:c|app|getApplicationContext\(\))\);")
starts = sum(len(pair.findall(s)) for s in host.values())
check("the key, the home panel tile and both menu rows show focusNotice before autoFocus (%d)" % starts, starts == 4)
ov = read("apps", "LumenProjector", "core", "src", "org", "lumen", "projector", "AfTipsOverlay.java")
check("AfTipsOverlay: the passive overlay window (never focusable), no activity",
      "Overlays.passive(app," in ov and "startActivity" not in ov and "FLAG_NOT_FOCUSABLE" not in ov)
check("AfTipsOverlay: the black layer added after the pill (stock draws it over the pill)",
      0 < ov.find("root.addView(pill(app), pl);") < ov.find("root.addView(black,"))
check("AfTipsOverlay: a show restarts the self-cancel", "MAIN.postDelayed(AUTO_CANCEL, ms);" in ov
      and "show(c, s.pill, s.alpha, AfTips.AUTO_CANCEL_MS);" in ov)
strings = read("apps", "core", "lumen-common-strings", "res", "values", "lumen_strings.xml")
check("the pill text: lumen_af_in_progress", 'name="lumen_af_in_progress">Auto focus in progress<' in strings)
print(("ok   " if not FAILS else "FAIL ") + "aftips wiring: %d red" % len(FAILS))
sys.exit(1 if FAILS else 0)
