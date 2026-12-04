#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of where a Lumen notice is drawn (ToastRule, ToastCard, TvFocus.toast) and of text that follows the user's
text size (Ui.textSp, TextStyle.sp): each one must turn test/run.sh red
(run.sh green first). JAVA_HOME=... python3 apps/core/lumen-ui/test/mutate.py"""
import os
import shutil
import subprocess
import sys
import tempfile

T = os.path.dirname(os.path.abspath(__file__))
G = os.path.abspath(os.path.join(T, "../../../.."))
UI = "apps/core/lumen-ui/src/org/lumen/ui/"
R, C, F = UI + "ToastRule.java", UI + "ToastCard.java", UI + "TvFocus.java"
O, OR = UI + "theme/Overlays.java", UI + "theme/OverlayRule.java"
W = "apps/LumenProjector/core/src/org/lumen/projector/power/WakeCurtain.java"
U, TS = UI + "theme/Ui.java", UI + "theme/TextStyle.java"
# run.sh reads the theme users across apps (ThemeTest, ThemeFadeTest) and checks the generated theme (tools/theme): the
# apps tree without build outputs and the theme tools
COPY = ("apps", "support/apps", "tools/theme")
MUTANTS = {
    # a role's line height: 0 is the font's own line, never a 0 multiplier (wrapped lines stacked, quick menu rail)
    "line_spacing_raw": (TS, "return line != 0f ? line : 1f;", "return line;"),
    "rail_line_raw": ("apps/core/lumen-menu/src/org/lumen/projector/panel/QpdAll.java",
                      "Theme.Text.MENU_LABEL.lineSpacing()", "Theme.Text.MENU_LABEL.line"),
    "inter_no_weight": ("apps/core/lumen-ui/src/org/lumen/ui/Inter.java", ".setWeight(weight).build();", ".build();"),
    "inter_copy_in_source": ("apps/core/lumen-source/src/org/lumen/source/SourceOsd.java",
                             "Inter.of(c, LINE_WEIGHT, Inter.OPSZ_MIN)",
                             "new Typeface.Builder(c.getAssets(), Theme.Type.FAMILY).build()"),
    # the decision: the system uid keeps the toast, an app with the overlay right gets the card
    "system_check_dropped": (R, "        if (systemToast(uid)) return Way.TOAST;\n", ""),
    "card_always": (R, "return canOverlay ? Way.CARD : Way.TOAST;", "return Way.CARD;"),
    "toast_always": (R, "return canOverlay ? Way.CARD : Way.TOAST;", "return Way.TOAST;"),
    "overlay_right_inverted": (R, "return canOverlay ? Way.CARD : Way.TOAST;", "return canOverlay ? Way.TOAST : Way.CARD;"),
    "system_only_user0": (R, "appId == SYSTEM_UID", "uid == SYSTEM_UID"),
    "phone_not_system": (R, " || appId == PHONE_UID", ""),
    "root_not_system": (R, "uid == ROOT_UID || ", ""),
    "root_any_user": (R, "uid == ROOT_UID ||", "appId == ROOT_UID ||"),
    "app_id_any_range": (R, "int appId = uid % PER_USER_RANGE;", "int appId = uid;"),
    "system_range": (R, "appId == SYSTEM_UID", "appId < 10_000"),
    # the time and the colour
    "lengths_swapped": (R, "return longer ? LONG_MS : SHORT_MS;", "return longer ? SHORT_MS : LONG_MS;"),
    "long_wrong": (R, "LONG_MS = 3_500", "LONG_MS = 5_500"),
    "short_wrong": (R, "SHORT_MS = 2_000", "SHORT_MS = 1_500"),
    "untrusted_not_touchable": (OR, "return !trusted;", "return false;"),
    "trusted_touchable": (OR, "return !trusted;", "return true;"),
    # the wiring in TvFocus.toast
    "decided_as_system": (F, "ToastRule.way(android.os.Process.myUid(),", "ToastRule.way(1000,"),
    "overlay_right_assumed": (F, "android.provider.Settings.canDrawOverlays(app))", "true)"),
    "card_not_replaced": (F, "        ToastCard.hide();\n        ToastRule.Way way", "        ToastRule.Way way"),
    "toast_not_replaced": (F, "        if (shown != null) shown.cancel();\n        shown = null;\n", ""),
    "no_toast_after_failed_card": (F, "            if (ToastCard.show(app, t, px(t, Theme.Space.EDGE), ToastRule.ms(longer))) {",
                                   "            ToastCard.show(app, t, px(t, Theme.Space.EDGE), ToastRule.ms(longer)); {"),
    "card_short_always": (F, "ToastCard.show(app, t, px(t, Theme.Space.EDGE), ToastRule.ms(longer))",
                          "ToastCard.show(app, t, px(t, Theme.Space.EDGE), ToastRule.ms(false))"),
    "card_other_place": (F, "ToastCard.show(app, t, px(t, Theme.Space.EDGE),", "ToastCard.show(app, t, px(t, Theme.Space.PAGE_PAD_H),"),
    "no_main_thread_hop": (F, "        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {\n"
                              "            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> toast(app, text, longer));\n"
                              "            return;\n        }\n", ""),
    # the card window
    "card_keeps_last": (C, "    static boolean show(Context app, View card, int bottom, long ms) {\n        hide();\n",
                        "    static boolean show(Context app, View card, int bottom, long ms) {\n"),
    "card_focusable": (O, "return extra | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE\n", "return extra\n"),
    "card_trusted_always": (O, "        if (trusted) lp.setTrustedOverlay();", "        lp.setTrustedOverlay();"),
    "card_touch_flags_fixed": (O, "(OverlayRule.touchable(trusted) ?", "(false ?"),
    "card_trust_unchecked": (O, "return c.checkSelfPermission(INTERNAL_SYSTEM_WINDOW) == PackageManager.PERMISSION_GRANTED;",
                             "return true;"),
    "card_not_passive": (C, "Overlays.passive(app,", "Overlays.passive(true,"),
    # the system window (the power curtain)
    "system_focusable": (O, "                extraFlags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE\n",
                         "                extraFlags\n"),
    "system_touchable": (O, "| WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);",
                         "| WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);"),
    "system_app_type": (O, "new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,",
                        "new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,"),
    "curtain_own_window": (W, "WindowManager.LayoutParams lp = Overlays.system(ViewGroup.LayoutParams.MATCH_PARENT,\n"
                              "                    ViewGroup.LayoutParams.MATCH_PARENT,",
                           "WindowManager.LayoutParams lp = Overlays.panel(ViewGroup.LayoutParams.MATCH_PARENT,\n"
                           "                    ViewGroup.LayoutParams.MATCH_PARENT,"),
    "card_at_top": (C, "lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;", "lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;"),
    "card_no_fade": (C, "        lp.windowAnimations = android.R.style.Animation_Toast;\n", ""),
    "card_stays": (C, "        MAIN.postDelayed(HIDE, ms);\n", ""),
    "card_failure_hidden": (C, "            return false;\n", "            return true;\n"),
    "hide_keeps_timer": (C, "        MAIN.removeCallbacks(HIDE);\n        View v = shown;", "        View v = shown;"),
    # text that follows the user's text size (Ui.textSp)
    "sp_handed_as_px": (U, "t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(t.getContext(), s.size));",
                        "t.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(t.getContext(), s.size));"),
    "sp_not_set": (U, "        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(t.getContext(), s.size));\n", ""),
    "sp_set_before_role": (U, "        text(t, s, color);\n        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(t.getContext(), s.size));\n",
                           "        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(t.getContext(), s.size));\n        text(t, s, color);\n"),
    "sp_without_scale": (TS, "return design * scale / density;", "return design / density;"),
    "sp_without_density": (TS, "return design * scale / density;", "return design * scale;"),
    "sp_screen_back_to_px": ("apps/tvinput/src/org/lumen/tvinput/BrandCard.java", "Ui.textSp(mLine,", "Ui.text(mLine,"),
    "sp_notice_own_math": (F, "Ui.sp(app, Theme.Text.BODY_STRONG.size)",
                           "Ui.pxf(app, Theme.Text.BODY_STRONG.size) / app.getResources().getDisplayMetrics().density"),
    "sp_installer_in_px": ("apps/live-installer/src/org/lumen/dsuinstall/Look.java",
                           "t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(t.getContext(), design));",
                           "t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.pxf(t.getContext(), design));"),
}


def run(tree):
    p = subprocess.run(["sh", os.path.join(tree, "apps/core/lumen-ui/test/run.sh")], stdout=subprocess.PIPE,
                       stderr=subprocess.STDOUT, text=True)
    return p.returncode, p.stdout


def main():
    work = tempfile.mkdtemp(prefix="lumen-ui-mut-")
    try:
        tree = os.path.join(work, "g")
        for d in COPY:
            src, dst = os.path.join(G, d), os.path.join(tree, d)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            if os.path.isdir(src):
                shutil.copytree(src, dst, ignore=shutil.ignore_patterns("__pycache__", "build", "*.apk", "*.so", "*.zip"))
            else:
                shutil.copy2(src, dst)
        rc, out = run(tree)
        if rc != 0:
            print(out)
            print("run.sh is red without a mutant: fix that first")
            return 1
        alive = []
        for name, (rel, old, new) in MUTANTS.items():
            f = os.path.join(tree, rel)
            src = open(f, encoding="utf-8").read()
            if src.count(old) != 1:
                print(f"BROKEN {name}: anchor found {src.count(old)} times in {rel}")
                alive.append(name)
                continue
            open(f, "w", encoding="utf-8").write(src.replace(old, new))
            try:
                rc, out = run(tree)
            finally:
                open(f, "w", encoding="utf-8").write(src)
            lines = out.splitlines()
            why = next((ln for ln in lines if ln.startswith("FAIL")), "") or \
                next((ln for ln in lines if "error" in ln.lower()), "")
            print(("killed  " if rc else "ALIVE   ") + name + ("   (" + why.strip()[:100] + ")" if rc else ""))
            if not rc:
                alive.append(name)
        print(f"mutants: {len(MUTANTS) - len(alive)}/{len(MUTANTS)} killed" + (f", alive {alive}" if alive else ""))
        return 1 if alive else 0
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
