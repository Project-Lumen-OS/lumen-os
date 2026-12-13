#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Wiring of the shared tool key rule (org.lumen.menu.KeyTools) in every projector app (Z9X, HB, Play 6, X50 / RS30).

KeyToolsTest proves the rule and the window hosts; this checks the device glue it relies on, by exact source lines:
  - every KeyReceiver asks the rule first: the gear's short press toggles the quick menu only when no tool took it, its
    long press and the remote's own gear hold (gearLong) run only then; the X50 never over the eye-protection cover;
  - the manual focus of the Z9X, RS 20, HB and Play 6 is a tool window (ToolWindow: an overlay window of the host, in
    front when it is added, gone when it closes), never an activity: a tool activity paused the player in front and DRM
    Play Lite restarted its stream when manual focus closed (LR-PVFCD0); the overlay host closes it on HOME and sleep;
  - the X50 manual focus, corner and lens screens are tool screens (ToolActivity: in front at onResume, gone at
    onPause) with their menu key; manual focus closes on it as on every other key;
  - every panel whose hint names Menu (fine corner adjustment, zoom card, Play 6 zoom and shift card) is a tool panel;
  - no per-screen copy of the rule is left (Play6ZoomShiftPanel.onMenuKey, the X50 EXTRA_RESET path);
  - no timer closes a manual focus screen (2026-11-28, no idle close on any family; test/ui/focus_idle_walk.py
    proves it on the emulator): the only delayed post left there is the core mouse wheel's 200 ms stop.

  python3 apps/core/lumen-menu/test/keytools/wiring.py [GSI_ROOT]
"""
import os, re, sys

Z, HB, P6, X = ("apps/LumenProjector/core/src/org/lumen/projector/", "apps/LumenProjector/src/org/lumen/projector/",
                "vendors/xgimi/hal/play6-hidl/src/org/lumen/projector/", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/")
GEAR_SHORT = ("        if (action == KeyEvent.ACTION_UP && GEAR.up(ev.getDownTime(), ev.isCanceled()) && !KeyTools.menuKey(false)) {\n"
              "            QuickPanel.gearShort(ctx);")
GEAR_LONG = "    private static void gearLong(Context ctx) {\n        if (KeyTools.menuKey(true)) return;"
MF_TOOL = "public final class ManualFocusWindow extends ToolWindow {"
MF_MENU = "    public void onMenuKey(boolean held) {\n        motor.stop();\n        close();\n    }"
MF_OPEN = "            new ManualFocusWindow(Family.focusMotor(app)).show(app);"
TW = "apps/LumenProjector/core/src/org/lumen/projector/ui/ToolWindow.java"
OH = "apps/LumenProjector/core/src/org/lumen/projector/ui/OverlayHost.java"
TOOL_PANEL = "    protected boolean takesMenuKey() { return true; }"
# (file, what, lines that must be there, lines that must not)
CHECKS = []
# one core KeyReceiver for every gmpf family and the Play 6 (step 3b part 4)
CHECKS.append((Z + "KeyReceiver.java", "the gear asks the tool rule before the quick menu and the long action",
               [GEAR_SHORT, GEAR_LONG, "import org.lumen.menu.KeyTools;"], ["Play6ZoomShiftPanel.onMenuKey"]))
# one ManualFocusWindow in the core for every gmpf family (HB since step 2c, Play 6 since step 3b); the Play 6 corner
# card is the core feature Play6KeystonePanel (step 3b part 7). LR-PVFCD0: a window of the overlay host, no activity
CHECKS.append((Z + "ManualFocusWindow.java", "manual focus is a tool window the gear closes, opened without an activity",
               [MF_TOOL, MF_MENU, MF_OPEN], ["startActivity(", "extends ToolActivity", "Intent"]))
CHECKS += [
    (TW, "a tool window is an overlay window of the host, in front when added, gone when closed",
     ["        if (!h.addTool(this, r, lp)) return false;", "        KeyTools.shown(this);",
      "        KeyTools.gone(this);", "        if (host != null && r != null) host.removeTool(this, r);",
      "        WindowManager.LayoutParams lp = OverlayHost.fullscreenParams();"], ["startActivity(", "extends Activity",
                                                                             "import android.app.Activity;"]),
    (OH, "the overlay host closes the tool window on HOME, recents, the assistant and sleep",
     ["                    onCloseSystemDialogs(i.getStringExtra(\"reason\"));",
      "        if (current != null) dismissAll(false);\n        closeTool();",
      "    public void onScreenOff() {\n        dismissAll(false);\n        closeTool();"], []),
]
# no manual focus activity is declared any more: every manifest the overlay host apps are built from
for mf in ("apps/LumenProjector/core/AndroidManifest.xml", "devices/g0058/app/LumenProjector.manifest.xml",
           "devices/g0130/app/LumenProjector.manifest.diff"):
    CHECKS.append((mf, "no manual focus activity (it pauses the player under it)", [], [".ManualFocus"]))
for kst in ("panel/ManualKeystonePanel.java", "panel/Play6KeystonePanel.java"):
    CHECKS.append((Z + kst, "the fine corner adjustment is a tool panel (Menu: view)",
                   [TOOL_PANEL, "            case KeyEvent.KEYCODE_MENU:"], []))
    # keystone-fine-1211: the held gear switches pixel steps (org.lumen.menu.KeystoneStep), every move takes the step
    CHECKS.append((Z + kst, "the held gear switches 1-pixel steps, the arrows and the held-key lead take the step",
                   ["    protected void onMenuHeld() {\n        boolean on = step.toggle();\n",
                    "    private final KeystoneStep step = KeystoneStep.stock();\n",
                    "            float wantX = tx[corner] + dx * step.x() * mult, wantY = ty[corner] + dy * step.y() * mult;\n",
                    "                float lx = lead(repeat) * step.x(), ly = lead(repeat) * step.y();\n",
                    "centred(c, step.pixel() ? fStepPixel : fStepStandard, step.pixel() ? sub : hint, left, cw, hy - dp(152));\n",
                    "            hintPixel = c.getString(R.string.lumen_corner_keys_pixel_gear);\n"],
                   ["STEP_X", "STEP_Y"]))
CHECKS.append(("apps/core/lumen-menu/src/org/lumen/projector/panel/CornerView.java",
               "the MT9681 corner page shows the step under the circle hint and names hold OK",
               ["        centred(c, stepText(), pixelSteps ? stepPaint : sub, w, circleBase + sub.descent() + 8 * s - sub.ascent());\n",
                "        centred(c, pixelKeyText, keys, w, b - 140 * s);\n",
                "    public String stepText() { return pixelSteps ? stepPixel : stepStandard; }\n"], []))
CHECKS.append((Z + "ui/Panel.java", "a tool panel's held gear reaches onMenuHeld (after the auto-hide restart)",
               ["        } else {\n            resetAutoHide();\n            onMenuHeld();\n        }\n"], []))
for app in (Z,):
    CHECKS.append((app + "panel/OpticalZoomPanel.java", "the zoom card is a tool panel (Menu: zoom reset)",
                   [TOOL_PANEL, "        if (code == KeyEvent.KEYCODE_MENU) {"], []))
CHECKS += [
    (Z + "panel/Play6ZoomShiftPanel.java", "the Play 6 zoom and shift card is a tool panel (Menu: side menu)",
     [TOOL_PANEL, "        if (code == KeyEvent.KEYCODE_MENU) {"], ["public static boolean onMenuKey("]),
    (X + "KeyReceiver.java", "the X50 gear asks the tool rule before any menu, never over the cover",
     ["        if (a != GearAction.NOTHING && a != GearAction.COVER_MENU && KeyTools.menuKey(longPress)) return;\n"
      "        switch (a) {"], ["resetCorners(", "EXTRA_RESET"]),
    (X + "FocusActivity.java", "X50 manual focus is a tool screen the gear closes",
     ["public final class FocusActivity extends ToolActivity {", "    @Override public void onMenuKey(boolean held) {\n"
      "        Focuser.stop();\n        finish();"], []),
    (X + "SubtitleMaskActivity.java", "the X50 subtitle mask editor is a tool screen that hides the menu as stock, the gear closes it",
     ["public final class SubtitleMaskActivity extends ToolActivity {", "    @Override public void onMenuKey(boolean held) { back(); }",
      "    @Override public boolean hidesMenu() { return true; }"], []),
    ("apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java",
     "BACK from a screen of a row inside a page keeps the menu on that page and row (the subtitle masks)",
     ["        final Runnable back = section != null ? screenBack(section) : () -> { if (!ours()) show(null, null); };"],
     ["        final Runnable back = backToRow(lastSectionOf(f));"]),
    ("apps/core/lumen-menu/src/org/lumen/projector/ui/ActivityPanelHost.java", "a tool that hides the menu has the panel unseen under it",
     ["        boolean hide = on && KeyTools.frontHidesMenu();",
      "        if (p.root != null) p.root.setAlpha(hide ? 0f : 1f);"], ["p.root.setVisibility(hide"]),
    (X + "CornerActivity.java", "the X50 corner screen is a tool screen (held gear: reset)",
     ["public final class CornerActivity extends ToolActivity {", "        if (held) reset();"], ["EXTRA_RESET"]),
    (X + "LensActivity.java", "the X50 lens screen is a tool screen (held gear: stock MENU; short gear: fine shift steps only on the shift page)",
     ["public final class LensActivity extends ToolActivity {", "        if (closed) return;\n        if (!held) {",
      "            if (shiftPage) {\n                fine = !fine;", "            return;\n        }\n        firstKey();\n        reset();"], []),
    ("apps/core/lumen-menu/src/org/lumen/projector/ui/ToolActivity.java", "a tool screen joins at onResume, leaves at onPause",
     ["        super.onResume();\n        KeyTools.shown(this);", "        KeyTools.gone(this);\n        super.onPause();"], []),
    ("apps/core/lumen-menu/src/org/lumen/projector/ui/ActivityPanelHost.java", "the activity host joins the rule",
     ["        KeyTools.addHost(this);", "public final class ActivityPanelHost implements PanelHost, KeyTools.Host {"], []),
    ("apps/LumenProjector/core/src/org/lumen/projector/ui/OverlayHost.java", "the overlay host joins the rule",
     ["        KeyTools.addHost(this);", "public final class OverlayHost implements KeyTools.Host {"], []),
]
# the gear's short press reaches the user's choice (MenuController.onGearShort: the card or Picture settings) on every
# family: the core QuickPanel, each gmpf / Play 6 Family hook, the owners, the X50 menu
VX = "vendors/xgimi/hal/"
CHECKS += [
    (Z + "panel/QuickPanel.java", "the gear short press goes to the family's menu hook",
     ["    public static void gearShort(Context ctx) {\n        try {\n            Family.menuGearShort(ctx);"], []),
    (VX + "aidl-gmpf/src/org/lumen/projector/Family.java", "Z9X HB: the gear short press to the shared menu owner",
     ["    public static void menuGearShort(Context c) { org.lumen.projector.panel.QuickPanelOwner.gearShort(c); }"], []),
    (VX + "hidl-gmpf/src/org/lumen/projector/Family.java", "Z9X, RS 20: the gear short press to the shared menu owner",
     ["    public static void menuGearShort(Context c) { org.lumen.projector.panel.QuickPanelOwner.gearShort(c); }"], []),
    (VX + "play6-hidl/src/org/lumen/projector/Family.java", "Play 6: the gear short press to its menu owner",
     ["    public static void menuGearShort(Context c) { org.lumen.projector.panel.Play6Menu.quickGearShort(c); }"], []),
    (Z + "panel/QuickPanelOwner.java", "the gmpf owner passes the gear on", ["        ctl(ctx).gearShort();"], []),
    (Z + "panel/QuickPanelController.java", "the gmpf menu takes the gear's choice",
     ["    void gearShort() { ProjectorMenu.get(app).onGearShort(); }"], []),
    (Z + "panel/Play6Menu.java", "the Play 6 menu takes the gear's choice", ["        get(c).onGearShort();"], []),
    (X + "X50Menu.java", "the X50 family menu takes the gear's choice",
     ["    static void gearShort(Context c) {\n        get(c).onGearShort();"], []),
]
# (file, the delayed posts it may keep): any other timer in a manual focus screen could close it while idle
NO_TIMER = [(Z + "ManualFocusWindow.java", ["postDelayed(wheelStop, 200);"]), (TW, []), (X + "FocusActivity.java", [])]
TIMER = re.compile(r"\b(postDelayed|postAtTime|sendMessageDelayed|sendEmptyMessageDelayed|schedule\w*)\(|IDLE_CLOSE")
FILES = sorted({c[0] for c in CHECKS} | {f for f, _ in NO_TIMER})


def main(g):
    bad = 0
    for f, what, need, never in CHECKS:
        try:
            s = open(os.path.join(g, f), encoding="utf-8").read()
        except OSError as e:
            print("FAIL %s: %s" % (f, e)); bad += 1; continue
        miss = [n.splitlines()[0].strip() for n in need if n not in s]
        left = [n for n in never if n in s]
        if miss or left:
            bad += 1
            print("FAIL %s: %s (missing %s%s)" % (f, what, miss, (", still there %s" % left) if left else ""))
        else:
            print("ok   %s: %s" % (f.split("/src/")[0].split("/")[-1] + "/" + os.path.basename(f), what))
    for f, allowed in NO_TIMER:
        s = open(os.path.join(g, f), encoding="utf-8").read()
        timers = [l.strip() for l in s.splitlines() if TIMER.search(l) and l.strip() not in allowed]
        if timers:
            bad += 1
            print("FAIL %s: a timer in manual focus (no idle close, owner 2026-11-28): %s" % (f, timers))
        else:
            print("ok   %s: no timer closes manual focus" % os.path.basename(f))
    print("keytools wiring: %d checks, %s" % (len(CHECKS) + len(NO_TIMER), "all green" if not bad else "%d RED" % bad))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else os.path.abspath(os.path.join(os.path.dirname(__file__), "../../../../.."))))
