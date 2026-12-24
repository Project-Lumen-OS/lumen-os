#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""mutate_keys.py: mutants of the developer card key routing (2026-11-21: OK on the gear of the quick menu over
the signal panel switched the panel's option). Each mutant puts one rule back the old or a wrong way in a scratch copy
of the files it touches, runs test/run.sh on that copy, and must turn it red. Run: python3 test/mutate_keys.py
"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.abspath(os.path.join(HERE, "..", "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "apps"))
import lumen_apps  # noqa: E402  (one reader of recipes and menus, tools/apps/app)
SIG = "apps/core/lumen-signal/src/org/lumen/signal/"
SEN = "apps/core/lumen-sensors/src/org/lumen/sensors/"
TIP = "apps/tvinput/src/org/lumen/tvinput/PlugTipWindow.java"
HOST = "apps/LumenProjector/core/src/org/lumen/projector/ui/OverlayHost.java"
FIN = "apps/core/lumen-updater/src/org/lumen/updater/FinishScreen.java"
MUTANTS = [
    ("panel takes OK without its focus", SIG + "OkHold.java",
     "return panelHasKeys ? Shown.SHEET : Shown.NONE;", "return Shown.SHEET;"),
    ("BACK taken in the full panel", SIG + "OkHold.java",
     "owned = k == Key.OK ? shown == Shown.SHEET : shown == Shown.HOME_CARD;", "owned = shown == Shown.SHEET;"),
    ("BACK armed in the full panel", SIG + "OkHold.java",
     "armed = k == Key.OK ? shown != Shown.NONE : shown == Shown.CARD;", "armed = shown != Shown.NONE;"),
    ("held BACK hides nothing", SIG + "OkHold.java",
     "return shown == Shown.CARD ? Act.HIDE : Act.NONE;", "return Act.NONE;"),
    ("timer due in the past", SIG + "OkHold.java", "return Math.max(due, now);", "return due;"),
    ("CardHold ignores the panel's focus", SIG + "CardHold.java", "card.hasKeys(), KeyHook", "true, KeyHook"),
    ("CardHold ignores the app's windows", SIG + "CardHold.java", "KeyHook.appHasKeys(), askHome", "false, askHome"),
    ("CardHold timer at due", SIG + "CardHold.java",
     "OkHold.timerAt(s.due, SystemClock.uptimeMillis())", "s.due"),
    ("CardHold BACK as any key", SIG + "CardHold.java",
     "KeyEvent.KEYCODE_BACK ? OkHold.Key.BACK", "KeyEvent.KEYCODE_BACK + 1 == 0 ? OkHold.Key.BACK"),
    ("overlay window focus not asked", SIG + "OverlayWindow.java", " && root.hasWindowFocus(); }", "; }"),
    ("card window stays not focusable", SIG + "CardKeys.java",
     "p.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;", ""),
    ("pinned card back at once", SIG + "PanelToggle.java",
     "        held = false;\n        if (pinned) dismissed = true;\n        return mode;\n    }\n\n    /** The full panel on screen",
     "        held = false;\n        return mode;\n    }\n\n    /** The full panel on screen"),
    ("menu windows not reported", "apps/LumenProjector/core/src/org/lumen/projector/ui/OverlayHost.java",
     "KeyHook.windowFocus(this, hasFocus);", ""),
    ("a stopped activity keeps the keys", SIG + "CardHold.java",
     "@Override public void onActivityStopped(Activity a) { KeyHook.windowFocus(a, false); }",
     "@Override public void onActivityStopped(Activity a) {}"),
    ("activities not followed", SIG + "CardHold.java", "        followActivities(sApp);\n", ""),
    ("sensor card without the hint", SEN + "SensorWindow.java", "box.addView(w.cardHint(look), w.margins(0, 14, 0, 0));", ""),
    ("signal card without the pin mark", SIG + "SignalWindow.java", "if (pinned) top.addView(", "if (false) top.addView("),
    # 2026-11-23, one rule for every overlay: nothing is an overlay's while a Lumen panel is in front
    ("an overlay acts under a Lumen panel in front", SIG + "OkHold.java",
     "if (appHasKeys || !mode.visible()) return Shown.NONE;", "if (!mode.visible()) return Shown.NONE;"),
    ("overlay takes keys under a panel in front", SIG + "OverlayWindow.java",
     "&& !folding && !KeyHook.appHasKeys(); }", "&& !folding; }"),
    ("overlay added focusable whatever is in front", SIG + "OverlayWindow.java",
     "focusFlags(flags, takesKeys()));", "flags);"),
    ("overlay never takes the keys back", SIG + "OverlayWindow.java",
     "            okDown = false;\n            if (takesKeys()) root.requestFocus();\n", "            okDown = false;\n"),
    ("overlays not told of panels", SIG + "OverlayWindow.java", "        KeyHook.watch(OverlayWindow::panelsChanged);\n", ""),
    ("panels in front not counted", "apps/core/lumen-remote/src/org/lumen/remote/keys/KeyHook.java",
     "return !FOCUSED.isEmpty() || !FRONT.isEmpty();", "return !FOCUSED.isEmpty();"),
    ("focus change not told", "apps/core/lumen-remote/src/org/lumen/remote/keys/KeyHook.java",
     "if (put(FOCUSED, window, focused)) changed();", "put(FOCUSED, window, focused);"),
    ("menu panel not in front", "apps/LumenProjector/core/src/org/lumen/projector/ui/OverlayHost.java",
     "== 0) KeyHook.front(p, true);", "== 0) { }"),
    ("menu panel stays in front after dismiss", "apps/LumenProjector/core/src/org/lumen/projector/ui/OverlayHost.java",
     "        p.showing = false;\n        KeyHook.front(p, false);\n", "        p.showing = false;\n"),
    ("resumed screen not in front", SIG + "CardHold.java",
     "onActivityResumed(Activity a) { KeyHook.front(a, true); }", "onActivityResumed(Activity a) {}"),
    ("wall colour screen not in front", "apps/core/lumen-wallcolor/src/org/lumen/wallcolor/WallColorWindows.java",
     "            if (focusable) KeyHook.front(host, true);\n", ""),
    # 2026-11-30, BACK over the home screen closes the small card (X50 beta24: the sensor card stayed on Home)
    ("home: the card never over the home screen", SIG + "OkHold.java",
     "return homeInFront ? Shown.HOME_CARD : Shown.CARD;", "return Shown.CARD;"),
    ("home: BACK there passes to Home", SIG + "OkHold.java",
     "owned = k == Key.OK ? shown == Shown.SHEET : shown == Shown.HOME_CARD;", "owned = k == Key.OK && shown == Shown.SHEET;"),
    ("home: BACK there taken but closes nothing", SIG + "OkHold.java",
     "if (k == Key.BACK) return new Step(true, Act.CLOSE, -1);", ""),
    ("home: BACK there takes the keys like a held one", SIG + "OkHold.java",
     "if (k == Key.BACK) return new Step(true, Act.CLOSE, -1);", "if (k == Key.BACK) return new Step(true, Act.HIDE, -1);"),
    ("home: a held OK there opens nothing", SIG + "OkHold.java",
     "return shown == Shown.CARD || shown == Shown.HOME_CARD ? Act.EXPAND : Act.NONE;",
     "return shown == Shown.CARD ? Act.EXPAND : Act.NONE;"),
    ("home: CardHold never asks for the home screen", SIG + "CardHold.java",
     "askHome && HomeScreen.inFront(sApp))", "false)"),
    ("home: CardHold asks at every key", SIG + "CardHold.java",
     "shownNow(k == OkHold.Key.BACK && down && e.getRepeatCount() == 0)", "shownNow(true)"),
    ("home: CardHold drops the close", SIG + "CardHold.java", "            case CLOSE: card.close(); break;\n", ""),
    ("home: the sensor card's close does nothing", SEN + "SensorPanel.java",
     "@Override public void close() { show(TOGGLE.dismiss()); }", "@Override public void close() {}"),
    ("home: the signal card's close does nothing", SIG + "SignalPanel.java",
     "@Override public void close() { apply(TOGGLE.dismiss()); }", "@Override public void close() {}"),
    ("home: HomeScreen ignores an alias target", SIG + "HomeScreen.java",
     "ri.activityInfo.targetActivity != null ? ri.activityInfo.targetActivity : ri.activityInfo.name",
     "ri.activityInfo.name"),
    ("home: HomeScreen any task is home", SIG + "HomeScreen.java", "return top != null && top.equals(home(c));",
     "return top != null;"),
    # 2026-11-29, the HDMI plug tip of the input app takes the keys as stock HDMITipWindowManager, nothing more
    ("plug tip over open Lumen panels", TIP, "        hideMenus();\n        mTip.show(", "        mTip.show("),
    ("plug tip closes the panels after it shows", TIP,
     "        hideMenus();\n        mTip.show(inputId, HdmiInputs.labelOf(mApp, inputId));\n",
     "        mTip.show(inputId, HdmiInputs.labelOf(mApp, inputId));\n        hideMenus();\n"),
    ("plug tip menu hide is no close of system dialogs", TIP,
     "new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).putExtra(\"reason\", REASON_MENU_HIDE)",
     "new Intent(\"org.lumen.tvinput.MENU_HIDE\").putExtra(\"reason\", REASON_MENU_HIDE)"),
    ("menu panels stay on a close of system dialogs", HOST,
     "        if (current != null) dismissAll(false);\n        closeTool();",
     "        closeTool();"),
    ("cancelled plug tip card takes the keys", TIP,
     "        mLp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;\n        attach();\n",
     "        mLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;\n        attach();\n"),
    ("cancelled plug tip card asks the focus", TIP,
     "        mLp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;\n        attach();\n",
     "        mLp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;\n        attach();\n"
     "        mRoot.requestFocus();\n"),
    ("plug tip never takes the keys", TIP,
     "        mLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;\n        attach();\n"
     "        mRoot.requestFocus();",
     "        attach();\n        mRoot.requestFocus();"),
    ("plug tip built as a passive window", TIP,
     "mLp = Overlays.panel(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,\n"
     "                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);",
     "mLp = Overlays.passive(c, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,\n"
     "                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);"),
    ("Lumen Info overlay takes the keys", "support/apps/LumenInfo/src/org/lumen/info/OverlayService.java",
     "lp = Overlays.passive(this, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,",
     "lp = Overlays.panel(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,"),
    # 2026-12-02, the updater's finishing notice holds the keys for the seconds of the last copy, nothing more
    ("finishing notice lets the keys through", FIN,
     "root.setOnKeyListener((v, code, e) -> true);", "root.setOnKeyListener((v, code, e) -> false);"),
    ("finishing notice never asks the focus", FIN, "            root.requestFocus();\n", ""),
    ("finishing notice stays after the step", FIN,
     "            c.getSystemService(WindowManager.class).removeView(view);\n", ""),
    ("finishing notice built as a passive window", FIN,
     "WindowManager.LayoutParams lp = Overlays.panel(WindowManager.LayoutParams.MATCH_PARENT,",
     "WindowManager.LayoutParams lp = Overlays.passive(c, WindowManager.LayoutParams.MATCH_PARENT,"),
]


# the mutants of other apps' files need their module copied (a linked module would be edited in the real tree)
COPIED = ("apps/core/lumen-signal", "apps/core/lumen-sensors", "apps/core/lumen-remote", "apps/LumenProjector/core",
          "apps/core/lumen-wallcolor", "apps/tvinput", "support/apps/LumenInfo", "apps/core/lumen-updater")


def scratch():
    """A tree that links everything but the copied modules, so the suite reads the real recipes, devices and apps. image-plan
    is a link too, so nothing may be built there: the program of the checkout reads the recipes."""
    os.environ.setdefault("LUMEN_APPS", lumen_apps.ask(G, "class-path").strip())
    tmp = tempfile.mkdtemp(prefix="mut_keys_")

    def mirror(rel):
        os.makedirs(os.path.join(tmp, rel), exist_ok=True)
        for e in os.listdir(os.path.join(G, rel)):
            sub = os.path.join(rel, e) if rel else e
            if sub in COPIED:
                shutil.copytree(os.path.join(G, sub), os.path.join(tmp, sub), symlinks=True)
            elif any(c.startswith(sub + "/") for c in COPIED):
                mirror(sub)
            else:
                os.symlink(os.path.join(G, sub), os.path.join(tmp, sub))
    mirror("")
    return tmp


def suite(tmp):
    r = subprocess.run(["bash", os.path.join(tmp, "apps/core/lumen-signal/test/run.sh")],
                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    out = r.stdout.decode("utf-8", "replace").splitlines()
    return r.returncode, [l for l in out if l.startswith("FAIL") or "error:" in l]


def main():
    tmp = scratch()
    try:
        rc, why = suite(tmp)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    if rc != 0:
        print("BROKEN scratch: the unmutated copy is red: %s" % why[:3])
        return 2
    print("ok   unmutated scratch green")
    killed, alive = 0, []
    for name, rel, old, new in MUTANTS:
        tmp = scratch()
        try:
            p = os.path.join(tmp, rel)
            text = open(p, encoding="utf-8").read()
            if text.count(old) != 1:
                alive.append(name + " (anchor not found once)")
                print("ALIVE   %s (anchor not found once)" % name)
                continue
            open(p, "w", encoding="utf-8").write(text.replace(old, new))
            rc, why = suite(tmp)
            if rc != 0:
                killed += 1
                print("killed  %-40s %s" % (name, why[0][:90] if why else ""))
            else:
                alive.append(name)
                print("ALIVE   " + name)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
    print("mutate_keys: %d killed, %d alive" % (killed, len(alive)))
    return 1 if alive else 0


if __name__ == "__main__":
    sys.exit(main())
