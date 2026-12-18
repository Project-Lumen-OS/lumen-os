#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""hb_beta6_mutate.py: mutation check of the HB beta6 changes (vendor-held Boost in Performance / Office in the HB
adapter of the shared menu, the stock HB Boost texts, the optical zoom tile, ZoomScale, one-way fit / obstacle coupling, the manual-focus chart). Each mutant breaks one rule in a scratch
copy of apps/LumenProjector (+ the Z9X Hal.java the HB app takes from its recipe); apps/LumenProjector/test/beta6/run.sh must
turn red, and the unmutated copy must pass.  python3 tools/devices/test/hb_beta6_mutate.py"""
import os, shutil, subprocess, sys, tempfile

G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
P = "src/org/lumen/projector/panel/"
BR, ZS, QP, OZ = P + "BoostRules.java", P + "ZoomScale.java", P + "AidlMenuFeatures.java", P + "OpticalZoomPanel.java"
QP_HbKeystoneRows = 'src/org/lumen/projector/panel/HbKeystoneRows.java'
QP_HbPictureRows = 'src/org/lumen/projector/panel/HbPictureRows.java'
GT = P + "HbMenuGates.java"
HAL = "@Z9X/src/org/lumen/projector/Hal.java"
MUT = [
    ("br_perf_only", BR, "pm == PM_PERFORMANCE || pm == PM_OFFICE", "pm == PM_PERFORMANCE"),
    ("br_office_only", BR, "pm == PM_PERFORMANCE || pm == PM_OFFICE", "pm == PM_OFFICE"),
    ("br_perf_wire", BR, "PM_PERFORMANCE = 5;", "PM_PERFORMANCE = 6;"),
    ("br_trust_boolean", BR, "if (lensAfter == want) return BoostOutcome.DONE;", ""),
    ("br_lock_on_enter", BR, "if (!wantOn && lockedByPictureMode(pictureMode))", "if (lockedByPictureMode(pictureMode))"),
    ("br_unreadable_done", BR, "return ret ? BoostOutcome.DONE : BoostOutcome.FAILED;", "return BoostOutcome.DONE;"),
    ("br_explain_without_boost", BR, "Boolean.TRUE.equals(boost) && lockedByPictureMode", "lockedByPictureMode"),
    ("br_ca_always", BR, "userBoost(boost, boostStep) && !lockedByPictureMode(pictureModeWire)", "userBoost(boost, boostStep)"),
    ("br_raw_without_step", BR, "return boostStep && Boolean.TRUE.equals(raw);", "return Boolean.TRUE.equals(raw);"),
    ("br_switchable_raw", P + "FamilyColorSpace.java", "return Hal.readNow((g, g2) -> !boostRefused(g2));", "return Hal.readNow((g, g2) -> !g2.isBoost());"),
    ("br_aidl_core_bypass", "src/org/lumen/projector/Family.java", 'if (FamilyColorSpace.boostRefused(g2)) return "rules_not_boost";', 'if (g2.isBoost()) return "rules_not_boost";'),
    ("br_hidl_core_bypass", "@HIDL/src/org/lumen/projector/Family.java", "colorSpaceRefusal(pictureMode, () -> FamilyColorSpace.boostRefused(g2))", "colorSpaceRefusal(pictureMode, g2::isBoost)"),
    ("mf_leave_no_explain", QP_HbPictureRows, "        if (!on && BoostRules.onLeavePress(cur, pm) == BoostLeave.EXPLAIN_PICTURE_MODE) return boostLocked(pm);\n", ""),
    ("mf_setboost_boolean", QP_HbPictureRows, "BoostRules.judge(on, ret, lensAfter, pmAfter)", "BoostRules.judge(on, true, lensAfter, pmAfter)"),
    ("mf_setboost_throw_old", QP_HbPictureRows, "boolean ret = g2.setBoost(on);", "boolean ret = g2.setBoost(on); if (!ret) throw new IllegalStateException(\"151 returned false\");"),
    ("mf_ca_raw_boost", QP_HbPictureRows, "BoostRules.blocksColorAccuracy(safeBoost(g2), raw, boostStep())", "Boolean.TRUE.equals(safeBoost(g2))"),
    ("mf_lock_no_mode", QP_HbPictureRows, "R.string.hb_boost_locked, mode", "R.string.hb_boost_locked"),
    ("mf_lamp_in_boost_kept", QP_HbPictureRows, "String r = setBoost(false, g, g2);", "String r = null;"),
    ("gt_zoom_ungated", GT, '{FeatureId.ZOOM, "OPTICAL_ZOOM"}', '{FeatureId.ZOOM, null}'),
    ("mf_zoom_no_game_refusal", QP, "                if (topSpeed) { Notify.show(app, app.getString(R.string.panel_kst_game_mode)); return false; }\n", ""),
    ("mf_obstacle_uncoupled", QP_HbKeystoneRows, "Hal.setObstacleAvoidCoupled(g, on)", "g.setObstacleAvoid(on)"),
    ("mf_fit_uncoupled", QP_HbKeystoneRows, "Hal.setCurtainFitCoupled(g, on)", "g.setCurtainFit(on)"),
    ("hal_fit_off_sets_obstacle", HAL, "if (on) g.setObstacleAvoid(true);", "g.setObstacleAvoid(true);"),
    ("hal_fit_on_no_obstacle", HAL, "if (on) g.setObstacleAvoid(true);", ""),
    ("hal_obstacle_on_sets_fit", HAL, "if (!on) g.setCurtainFit(false);", "g.setCurtainFit(on);"),
    ("hal_obstacle_off_keeps_fit", HAL, "if (!on) g.setCurtainFit(false);", ""),
    ("str_de_no_mode", "res/values-de/strings_hb.xml", "Im Bildmodus „%1$s“", "Im Bildmodus"),
    ("mf_no_chart", "@CORE/src/org/lumen/projector/ManualFocusWindow.java", "addView(chart, 0,", "addView(new android.view.View(app), 0,"),
    ("mf_chart_on_top", "@CORE/src/org/lumen/projector/ManualFocusWindow.java", "addView(chart, 0,", "addView(chart, 1,"),
    ("mf_ok_closes", "@CORE/src/org/lumen/projector/ManualFocusWindow.java", "            case KeyEvent.KEYCODE_DPAD_CENTER:\n", ""),
    ("mf_ok_repeat_toggles", "@CORE/src/org/lumen/projector/ManualFocusWindow.java", "ev.getRepeatCount() == 0 && chart != null", "chart != null"),
    ("mf_chart_always", "@CORE/src/org/lumen/projector/ManualFocusWindow.java", "FocusChart.shownAtOpen(style) ? View.VISIBLE : View.GONE", "View.VISIBLE"),
    ("sn_usb_any", "src/org/lumen/projector/power/StrNoticeRules.java", "return now == StrNoticeKind.USB && !shownForThisConnection;", "return now == StrNoticeKind.USB;"),
    ("sn_usb_kind", "src/org/lumen/projector/power/StrNoticeRules.java", "if (blocker.startsWith(StrGate.B_USB)) return StrNoticeKind.USB;", ""),
    ("sn_short_press", "src/org/lumen/projector/power/StrNoticeRules.java", "heldMs >= longPressMs", "heldMs >= 0"),
    ("sn_every_repeat", "src/org/lumen/projector/power/StrNoticeRules.java", "if (!power || downTime == notedFor) return false;", "if (!power) return false;"),
    ("sn_stb_code", "src/org/lumen/projector/power/StrNoticeRules.java", "KEYCODE_STB_POWER = 179", "KEYCODE_STB_POWER = 178"),
    ("sn_in_standby", "src/org/lumen/projector/power/StrNotice.java", "            if (StandbyController.isActive()) return;", ""),
    ("sn_wrong_text", "src/org/lumen/projector/power/StrNotice.java", "case UPDATE: return R.string.hb_str_blocked_update;", "case UPDATE: return R.string.hb_str_blocked_usb;"),
    ("sn_no_hook", "src/org/lumen/projector/KeyReceiver.java", "        Family.strNoticeKey(ctx, ev);\n", ""),
    ("sn_hook_off", "src/org/lumen/projector/Family.java", "        if (STR_NOTICE) org.lumen.projector.power.StrNotice.onGlobalKey(ctx, ev);\n", ""),
    ("sn_no_install", "src/org/lumen/projector/GmpfModules.java", "org.lumen.projector.power.StrNotice.install(app);", "Log.i(TAG, \"x\");"),
    ("sn_kk_missing", "res/values-kk/strings_str.xml", "<string name=\"hb_str_blocked_usb\">", "<string name=\"hb_str_blocked_usbX\">"),
    ("str_ja_missing", "res/values-ja/strings_hb.xml", "<string name=\"hb_boost_locked\">", "<string name=\"hb_boost_lockedX\">"),
]

def tree(dst):
    # the core and the HB family adapter: the folded classes (KeyReceiver, App,
    # StrNotice and its texts) and the HB HAL code live there
    for rel in ("apps/LumenProjector/core/src", "apps/LumenProjector/core/res", "apps/LumenProjector/core/test/beta6",
                "apps/LumenProjector/core/test/power",
                "vendors/xgimi/hal/aidl-gmpf", "vendors/xgimi/hal/hidl-gmpf", "vendors/xgimi/hal/gmpf"):
        shutil.copytree(os.path.join(G, rel), os.path.join(dst, rel), ignore=shutil.ignore_patterns("build"))
    # the strings files as the APK resolves them (tools/i18n/res_strings.py over the shared texts)
    shutil.copytree(os.path.join(G, "apps/core/lumen-common-strings/res"), os.path.join(dst, "apps/core/lumen-common-strings/res"))
    os.makedirs(os.path.join(dst, "tools/i18n"), exist_ok=True)
    shutil.copy2(os.path.join(G, "tools/i18n/res_strings.py"), os.path.join(dst, "tools/i18n/res_strings.py"))
    # the one reader of menu profiles the check imports (the HB profile itself is read only when present)
    os.makedirs(os.path.join(dst, "tools/devices"), exist_ok=True)
    for f in ("menu_layers.py", "layered.py"):
        shutil.copy2(os.path.join(G, "tools/devices", f), os.path.join(dst, "tools/devices", f))

SRC_BASES = ("vendors/xgimi/hal/aidl-gmpf", "vendors/xgimi/hal/gmpf", "apps/LumenProjector/core")


def path(root, rel):
    """A source of the HB app as its recipe layers it: the aidl-gmpf adapter, the core."""
    if rel.startswith("@Z9X/"): return os.path.join(root, "apps/LumenProjector/core", rel[5:])
    if rel.startswith("@HIDL/"): return os.path.join(root, "vendors/xgimi/hal/hidl-gmpf", rel[6:])
    if rel.startswith("@CORE/"): return os.path.join(root, "apps/LumenProjector/core", rel[6:])
    for base in SRC_BASES:
        f = os.path.join(root, base, rel)
        if os.path.exists(f): return f
    return os.path.join(root, SRC_BASES[0], rel)

def run(root):
    r = subprocess.run(["sh", os.path.join(root, "apps/LumenProjector/core/test/beta6/run.sh")], capture_output=True, text=True,
                       env=dict(os.environ, LUMEN_GSI=root))
    if r.returncode != 0:
        return False
    r = subprocess.run(["sh", os.path.join(root, "vendors/xgimi/hal/gmpf/test/colorfamily/run.sh")],
                       capture_output=True, text=True, env=dict(os.environ, LUMEN_GSI=root))
    return r.returncode == 0

only = os.environ.get("MUT_ONLY", "").split()
w = tempfile.mkdtemp(prefix="hb_b6mut.")
try:
    base = os.path.join(w, "base"); tree(base)
    if not run(base):
        print("BROKEN: the unmutated copy fails"); sys.exit(2)
    killed = survived = 0
    for name, rel, old, new in MUT:
        if only and not any(name.startswith(o) for o in only): continue
        t = os.path.join(w, name); tree(t)
        f = path(t, rel); s = open(f, encoding="utf-8").read()
        if s.count(old) != 1:
            print("BROKEN mutant %s: anchor found %d times" % (name, s.count(old))); sys.exit(2)
        open(f, "w", encoding="utf-8").write(s.replace(old, new))
        if run(t): survived += 1; print("SURVIVED " + name)
        else: killed += 1; print("killed   " + name)
        shutil.rmtree(t)
    print("hb_beta6_mutate: %d killed, %d survived" % (killed, survived))
    sys.exit(1 if survived else 0)
finally:
    shutil.rmtree(w, ignore_errors=True)
