#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# LumenProjector mutation check: each mutant (one edit of a source or the allow list in a scratch copy of the tree) must
# make test/run.sh fail; the unmutated copy must pass.
#   sh test/mutate.sh                 MUT_ONLY=REGEX: only the mutants whose name matches (a quick re-run)
#                                     MUT_SHARD=I/N: only every N-th mutant from the I-th (0-based), for N parallel runs
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/x50proj_mut.XXXXXX") || exit 1
trap 'rm -rf "$W"' EXIT
KILLED=0; SURVIVED=0; NMUT=0
# the shared modules as the app's recipe takes them (assemble_app.py --modules): one list for the APK, run.sh and this
# copy, so a module the app starts to use reaches the copy without an edit here
MODS=$(python3 -B "$G/tools/devices/assemble_app.py" --root "$G" --device g0111 --app LumenProjector --modules) \
  && [ -n "$MODS" ] || { echo "mutate: no module list from the LumenProjector recipe"; exit 1; }
copy() {
  rm -rf "$W/g"; mkdir -p "$W/g/apps" "$W/g/devices/g0111/research" "$W/g/devices/g0130/research" "$W/g/tools"
  mkdir -p "$W/g/apps/LumenProjector/host/activity" "$W/g/vendors/xgimi/hal/mt9681-aidl" && cp -R "$HERE/." "$W/g/apps/LumenProjector/host/activity/" && cp -R "$G/vendors/xgimi/hal/mt9681-aidl/." "$W/g/vendors/xgimi/hal/mt9681-aidl/"
  cp "$G/devices/g0111/research/aidl_codes.tsv" "$G/devices/g0111/research/aidl_codes_v1254.tsv" "$G/devices/g0111/research/aidl_codes_v1338.tsv" "$G/devices/g0111/research/allowed_lumenprojector.tsv" \
    "$G/devices/g0111/research/unbanned_lumenprojector.tsv" "$W/g/devices/g0111/research/"
  cp "$G/devices/g0130/research/banned.tsv" "$W/g/devices/g0130/research/"
  # X50SleepTest reads the HAL code table of the X50 (run.sh copies it into its menu_view tree)
  mkdir -p "$W/g/devices/g0111/hal" && cp "$G/devices/g0111/hal/codes.tsv" "$W/g/devices/g0111/hal/"
  # the optical jack rows of HdmiAudioTest.optical (chip tables of the X50 family models and the RS30 family)
  for t in devices/h0061 devices/h0062 devices/h0063 devices/g0111 devices/g0100 vendors/xgimi/lines/rs30; do mkdir -p "$W/g/$t/audio" && cp "$G/$t/audio/chip_volume.tsv" "$W/g/$t/audio/"; done
  # the fw: rows of the shared X50 menu name the TITAN v1.2.99 table too
  mkdir -p "$W/g/devices/h0062/research" && cp "$G/devices/h0062/research/aidl_codes_v1299.tsv" "$W/g/devices/h0062/research/"
  # g0170: the RS30 Ultra v1.2.5 table its fw: rows are checked against
  mkdir -p "$W/g/devices/g0170/research" && cp "$G/devices/g0170/research/aidl_codes_v125.tsv" "$W/g/devices/g0170/research/"
  # the RS30 Flagship's table, which the colour space row (204) of the allow list names beside the v1.3.38 one
  mkdir -p "$W/g/devices/g0155/research" && cp "$G/devices/g0155/research/aidl_codes.tsv" "$W/g/devices/g0155/research/"
  cp -R "$G/tools/devices" "$G/tools/play6" "$W/g/tools/"
  # t14: ProjectorTest holds LumenEyeGuard's HalLog copy and Gmpf call log to this app's
  # (its generic half apps/eyeguard and its XGIMI half vendors/xgimi/apps/eyeguard, arch-cleanup 4e)
  mkdir -p "$W/g/apps/eyeguard" "$W/g/vendors/xgimi/apps/eyeguard" && cp -R "$G/apps/eyeguard/src" "$G/apps/eyeguard/AndroidManifest.xml" "$W/g/apps/eyeguard/" \
    && cp -R "$G/vendors/xgimi/apps/eyeguard/src" "$G/vendors/xgimi/apps/eyeguard/README.md" "$W/g/vendors/xgimi/apps/eyeguard/"
  # t20: the README rule (staticsT20) and the registry line hal_unbanned
  cp "$G/devices/g0111/README.md" "$G/devices/g0111/model.toml" "$W/g/devices/g0111/"
  cp -R "$G/devices/_menu" "$W/g/devices/" && mkdir -p "$W/g/vendors" && cp -R "$G/vendors/xgimi" "$W/g/vendors/"
  # t15: the short row values are held to the Play 6 projector (the core since design notes step 4, its shared files since step 3e) and
  # LumenProjector translations they reuse
  # (whole folders: a list of single files rots on every move; the Play 6 texts are core and play6-hidl files since step
  # 3b, the sleep timer is the core feature sleep-alarm since step 4)
  cp -R "$G/apps/LumenProjector/core" "$G/apps/LumenProjector/core.shared" "$W/g/apps/LumenProjector/"
  mkdir -p "$W/g/vendors/xgimi" && cp -R "$G/vendors/xgimi/hal" "$W/g/vendors/xgimi/"
  # the recipe's modules and the test kit run.sh compiles next to them
  mkdir -p "$W/g/apps/core" "$W/g/devices/g0111/app" && for m in $MODS apps/core/lumen-testkit; do mkdir -p "$W/g/${m%/*}" && cp -R "$G/$m" "$W/g/$m"; done
  # the android.os stubs the lumen-hal transport tests run on
  mkdir -p "$W/g/vendors/xgimi/modules/lumen-gmpf/test/wire" && cp -R "$G/vendors/xgimi/modules/lumen-gmpf/test/wire/stubs" "$W/g/vendors/xgimi/modules/lumen-gmpf/test/wire/"
  # CecRowsTest reads the LumenProjector recipe of every X50 family model (the family recipe and each model's data)
  for d in g0100 g0155; do mkdir -p "$W/g/devices/$d" && cp "$G/devices/$d/model.toml" "$G/devices/$d/menu.json" "$W/g/devices/$d/"; done
  for c in $(python3 -B "$G/tools/devices/layered.py" --members "$G" mt9681); do        # every MT9681 model's menu profile
    mkdir -p "$W/g/devices/$c" && cp "$G/devices/$c/menu.json" "$G/devices/$c/model.toml" "$W/g/devices/$c/"
    # the stock facts of the model (FamilyModels.absent reads its family chain and research/stock_*.tsv)
    for s in "$G/devices/$c"/research/stock_*.tsv; do [ -f "$s" ] && mkdir -p "$W/g/devices/$c/research" && cp "$s" "$W/g/devices/$c/research/"; done
  done
  # rs232-keys: SerialKeysTest reads the input reader patch set and the bases (the family's pin names its table)
  mkdir -p "$W/g/lineage/patches" && cp -R "$G/lineage/patches/inputreader" "$W/g/lineage/patches/" && cp -R "$G/lineage/bases" "$W/g/lineage/"
  # ... and every base pin a line names, with the model table that pin was built from
  for p in "$G"/devices/*/image/base.sha256; do
    r=${p#$G/}; mkdir -p "$W/g/${r%/*}" && cp "$p" "$W/g/$r"
    t=$(awk '$1 == "source" { print $2 }' "$p")
    [ -f "$G/$t/model.toml" ] && mkdir -p "$W/g/$t" && cp "$G/$t/model.toml" "$W/g/$t/"
  done
  # t17: the TV input app the X50 recipe takes as it is (no own source picker)
  mkdir -p "$W/g/apps/tvinput" && cp -R "$G/apps/tvinput/src" "$G/apps/tvinput/AndroidManifest.xml" \
    "$G/apps/tvinput/app.layers" "$G/apps/tvinput/app.modules" "$W/g/apps/tvinput/"
  # UiRateFamilyTest reads the UI refresh rule and its driver (lumen-core), the model property files and the
  # stock getprop dumps of the installer's fixtures
  mkdir -p "$W/g/apps/core/lumen-core/src/org/lumen/core/android" \
    && cp "$G/apps/core/lumen-core/src/org/lumen/core/UiRefresh.java" "$W/g/apps/core/lumen-core/src/org/lumen/core/" \
    && cp "$G/apps/core/lumen-core/src/org/lumen/core/android/UiRefreshDriver.java" "$W/g/apps/core/lumen-core/src/org/lumen/core/android/"
  for p in "$G"/devices/*/image/*model_prop*; do r=${p#$G/}; mkdir -p "$W/g/${r%/*}" && cp "$p" "$W/g/$r"; done
  for f in "$G"/apps/installer/test/fixtures/stock/*/getprop.txt; do r=${f#$G/}; mkdir -p "$W/g/${r%/*}" && cp "$f" "$W/g/$r"; done
}
# mut NAME FILE OLD NEW: replace the first OLD by NEW in FILE (relative to the scratch gsi), run, expect a failure
mut() {
  if [ -n "${MUT_ONLY:-}" ] && ! printf '%s\n' "$1" | grep -Eq "$MUT_ONLY"; then return; fi
  NMUT=$((NMUT + 1))
  if [ -n "${MUT_SHARD:-}" ] && [ $(( (NMUT - 1) % ${MUT_SHARD#*/} )) -ne "${MUT_SHARD%/*}" ]; then return; fi
  copy
  python3 - "$W/g/$2" "$3" "$4" <<'PY' || { echo "BROKEN mutant $1 (text not found)"; SURVIVED=$((SURVIVED + 1)); return; }
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if old not in s:
    sys.exit(1)
open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
PY
  if sh "$W/g/apps/LumenProjector/host/activity/test/run.sh" > "$W/log" 2>&1; then
    echo "SURVIVED $1"; SURVIVED=$((SURVIVED + 1))
  else
    echo "killed   $1"; KILLED=$((KILLED + 1))
  fi
}
P=apps/LumenProjector/host/activity/src/org/lumen/x50/projector
PA=vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector
PD=vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector
G_CORE=apps/LumenProjector/core/src/org/lumen/projector/power
PC=apps/LumenProjector/core/src/org/lumen/projector
U=apps/core/lumen-ui/src/org/lumen/ui
A=devices/g0111/research/allowed_lumenprojector.tsv
copy
if sh "$W/g/apps/LumenProjector/host/activity/test/run.sh" > "$W/log" 2>&1; then echo "ok       unmutated"; else echo "FAIL unmutated"; grep -m3 -A2 "Exception\|^FAIL" "$W/log"; tail -5 "$W/log"; exit 1; fi
# the stock UI refresh rate (UiRefresh, UiRefreshDriver, UiRateFamily): each condition of the rule alone
UR=apps/core/lumen-core/src/org/lumen/core
mut ui_flag_any "$UR/UiRefresh.java" 'return "1".equals(flag);' 'return flag != null;'
mut ui_timing_ignored "$UR/UiRefresh.java" "        if (timingHz != RATE) return 0;" ""
mut ui_transparent_ignored "$UR/UiRefresh.java" "            if (transparent != null && transparent.contains(pkg)) continue;" ""
mut ui_rate_100 "$UR/UiRefresh.java" "public static final int RATE = 120;" "public static final int RATE = 100;"
mut ui_files_player_listed "$UR/UiRefresh.java" 's.add("org.lumen.files/org.lumen.files.ui.FilesActivity");' 's.add("org.lumen.files/");'
mut ui_target_any_size "$UR/UiRefresh.java" "            if (m.width != current.width || m.height != current.height) continue;" ""
mut ui_target_wide_tolerance "$UR/UiRefresh.java" "TOLERANCE = 0.5f;" "TOLERANCE = 50f;"
mut ui_no_mode_still_asks "$UR/UiRefresh.java" "return target(modes, current) == null ? 0 : RATE;" "return RATE;"
mut ui_package_prefix "$UR/UiRefresh.java" "return screens.contains(top.substring(0, i + 1)) || screens.contains(top);" "return screens.contains(top.substring(0, i)) || screens.contains(top);"
mut ui_driver_flag_unchecked "$UR/android/UiRefreshDriver.java" "if (!UiRefresh.offered(flag)) {" "if (false) {"
mut ui_driver_no_marker "$UR/android/UiRefreshDriver.java" "            if (!raised) p.edit().putBoolean(RAISED, true).putFloat(BEFORE, now).commit();" ""
mut ui_driver_no_start_giveback "$UR/android/UiRefreshDriver.java" "            giveBack(app);        // a raise of an earlier run on a unit whose stock flag is gone" ""
mut ui_family_flag_name "$PD/refresh/UiRateFamily.java" 'PROP_FLAG = "vendor.xgimi.display.hfr.enable"' 'PROP_FLAG = "vendor.xgimi.display.hfr.enabled"'
mut ui_family_timing_name "$PD/refresh/UiRateFamily.java" 'real_timing_refresh_rate' 'real_timing'
mut ui_app_no_install "$P/App.java" "            org.lumen.projector.refresh.UiRateFamily.install(this, getPackageName(), Menu.EYEGUARD_PKG);" ""
# manual focus: the stock overlay's hold-to-move (FocusHold, Focuser, FocusActivity, KeyReceiver)
mut hold_no_stop "$P/FocusHold.java" "        h.manualFocus(Hal.FOCUS_STOP);" "        // no stop"
mut hold_stray_stop "$P/FocusHold.java" "        if (dir < 0) return false;" ""
mut hold_clear_before_stop "$P/FocusHold.java" "        h.manualFocus(Hal.FOCUS_STOP);
        dir = -1;" "        dir = -1;
        h.manualFocus(Hal.FOCUS_STOP);"
mut hold_mark_after_move "$P/FocusHold.java" "        dir = d;
        h.manualFocus(d);" "        h.manualFocus(d);
        dir = d;"
mut hold_repeat_resend "$P/FocusHold.java" "        if (dir == d) return;" ""
mut hold_any_dir "$P/FocusHold.java" "if (d != Hal.FOCUS_NEAR && d != Hal.FOCUS_FAR) throw" "if (false) throw"
mut hold_enter_value "$P/FocusHold.java" "h.manualFocus(Hal.FOCUS_ENTER);" "h.manualFocus(Hal.FOCUS_STOP);"
mut enter_17_refused "$PA/Gmpf.java" " && dir != Hal.FOCUS_ENTER) {" ") {"
mut enter_value "$PA/Hal.java" "FOCUS_ENTER = 17" "FOCUS_ENTER = 16"
mut key_menu_for_focus "$P/KeyReceiver.java" "if (down && e.getRepeatCount() == 0) FocusActivity.open(c);" "if (up) openMenu(c, MenuRow.MANUAL_FOCUS);"
mut key_step_no_stop "$P/KeyReceiver.java" "        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            Focuser.stop();" "        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            Log.i(App.TAG, \"up\");"
mut af_overlay_stays "$P/KeyReceiver.java" "                    if (FocusActivity.closeOnFocusKey()) return;" ""
mut af_no_stop "$P/KeyReceiver.java" "        Focuser.stop();
        Focuser.run(" "        Focuser.run("
mut overlay_no_eye_check "$P/FocusActivity.java" "        if (!Menu.mayOpenOver(top)) {" "        if (false) {"
mut overlay_pause_moves "$P/FocusActivity.java" "    @Override protected void onPause() {
        Focuser.stop();" "    @Override protected void onPause() {"
mut overlay_up_moves "$P/FocusActivity.java" "            if (!down) {
                Focuser.stop();" "            if (!down) {"
# no idle close (2026-11-28): a timer brought back closes the overlay 3 s after it opens
mut overlay_idle_close "$P/FocusActivity.java" "        sStartedAt = NOT_STARTING;" "        getWindow().getDecorView().postDelayed(this::finish, 3000);
        sStartedAt = NOT_STARTING;"
mut focus_overlay_window "$P/FocusActivity.java" "getWindow().setBackgroundDrawable" "getWindow().setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY); getWindow().setBackgroundDrawable"
mut no_watchdog "$PA/Focuser.java" "if (sMoving) H.postDelayed(WATCHDOG, FocusHold.WATCHDOG_MS);" ""
mut no_stop_retry "$PA/Focuser.java" "if (HOLD.moving() && sRetries++ < FocusHold.STOP_RETRIES) H.postDelayed(RETRY, FocusHold.STOP_RETRY_MS);" ""
mut row_400ms_back "$P/Menu.java" "        if (r == MenuRow.MANUAL_FOCUS) return MenuAct.OPEN;" ""
mut setup_focus_menu "$P/X50SetupBridge.java" "return !AkScreen.isActive() && FocusActivity.open(app) ? ok() : err(\"busy\");" "return !AkScreen.isActive() ? ok() : err(\"busy\");"
mut menu_no_overlay "$P/MenuActivity.java" "if (repeat == 0) FocusActivity.open(this, true);" "if (repeat == 0) finish();"
# auto keystone: human text, never the vendor number
mut ak_text_swapped "$P/Menu.java" "return v == AK_STARTED ? \"ak_running\" : \"ak_not_started\";" "return v == 0 ? \"ak_running\" : \"ak_not_started\";"
mut ak_raw_number "$P/MenuActivity.java" "show(r, str(Menu.akResultKey(v)));" "show(r, String.valueOf(v));"
mut ak_focus_first "$PA/Sequences.java" "    static int autoKeystone(Hal h) throws Exception {
        return h.autoKeystone();" "    static int autoKeystone(Hal h) throws Exception {
        h.autoFocusKey();
        return h.autoKeystone();"
mut ak_string_missing "apps/LumenProjector/host/activity/res/values-ja/strings.xml" "name=\"ak_not_started\"" "name=\"ak_not_started_x\""
mut af_value_45 "$PA/Hal.java" "FOCUS_STATUS_REMOTE_AF = 44" "FOCUS_STATUS_REMOTE_AF = 45"
mut reset_mode_5 "$PA/Hal.java" "KEYSTONE_MODE_SWITCH_BACK = 6" "KEYSTONE_MODE_SWITCH_BACK = 5"
mut reset_no_check "$PA/Sequences.java" "if (h.keystoneMode() == Hal.KEYSTONE_MODE_SWITCH_BACK) {" "if (true) {"
mut smart_af_single "$PA/Sequences.java" "if (t == HalToggle.SMART_AF) h.moveAfSet(on);" ""
mut toggle_no_readback "$PA/Sequences.java" "        return h.get(t);" "        return on;"
mut eye_fail_open "$P/Menu.java" "return topPackage != null && !topPackage.isEmpty();" "return true;"
mut gear_refused_over_cover "$P/Menu.java" "return topPackage != null && !topPackage.isEmpty();" "return topPackage != null && !topPackage.isEmpty() && !topPackage.equals(EYEGUARD_PKG);"
mut cover_row_not_eye "$P/Menu.java" "return EYEGUARD_PKG.equals(topPackage) ? MenuRow.EYE : asked;" "return asked;"
mut long_gear_settings_over_cover "$P/Menu.java" "return !EYEGUARD_PKG.equals(topPackage);" "return true;"
mut key_row_not_over "$P/KeyReceiver.java" "MenuRow row = Menu.rowOver(Menu.EYEGUARD_PKG, asked);" "MenuRow row = asked;"
mut eye_check_gone "$P/Menu.java" "        if (!mayOpenOver(topPackage)) return GearOpen.NOTHING;
" ""
mut info_focusable "$P/Menu.java" "return r.kind != RowKind.INFO;" "return true;"
mut code_27_to_28 "$PA/GmpfCall.java" "AUTO_KST(GmpfIface.FOCUS, HalCodes.PF_AUTO_KST, \"autoKst\")" "AUTO_KST(GmpfIface.FOCUS, 28, \"autoKst\")"
mut z9x_number "$PA/GmpfCall.java" "MANUAL_FOCUS(GmpfIface.FOCUS, HalCodes.PF_MANUAL_FOCUS, \"manualFocus\")" "MANUAL_FOCUS(GmpfIface.FOCUS, 300, \"manualFocus\")"
mut eye_ex_101 "$PA/GmpfCall.java" "    SET_HUMAN_DETECT_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_HUMAN_DETECT_MODE, \"setHumanDetectMode\", \"0..1\")," "    SET_HUMAN_DETECT_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_HUMAN_DETECT_MODE, \"setHumanDetectMode\", \"0..1\"),
    SET_HUMAN_DETECT_ON_OFF_EX(GmpfIface.DISPLAY, 101, \"setHumanDetectOnOffEx\"),"
mut eye_ex_row "$A" "DisplayManager	127	getHumanDetectMode" "DisplayManager	101	setHumanDetectOnOffEx	boolean(boolean, boolean)	x
DisplayManager	127	getHumanDetectMode"
mut eye_no_prop "$PA/Sequences.java" "        p.set(EYE_PROP, String.valueOf(on));" ""
mut eye_prop_name "$PA/Sequences.java" "EYE_PROP = \"persist.sys.humandetect.enable\"" "EYE_PROP = \"persist.sys.humandetect\""
mut eye_from_boot "$P/App.java" "Sequences.eyePropFollow(hal(), SystemProperties::set, before)" "Sequences.eyeSet(hal(), SystemProperties::set, true)"
mut eye_off_before_dialog "$P/MenuActivity.java" "        final boolean wasOn = on;
" "        final boolean wasOn = on;
        if (wasOn) bg(MenuRow.EYE, () -> eyeApply(false));
"
mut eye_cancel_turns_off "$P/Menu.java" "if (wasOn) return a == ConfirmAnswer.CONFIRM ? Boolean.FALSE : null;" "if (wasOn) return Boolean.FALSE;"
mut eye_cancel_resends_on "$P/Menu.java" "if (wasOn) return a == ConfirmAnswer.CONFIRM ? Boolean.FALSE : null;" "if (wasOn) return a == ConfirmAnswer.CONFIRM ? Boolean.FALSE : Boolean.TRUE;"
mut eye_on_dismiss_on "$P/Menu.java" "return a == ConfirmAnswer.CONFIRM ? Boolean.TRUE : Boolean.FALSE;" "return Boolean.TRUE;"
mut dialog_no_once "$P/MenuActivity.java" "if (once.compareAndSet(false, true)) done.on(a);" "done.on(a);"
mut dialog_no_tvfocus "$P/MenuActivity.java" "            TvFocus.dialog(d);" ""
mut prop_fix_never "$PA/Sequences.java" "return want.equals(prop == null ? \"\" : prop.trim()) ? null : want;" "return null;"
mut prop_follow_sends_61 "$PA/Sequences.java" "if (fix != null) p.set(EYE_PROP, fix);" "if (fix != null) { h.eyeSwitchSet(on); p.set(EYE_PROP, fix); }"
mut no_boot_sync "$P/App.java" "new Thread(() -> followEyeSwitch(\"process start\"), \"lumen-eye-sync\").start();" ""
mut system_toast_back "$P/KeyReceiver.java" "TvFocus.toast(c, R.string.remote_battery_low, true);" "android.widget.Toast.makeText(c, R.string.remote_battery_low, android.widget.Toast.LENGTH_LONG).show();"
mut toast_light "$U/TvFocus.java" "t.setBackground(card(PANEL, px(t, Theme.Radius.PANEL_TV_NOTICE), px(t, Theme.Stroke.W4), IDLE));" "t.setBackground(card(0xFFE0F7FA, px(t, Theme.Radius.PANEL_TV_NOTICE), px(t, Theme.Stroke.W4), IDLE));"
mut toast_queued "$U/TvFocus.java" "        if (shown != null) shown.cancel();" ""
mut toast_first_kept "$U/TvFocus.java" "        shown = n;" ""
mut eye_mode_any "$PA/Gmpf.java" "if (mode != Hal.EYE_MODE_FOLLOW && mode != Hal.EYE_MODE_FULL) {" "if (false) {"
mut v5_no_autoreverse "$PA/Sequences.java" "        h.autoReverseOff();" ""
mut v5_keeps_side_wrong "$PA/Sequences.java" "else b = ceiling ? Hal.PUT_REAR_CEILING : Hal.PUT_REAR_DESK;" "else b = ceiling ? Hal.PUT_FRONT_CEILING : Hal.PUT_FRONT_DESK;"
mut ceiling_no_pushpull "$PA/Sequences.java" "        h.pushPullScreenOff();" ""
mut rear_desk_wrong "$PA/Sequences.java" "else if (!on) b = Hal.PUT_FRONT_DESK;" "else if (!on) b = Hal.PUT_FRONT_CEILING;"
mut put_any "$PA/Gmpf.java" "if (mode < Hal.PUT_FRONT_DESK || mode > Hal.PUT_REAR_CEILING) {" "if (false) {"
mut corner_no_probe "$PA/Sequences.java" "        if (!cornerCanMove(h, corner, d, stepX, stepY)) return CornerResult.LIMIT;" ""
mut corner_step_x "apps/core/lumen-menu/src/org/lumen/menu/KeystoneStep.java" "STOCK_X = 6.0f" "STOCK_X = 12.0f"
# 1-pixel corner steps (org.lumen.menu.KeystoneStep) on the corner page
mut corner_pixel_two "apps/core/lumen-menu/src/org/lumen/menu/KeystoneStep.java" "PIXEL = 1.0f;" "PIXEL = 2.0f;"
mut corner_probe_stock_step "$PA/Sequences.java" "return h.keystoneCheck(Keystone.move(g, corner, d, stepX, stepY));" "return h.keystoneCheck(Keystone.move(g, corner, d, 6.0f, 3.375f));"
mut corner_move_y_is_x "$PA/Sequences.java" "Keystone.Grid m = Keystone.move(h.keystoneGet(), corner, d, stepX, stepY);" "Keystone.Grid m = Keystone.move(h.keystoneGet(), corner, d, stepX, stepX);"
mut corner_move_y_step_x "$P/Keystone.java" "case UP: n.y[i] = Math.round(n.y[i] + (-1 * stepY)); break;" "case UP: n.y[i] = Math.round(n.y[i] + (-1 * stepX)); break;"
mut corner_page_move_stock "$P/CornerActivity.java" "Sequences.cornerMove(hal, c, d, sx, sy)" "Sequences.cornerMove(hal, c, d, 6.0f, 3.375f)"
mut corner_page_probe_stock "$P/CornerActivity.java" "ok = Sequences.cornerCanMove(hal, c, d, sx, sy);" "ok = Sequences.cornerCanMove(hal, c, d, 6.0f, 3.375f);"
mut corner_page_hold_dead "$P/CornerActivity.java" "                    == OkPress.HOLD) togglePixel();" "                    == OkPress.HOLD) { }"
mut corner_page_short_dead "$P/CornerActivity.java" "                    == OkPress.SHORT) {" "                    == OkPress.NONE) {"
mut corner_page_feature_ignored "$P/CornerActivity.java" "KeystoneStep s = KeystoneStep.of(RealCinema.featureXml(model));" "KeystoneStep s = KeystoneStep.stock();"
mut corner_page_no_step_shown "$P/CornerActivity.java" "        view.setPixelSteps(step.pixel());" "        view.setPixelSteps(false);"
mut corner_page_toggle_no_probe "$P/CornerActivity.java" "        boolean on = step.toggle();
        Log.i(App.TAG, \"corner step \" + step + (on ? \" (pixel steps on)\" : \" (pixel steps off)\"));
        probe();" "        boolean on = step.toggle();
        Log.i(App.TAG, \"corner step \" + step + (on ? \" (pixel steps on)\" : \" (pixel steps off)\"));"
mut corner_index "$P/Keystone.java" "CORNER = {0, 1, 10, 9}" "CORNER = {0, 8, 80, 72}"
mut corner_mode8 "$PA/Gmpf.java" "p.writeByte((byte) Keystone.MODE_FOUR_POINT)" "p.writeByte((byte) 1)"
mut picture_range "$PA/Gmpf.java" "if (v < Hal.PICTURE_MIN || v > Hal.PICTURE_MAX) {" "if (false) {"
mut picture_source_1 "$PA/Hal.java" "PICTURE_SOURCE = 0" "PICTURE_SOURCE = 1"
mut sound_no_karaoke "$PA/Sequences.java" "SOUND_MODES = {3, 2, 1, 4, 12, 20}" "SOUND_MODES = {3, 2, 1, 12, 20}"
mut sound_any "$PA/Gmpf.java" "if (!Sequences.isStockSoundMode(mode)) {" "if (false) {"
mut banned_correct_keystone "$PA/GmpfCall.java" "    SET_AUTO_REVERSE(GmpfIface.MOTION, HalCodes.MD_SET_AUTO_REVERSE, \"setAutoReverse\")," "    SET_AUTO_REVERSE(GmpfIface.MOTION, HalCodes.MD_SET_AUTO_REVERSE, \"setAutoReverse\"),
    CORRECT_KEYSTONE(GmpfIface.DISPLAY, HalCodes.DM_CORRECT_KEYSTONE, \"correctKeystone\"),"
mut sleep_no_power "$P/Standby.java" "new Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_POWER)" "new Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_SLEEP)"
mut sleep_own_injection "$PC/power/SleepAlarm.java" "        host.press(\"sleep timer\", goAsync());" "        new Thread(() -> { try { new android.app.Instrumentation().sendKeyDownUpSync(26); } catch (Throwable t) { } }).start();"
mut standby_no_finish "$P/Standby.java" "                if (r != null) r.finish();" ""
# rs30-power: the stock light of Turn off screen and the remote power key (LightSequences, Gmpf, X50LampOff, X50Power)
mut light_no_fallback "$PA/LightSequences.java" "        if (!h.shutScreen()) h.setScreen(false);" "        h.shutScreen();"
mut light_always_fallback "$PA/LightSequences.java" "        if (!h.shutScreen()) h.setScreen(false);" "        h.shutScreen();
        h.setScreen(false);"
mut light_off_no_readback "$PA/LightSequences.java" "        return !h.screenOn();" "        return true;"
mut light_on_no_read_first "$PA/LightSequences.java" "        if (h.screenOn()) return;" ""
mut light_on_eye_always "$PA/LightSequences.java" "        if (!h.eyeScreenOn()) h.eyeScreenBack();" "        h.eyeScreenBack();"
mut light_on_no_eye "$PA/LightSequences.java" "        if (!h.eyeScreenOn()) h.eyeScreenBack();" ""
mut light_on_order "$PA/LightSequences.java" "        if (!h.eyeScreenOn()) h.eyeScreenBack();
        h.setScreen(true);" "        h.setScreen(true);
        if (!h.eyeScreenOn()) h.eyeScreenBack();"
mut light_action_0 "$PA/LightHal.java" "int SCREEN_ACTION_ON_OFF = 1;" "int SCREEN_ACTION_ON_OFF = 0;"
mut gmpf_168_true "$PA/Gmpf.java" "p -> { p.writeBoolean(false); p.writeInt(LightHal.SCREEN_ACTION_ON_OFF); }" "p -> { p.writeBoolean(true); p.writeInt(LightHal.SCREEN_ACTION_ON_OFF); }"
mut gmpf_66_false "$PA/Gmpf.java" "call(GmpfCall.SET_HUMAN_DETECT_SCREEN_ON_OFF, p -> p.writeBoolean(true), Parcel::readBoolean);" "call(GmpfCall.SET_HUMAN_DETECT_SCREEN_ON_OFF, p -> p.writeBoolean(false), Parcel::readBoolean);"
mut gmpf_66_any "$PA/GmpfCall.java" "\"setHumanDetectScreenOnOff\", \"1\")" "\"setHumanDetectScreenOnOff\", \"0..1\")"
mut allow_66_any "$A" "boolean(boolean)	args:1	(true) only" "boolean(boolean)	args:0..1	(true) only"
mut allow_168_dropped "$A" "DisplayManager	168	setScreenOnOffWithAction	" "DisplayManager	168	setScreenOnOffWithActionX	"
mut lampoff_own_thread "$PA/X50LampOff.java" "new X50LampOff(new Gmpf(), X50Menu.halThread(), X50Menu.mainThread())" "new X50LampOff(new Gmpf(), Runnable::run, X50Menu.mainThread())"
mut lampoff_no_sleep "$P/App.java" "                    X50LampOff.onScreenOff(c);" ""
mut lampoff_no_wake "$P/App.java" "                    X50LampOff.onScreenOn(c);" ""
# the wake (stock mSystemActive / checkWakeUpStatus) and the stock sleep or power off (getShutdownMode)
mut wake_no_sleep_hook "$P/App.java" "                    X50Power.onScreenOff(c);" ""
mut wake_no_wake_hook "$P/App.java" "                    X50Power.onScreenOn(c);" ""
mut wake_light_ignored "$PA/X50LampOff.java" "                on = l.hal.screenOn();" "                on = true;"
mut wake_no_checks "$P/X50Power.java" "        sMain.postDelayed(check, PowerPress.WAKE_CHECK_MS);" ""
mut wake_no_missed_screen_on "$P/X50Power.java" "if (p.isAsleep() && c.getSystemService(PowerManager.class).isInteractive()) onScreenOn(c);" ""
# the stock sleep or power off (getShutdownMode): the core's power.SleepRule, asked by X50Sleep for an STR sleep
mut sleep_rule_not_before "$PA/X50Sleep.java" "                if (stockPowerOff(c, \"before the sleep\")) return;" ""
mut sleep_rule_not_at_off "$PA/X50Sleep.java" "() -> stockPowerOff(c, \"screen off\")" "() -> false"
mut sleep_rule_no_wake "$PA/X50Sleep.java" "            SleepRule.woke();" ""
mut sleep_rule_choice_ignored "$PA/SleepSequences.java" "        else if (!powerOff.getAsBoolean()) prepare(h);" "        else prepare(h);"
mut sleep_rule_light_asks "$PA/SleepSequences.java" "        if (light != null) h.lightSleep();" "        if (light != null && !powerOff.getAsBoolean()) h.lightSleep();"
mut sleep_rule_off_sends_key "$P/Standby.java" "                if (X50Sleep.poweringOff()) Log.i(" "                if (false) Log.i("
mut sleep_rule_live "$G_CORE/SleepRule.java" "if (s != null && !in.live()) {" "if (s != null) {"
mut lampoff_wake_always "$PA/X50LampOff.java" "        if (!m.thisBoot()) return;
" ""
# review P3-5: the light off at sleep is remembered over an app restart, cleared only after the relight ran
mut lampoff_sleep_in_memory "$PA/X50LampOff.java" "sSleepMark = new BootMark(c.getApplicationContext(), SLEEP_PREFS);" "sSleepMark = new LampOff.Marker() { boolean b; public boolean thisBoot() { return b; } public boolean earlierBoot() { return false; } public void mark(boolean off) { b = off; } };"
mut lampoff_mark_cleared_first "$PA/X50LampOff.java" "        get(c);
        sLight.relight(() -> m.mark(false));" "        m.mark(false);
        get(c);
        sLight.relight(null);"
mut lampoff_mark_cleared_on_failure "$PA/X50LampOff.java" "                if (ran != null) ran.run();
            } catch (Exception e) {
                Log.w(App.TAG, \"turn off screen ends: \" + e);
            }" "            } catch (Exception e) {
                Log.w(App.TAG, \"turn off screen ends: \" + e);
            }
            if (ran != null) ran.run();"
mut lampoff_mark_always "$PA/X50LampOff.java" "        if (l.isOff()) sleepMark(c).mark(true);" "        sleepMark(c).mark(true);"
mut lampoff_no_restore "$P/App.java" "            X50LampOff.get(this);" ""
mut power_key_dead "$P/KeyReceiver.java" "        if (e.getKeyCode() == KeyEvent.KEYCODE_STB_POWER) {" "        if (e.getKeyCode() == 9997) {"
mut power_key_after_asleep "$P/KeyReceiver.java" "        boolean beganAsleep = i.getBooleanExtra(EXTRA_BEGAN_FROM_NON_INTERACTIVE, false);
        if (e.getKeyCode() == KeyEvent.KEYCODE_STB_POWER) {" "        boolean beganAsleep = i.getBooleanExtra(EXTRA_BEGAN_FROM_NON_INTERACTIVE, false);
        if (beganAsleep) return;
        if (e.getKeyCode() == KeyEvent.KEYCODE_STB_POWER) {"
mut focus_in_the_dark "$P/KeyReceiver.java" "        if (isFocusKey(e.getKeyCode())" "        if (false"
mut power_short_no_sleep "$P/X50Power.java" "                Standby.press(\"remote power key\", null);" "                menu(c);"
mut power_hold_no_menu "$P/X50Power.java" "            case MENU:
                Log.i(App.TAG, \"remote power key: power menu\");
                menu(c);" "            case MENU:
                Standby.press(\"held\", null);"
mut power_no_event_time "$P/X50Power.java" "e.getDownTime(), e.getEventTime()," "e.getDownTime(), e.getDownTime(),"
mut power_rule_no_lamp "$P/X50Power.java" "sPress = new PowerPress(X50LampOff.get(c), " "sPress = new PowerPress(null, "
mut power_off_reboots "$P/X50Power.java" "        halt(false);" "        halt(true);"
# the power menu's Power off is Android's shutdown (Halt), never the power key's sleep (a user report)
mut power_off_key "$P/X50Power.java" "    @Override public void powerOff() {
        halt(false);" "    @Override public void powerOff() {
        Standby.press(\"power menu: power off\", null);"
mut power_off_halt_restarts "$P/X50Power.java" "                else Halt.powerOff(app, \"power menu\");" "                else Halt.restart(app, \"power menu\");"
mut restart_halt_powers_off "$P/X50Power.java" "                if (reboot) Halt.restart(app, \"power menu\");" "                if (reboot) Halt.powerOff(app, \"power menu\");"
# the power key again while the power menu is open is its Sleep (stock standby, a user report), its Sleep item is the power key sleep
mut power_again_no_menu_state "$P/X50Power.java" ", () -> sMenu != null && sMenu.isShowing());" ");"
mut power_again_restarts "$P/X50Power.java" "!sMenu.sleepNow(\"remote power key again\")" "!sMenu.isShowing()"
mut menu_sleep_powers_off "$P/X50Power.java" "    @Override public void sleep() {
        Standby.press(\"power menu sleep\", null);" "    @Override public void sleep() {
        halt(false);"
mut sleep_rule_off_is_key "$PA/X50Sleep.java" "                Halt.powerOff(c, why);" "                new android.app.Instrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_POWER);"
mut lamp_off_not_offered "$PA/Mt9681Features.java" "FeatureId.SETTINGS_SLEEP_TIMER,
            FeatureId.LAMP_OFF,
" "FeatureId.SETTINGS_SLEEP_TIMER,
"
mut lamp_off_own_call "$PA/Mt9681Features.java" "            main.execute(() -> host.lampOff(cb));" "            onHal(cb, () -> runNow(action));"
mut sleep_press_in_standby "$P/Menu.java" "return at > 0 && interactive;" "return at > 0;"
mut sleep_press_cancelled "$P/Menu.java" "return at > 0 && interactive;" "return interactive;"
mut sleep_no_guard "$PC/power/SleepAlarm.java" "if (!host.mayPress(at, interactive)) {" "if (false) {"
mut sleep_at_after_clear "$PC/power/SleepAlarm.java" "        long at = prefs(c).getLong(\"at\", 0);
        clear(c);" "        clear(c);
        long at = prefs(c).getLong(\"at\", 0);"
mut sleep_cancel_noop "$PC/power/SleepAlarm.java" "        set(c, 0);
        Log.i(TAG, \"sleep timer cancelled" "        Log.i(TAG, \"sleep timer cancelled"
mut sleep_no_screen_off "$P/App.java" "new IntentFilter(Intent.ACTION_SCREEN_OFF)" "new IntentFilter(Intent.ACTION_SCREEN_ON)"
mut sleep_screen_off_ignored "$P/App.java" "SleepAlarm.cancelOnScreenOff(c);" "{}"
mut gear_no_close "$P/Menu.java" "return topPackage != null && topPackage.equals(ownPackage);" "return false;"
mut focus_flat "$P/MenuActivity.java" "focused.setColor(has ? ACCENT : Color.TRANSPARENT);" "focused.setColor(has ? 0x40FFFFFF : 0x00000000);"
mut no_refresh_on_open "$P/MenuActivity.java" "    @Override protected void onResume() {" "    protected void onResumeOld() {"
mut key_dead_focus "$P/KeyReceiver.java" "            case KeyEvent.KEYCODE_FOCUS:" "            case 9999:"
mut autofocus_banned "$PA/GmpfCall.java" "    AUTO_KST(GmpfIface.FOCUS, HalCodes.PF_AUTO_KST, \"autoKst\")," "    AUTO_KST(GmpfIface.FOCUS, HalCodes.PF_AUTO_KST, \"autoKst\"),
    AUTO_FOCUS(GmpfIface.FOCUS, HalCodes.PF_AUTO_FOCUS, \"autoFocus\"),"
mut row_dropped "$A" "GmFactoryManager	46	getPowerOnAKFlag" "GmFactoryManager	47	getPowerOnAKFlag"
mut reset_value_1 "$PA/Gmpf.java" "call(GmpfCall.CORRECT_KEYSTONE_RESET, p -> p.writeByte((byte) 0)" "call(GmpfCall.CORRECT_KEYSTONE_RESET, p -> p.writeByte((byte) 1)"
mut switch_mode_1 "$PA/Gmpf.java" "p -> { p.writeInt(0); p.writeInt(0); }" "p -> { p.writeInt(1); p.writeInt(0); }"
mut hash_hb "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java" "X50 = \"715affd032170b4d256c28c9bbc3c6cbaf5de492\"" "X50 = \"908de964\""
mut hash_rs30_x50 "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfModel.java" "RS30_ULTRA_MAX(\"g0155\", \"G0155\", GmpfHash.RS30_RULE, \"\")" "RS30_ULTRA_MAX(\"g0155\", \"G0155\", GmpfHash.X50_RULE, \"\")"
mut hash_model_any "$PA/Gmpf.java" "GmpfModel.ruleOf(App.bootModel())" "GmpfModel.ruleOf(\"G0111\")"
mut main_thread "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java" "if (Looper.getMainLooper().isCurrentThread()) throw new RemoteException(\"vendor call" "if (false) throw new RemoteException(\"vendor call"
mut overlay_window "$P/MenuActivity.java" "getWindow().setBackgroundDrawable" "getWindow().setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY); getWindow().setBackgroundDrawable"
mut reflection_bypass "$P/MenuActivity.java" "    private void showRemote() {" "    private void sneak() throws Exception { Class.forName(\"android.os.ServiceManager\").getMethod(\"checkService\", String.class).invoke(null, \"x\"); }
    private void showRemote() {"
mut not_system_uid "apps/LumenProjector/host/activity/AndroidManifest.xml" "    android:sharedUserId=\"android.uid.system\"" ""
mut t14_reset_on_down "$P/Menu.java" "return keyCode == KEYCODE_MENU && action == ACTION_UP;" "return keyCode == KEYCODE_MENU;"
mut t14_reset_any_key "$P/Menu.java" "return keyCode == KEYCODE_MENU && action == ACTION_UP;" "return action == ACTION_UP;"
mut t14_reset_more_calls "$PA/Sequences.java" "        return iChipReset(h);" "        h.keystoneApply(h.keystoneGet());
        return iChipReset(h);"
mut t14_corner_onkeyup_dead "$P/CornerActivity.java" "if (Menu.cornerResetKey(code, e.getAction())) {" "if (false) {"
mut t14_corner_menukey_dead "$P/CornerActivity.java" "        if (held) reset();" "        if (false) reset();"
mut tool_corner_not_tool "$P/CornerActivity.java" "public final class CornerActivity extends ToolActivity {" "public final class CornerActivity extends android.app.Activity {"
mut tool_lens_short_resets "$P/LensActivity.java" "        if (!held || closed) return;" "        if (closed) return;"
mut tool_focus_gear_kept "$P/FocusActivity.java" "        Focuser.stop();
        finish();
    }" "        Focuser.stop();
    }"
mut t14_held_key_dead "$P/KeyReceiver.java" "            case KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU:" "            case 9998:"
mut t14_held_not_long "$P/KeyReceiver.java" "                if (up) gear(c, true);" "                if (up) gear(c, false);"
mut t14_held_twice "$P/KeyReceiver.java" "        if (now - sLastLongAt < LONG_ONCE_MS) return false;" "        if (false) return false;"
mut tool_gear_opens_menu "$P/KeyReceiver.java" "&& KeyTools.menuKey(longPress)) return;" "&& false) return;"
mut t14_angle_no_wrap "$PA/Sequences.java" "return a > 180.0f ? a - 360.0f : a;" "return a;"
mut t14_angle_swapped "$PA/Sequences.java" "return new float[] {wrapAngle(a[0]), wrapAngle(a[1])};" "return new float[] {wrapAngle(a[1]), wrapAngle(a[0])};"
mut t14_angle_text "$P/Menu.java" "\"%.1f°\"" "\"%.0f°\""
mut t14_angle_row_focusable "$P/MenuRow.java" "HORIZONTAL_ANGLE(MenuSection.KEYSTONE, RowKind.INFO, null)," "HORIZONTAL_ANGLE(MenuSection.KEYSTONE, RowKind.ACTION, null),"
mut t14_angle_extra_heartbeat "$P/MenuActivity.java" "            if (showAngles() && resumed) main.postDelayed(angleTick, Menu.ANGLE_REFRESH_MS);" "            try { hal.motionCalSet(true); } catch (Exception e) { }
            if (showAngles() && resumed) main.postDelayed(angleTick, Menu.ANGLE_REFRESH_MS);"
mut t14_angle_code_24 "$PA/GmpfCall.java" "GET_MOTION_ATTITUDE(GmpfIface.MOTION, HalCodes.MD_GET_MOTION_ATTITUDE, \"getMotionAttitude\")" "GET_MOTION_ATTITUDE(GmpfIface.MOTION, 24, \"getMotionAttitude\")"
mut t14_angle_arg "$PA/Gmpf.java" "call(GmpfCall.GET_MOTION_ATTITUDE, null, Gmpf::readAttitude)" "call(GmpfCall.GET_MOTION_ATTITUDE, p -> p.writeInt(1), Gmpf::readAttitude)"
mut t14_angle_row_tsv "$A" "MotionDetectionManager	25	getMotionAttitude" "MotionDetectionManager	26	getMotionAttitude"
mut t14_angle_poll_forever "$P/MenuActivity.java" "        resumed = false;
        main.removeCallbacks(angleTick);" "        resumed = false;"
mut t14_angle_locale "apps/core/lumen-common-strings/res/values-ja/lumen_strings.xml" "name=\"lumen_vertical_angle\"" "name=\"lumen_vertical_angle_x\""
mut locale_missing "apps/LumenProjector/host/activity/res/values-kk/strings.xml" "name=\"row_eye_mode\"" "name=\"row_eye_mode_x\""
# x50-hdmi mutants (HdmiAudioTest, ProjectorTest allow list, check_aidl_hal)
mut hdmi_tv3_any "$PA/Gmpf.java" "if (source < HdmiHal.SOURCE_MEDIA || source > HdmiHal.SOURCE_HDMI3) {" "if (false) {"
mut hdmi_path_no_spdif "$P/AudioRules.java" "p == HdmiHal.PATH_SPDIF || " ""
mut optical_row_missing "$P/AudioRules.java" "        if (optical) out.add(OPTICAL);" ""
mut optical_row_always "$P/AudioRules.java" "        if (optical) out.add(OPTICAL);" "        out.add(OPTICAL);"
mut optical_format_row "$P/AudioRules.java" " || OPTICAL.equals(chosen);" ";"
mut optical_no_vendor_call "$PA/HalOutput.java" "{ g.audioOutput(path); }" "{ }"
mut optical_data_h0063 "devices/h0063/audio/chip_volume.tsv" "xgimi_pcm_volume  -       1 " "xgimi_pcm_volume  -       - "
mut optical_menu_token "$PA/X50MenuTokens.java" "AudioRules.SPEAKER, AudioRules.OPTICAL, AudioRules.ARC," "AudioRules.SPEAKER, AudioRules.ARC,"
mut hdmi_edid_any "$PA/Gmpf.java" "if (!HdmiHal.EDID.writable(v)) {" "if (false) {"
mut hdmi_edid_beta7_values "$PA/HdmiHal.java" "EdidModes.of(EdidModes.FEATURE_HDMI_20);" "EdidModes.of(EdidModes.FEATURE_HDMI_21);"
mut hdmi_edid_no_check "$PA/HdmiSequences.java" "        needHdmi(h);
        h.edidVersionSet(HdmiHal.EDID.other" "        h.edidVersionSet(HdmiHal.EDID.other"
mut hdmi_edid_set_no_check "$PA/HdmiSequences.java" "        needHdmi(h);
        if (HdmiHal.EDID.needsWrite" "        if (HdmiHal.EDID.needsWrite"
mut hdmi_edid_set_always "$PA/HdmiSequences.java" "if (HdmiHal.EDID.needsWrite(h.edidVersion(), row)) h.edidVersionSet" "h.edidVersionSet"
mut hdmi_edid_set_shown_only "$PA/HdmiSequences.java" "if (HdmiHal.EDID.needsWrite(h.edidVersion(), row))" "if (HdmiHal.EDID.row(h.edidVersion()) != row)"
mut hdmi_edid_row_wrong_read "$PA/X50HdmiRows.java" "HdmiHal.EDID.row(hdmi.edidVersion()) == EdidModes.ENHANCED ? EDID_20 : EDID_14" "hdmi.edidVersion() == 2 ? EDID_20 : EDID_14"
mut hdmi_edid_row_beta7_wire "$PA/X50HdmiRows.java" "int row = EDID_20.equals(value) ? EdidModes.ENHANCED" "int row = EDID_20.equals(value) ? 2"
mut hdmi_edid_menu_key "$P/Menu.java" "return HdmiHal.EDID.row(read) == EdidModes.ENHANCED ? \"edid_20\"" "return read == 2 ? \"edid_20\""
mut hdmi_range_no_check "$PA/HdmiSequences.java" "        needHdmi(h);
        h.hdmiRangeSet" "        h.hdmiRangeSet"
mut hdmi_game_off_state "$PA/HdmiSequences.java" "            ok &= h.gameStateSet(false);" "            ok &= h.gameStateSet(true);"
mut hdmi_game_on_no_option "$PA/HdmiSequences.java" "if (o >= 0 && o <= HdmiHal.GAME_OPTION_MAX) h.gameOptionSet(o);" ""
mut hdmi_game_state_inverted "$PA/Gmpf.java" "p -> p.writeInt(on ? 0 : 1)" "p -> p.writeInt(on ? 1 : 0)"
mut hdmi_game_prop_opt "$P/AudioRules.java" "|| p[2] != opt77 " ""
mut hdmi_format_default_auto "$P/AudioRules.java" "static final String FORMAT_DEFAULT = \"pcm\";" "static final String FORMAT_DEFAULT = \"auto\";"
mut hdmi_sysaudio_speaker_off "apps/core/lumen-audio/src/org/lumen/audio/SoundbarMode.java" "if (SOUNDBAR.equals(kind) || AUTO.equals(kind)) return Boolean.TRUE;" "if (SOUNDBAR.equals(kind) || AUTO.equals(kind)) return Boolean.TRUE; if (SPEAKER.equals(kind)) return Boolean.FALSE;"
mut hdmi_sysaudio_own_copy "$P/AudioRules.java" "return SoundbarMode.systemAudioChange(want, cecOn, controlOn, avrKnown, modeOn);" "if (want == null || !cecOn) return false; return want != modeOn;"
mut hdmi_pick_first "$P/AudioRules.java" "for (int p : ports) if (p == last) return p;" ""
mut hdmi_rows_spdif "$P/AudioRules.java" "case TYPE_HDMI_EARC: return ARC;" "case TYPE_HDMI_EARC: return ARC;
            case TYPE_LINE_DIGITAL: return \"SPDIF\";"
mut hdmi_no_spdif_off "$P/AudioOutput.java" "            sH.post(() -> spdifOff(\"process start\"));
" ""
mut hdmi_selfheal_to_hdmi "$P/HdmiSource.java" "send(g, HdmiHal.SOURCE_MEDIA, \"self-heal on \"" "send(g, cur, \"self-heal on \""
mut hdmi_not_installed "$P/App.java" "        HdmiSource.install(this);
" ""
mut hdmi_row_tv3 "$A" "GmTvManager	3	switchInputSource" "GmTvManager	3	switchInputSourceX"
mut hdmi_code_40_41 "$PA/GmpfCall.java" "SET_EDID_VERSION(GmpfIface.TV, HalCodes.TV_SET_EDID_VERSION, \"setEdidVersion\")" "SET_EDID_VERSION(GmpfIface.TV, 41, \"setEdidVersion\")"
mut hdmi_earc_disconnect_any "$PC/cec/EarcRules.java" "return ours ? EarcStep.DISCONNECT : EarcStep.NONE;" "return EarcStep.DISCONNECT;"
mut hdmi_earc_connect_listed "$PC/cec/EarcRules.java" "if (status == EARC_LINKED) return arcPresent ? EarcStep.NONE : EarcStep.CONNECT;" "if (status == EARC_LINKED) return EarcStep.CONNECT;"
mut hdmi_earc_not_installed "$P/App.java" "        EarcLink.install(this);" ""
# the stored audio format again on an eARC link change (EarcFormatTest): the family seam, the adapter's entry, the
# shared VendorAudio resend
mut earc_format_family_empty vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/Family.java "        org.lumen.x50.projector.AudioPath.earcFormatAgain(why);
" ""
mut earc_format_path_empty "$PA/AudioPath.java" "        VENDOR.formatAgain(why);
" ""
mut earc_format_path_resend_gone "$PA/AudioPath.java" "        AudioOutput.resendFormat(why);
" ""
# t14 picture page and the stock angle dialog calls (AngleWatch)
mut t14_pm_list_extra "$PA/Sequences.java" "PICTURE_MODES = {10, 9, 24, 2, 27, 38, 39, 29, 25};" "PICTURE_MODES = {10, 9, 24, 2, 27, 38, 39, 29, 25, 5};"
mut t14_pm_unguarded "$PA/Gmpf.java" "if (!ModelMenu.of(App.bootModel()).offered(id)) {" "if (false) {"
mut rs30_pm_list_extra "$PA/Sequences.java" "RS30_PICTURE_MODES = {10, 9, 2, 1, 29, 40, PERFORMANCE_MODE};" "RS30_PICTURE_MODES = {10, 9, 2, 1, 29, 40, PERFORMANCE_MODE, 24};"
mut rs30_pm_no_performance "$PA/Sequences.java" "RS30_PICTURE_MODES = {10, 9, 2, 1, 29, 40, PERFORMANCE_MODE};" "RS30_PICTURE_MODES = {10, 9, 2, 1, 29, 40, 25};"
mut rs30_performance_unasked "$PA/Mt9681Features.java" 'return pictureNow != null && pictureNow == Sequences.PERFORMANCE_MODE ? null : "pm_performance_desc";' 'return null;'
mut rs30_performance_asked_in_it "$PA/Mt9681Features.java" 'return pictureNow != null && pictureNow == Sequences.PERFORMANCE_MODE ? null : "pm_performance_desc";' 'return "pm_performance_desc";'
mut rs30_performance_no_dialog "$P/Menu.java" 'case "pm_performance_desc": return' 'case "pm_performance_none": return'
mut titan_pm_x50 "$P/ModelMenu.java" "Family.NONE, GmpfModel.TITAN_NOIR,
            GmpfModel.TITAN_NOIR_PRO, GmpfModel.TITAN_NOIR_MAX)," "Family.NONE, GmpfModel.TITAN_NOIR,
            GmpfModel.TITAN_NOIR_MAX),"
mut titan_max_x50 "$P/ModelMenu.java" "GmpfModel.TITAN_NOIR_PRO, GmpfModel.TITAN_NOIR_MAX)," "GmpfModel.TITAN_NOIR_PRO),"
mut titan_pm_order "$PA/Sequences.java" "TITAN_PICTURE_MODES = {35, 29, 9, 27, 2, 38, 39, PERFORMANCE_MODE};" "TITAN_PICTURE_MODES = {29, 35, 9, 27, 2, 38, 39, PERFORMANCE_MODE};"
mut titan_pm_ai "$PA/Sequences.java" "TITAN_PICTURE_MODES = {35, 29, 9, 27, 2, 38, 39, PERFORMANCE_MODE};" "TITAN_PICTURE_MODES = {10, 29, 9, 27, 2, 38, 39, PERFORMANCE_MODE};"
mut titan_pm_no_performance "$PA/Sequences.java" "TITAN_PICTURE_MODES = {35, 29, 9, 27, 2, 38, 39, PERFORMANCE_MODE};" "TITAN_PICTURE_MODES = {35, 29, 9, 27, 2, 38, 39, 40};"
mut titan_eye_switch "$PA/X50MenuTokens.java" "return options != null && (options.contains(EYE_FOLLOW) || options.contains(EYE_REST));" "return false;"
# x50-iris (2026-11-14): the light rows from each model's stock (StockLight), fail closed for any other model
mut stock_any_model "$P/StockLight.java" "for (StockLight l : values()) for (GmpfModel g : l.models) if (g.model.equals(b)) return l;" "for (StockLight l : values()) for (GmpfModel g : l.models) if (g.model.equals(b) || !b.isEmpty()) return l;"
mut stock_ignore_case "$P/StockLight.java" "for (StockLight l : values()) for (GmpfModel g : l.models) if (g.model.equals(b)) return l;" "for (StockLight l : values()) for (GmpfModel g : l.models) if (g.model.equalsIgnoreCase(b)) return l;"
mut stock_untrimmed "$P/StockLight.java" 'String b = bootModel == null ? "" : bootModel.trim();' 'String b = bootModel == null ? "" : bootModel;'
mut stock_boost_any "$P/StockLight.java" "return l != null && l.boost;" "return l == null || l.boost;"
mut stock_boost_rs30 "$P/StockLight.java" "this.boost = this.rows.contains(FeatureId.BOOST);" "this.boost = this.rows.contains(FeatureId.LAMP);"
mut stock_rs30_iris_x50_order "$P/StockLight.java" "RS30_IRIS(IRIS_ATHENA3_ULTRA_MAX," "RS30_IRIS(IRIS_DIANA,"
mut stock_rs30_vendor_rule_dropped "$P/StockLight.java" "new int[]{5, 25, 40}," "new int[0],"
mut stock_vendor_rule_on_x50 "$P/StockLight.java" "X50(IRIS_DIANA, new int[0]," "X50(IRIS_DIANA, new int[]{40},"
mut stock_rs30_no_iris "$P/StockLight.java" "RS30_IRIS(IRIS_ATHENA3_ULTRA_MAX, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK}" "RS30_IRIS(new String[0], new int[]{5, 25, 40}, new FeatureId[]{FeatureId.LAMP,
            FeatureId.PICTURE_DYNAMIC_BLACK}"
mut stock_max_no_black "$P/StockLight.java" "new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING}, GmpfModel.X50_ULTRA, GmpfModel.X50_ULTRA_MAX,
            GmpfModel.TITAN_NOIR, GmpfModel.TITAN_NOIR_PRO, GmpfModel.TITAN_NOIR_MAX),
" "new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING}, GmpfModel.X50_ULTRA, GmpfModel.X50_ULTRA_MAX,
            GmpfModel.TITAN_NOIR, GmpfModel.TITAN_NOIR_PRO),
    TITAN_MAX_M(IRIS_DIANA, new int[0], new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS},
            GmpfModel.TITAN_NOIR_MAX),
"
mut stock_menu_light_any "$P/Menu.java" "        if (!StockLight.has(bootModel, FeatureId.LAMP)) l.remove(MenuRow.LIGHT);" ""
mut stock_menu_black_any "$P/Menu.java" "        if (!StockLight.has(bootModel, FeatureId.PICTURE_DYNAMIC_BLACK)) l.remove(MenuRow.DYNAMIC_BLACK);" ""
mut stock_gmpf_boost_guard_dropped "$PA/Gmpf.java" '        boostGuard("lensDispMode");' ''
mut stock_gmpf_boost_guard_as_lamp "$PA/Gmpf.java" '        boostGuard("lensDispMode");' '        stockGuard(FeatureId.LAMP, "lensDispMode");'
mut stock_gmpf_lamp_guard_dropped "$PA/Gmpf.java" '        stockGuard(FeatureId.LAMP, "lightLevelSet");' ''
mut stock_gmpf_black_guard_dropped "$PA/Gmpf.java" '        stockGuard(FeatureId.PICTURE_DYNAMIC_BLACK, "dynamicBlackSet");' ''
mut stock_gmpf_guard_any_model "$PA/Gmpf.java" "if (!StockLight.has(m, row)) throw new IllegalStateException(" "if (m == null) throw new IllegalStateException("
mut stock_cover_boost_always "$P/MenuActivity.java" "Sequences.lightRead(hal, StockLight.boost(App.bootModel()))" "Sequences.lightRead(hal, true)"
mut stock_cover_black_unguarded "$P/MenuActivity.java" "        if (!StockLight.has(App.bootModel(), FeatureId.PICTURE_DYNAMIC_BLACK)) return;   // no stock row, nothing read" ""
mut stock_light_read_boost_ignored "$PA/Sequences.java" "        if (boost && h.lensDispMode() == Hal.LENS_DISP_BOOST) return Hal.LIGHT_BOOST;
        int v = h.lightLevel();" "        if (h.lensDispMode() == Hal.LENS_DISP_BOOST) return Hal.LIGHT_BOOST;
        int v = h.lightLevel();"
mut menu_of_first_only "$P/ModelMenu.java" "            for (GmpfModel g : m.models) if (g.model.equals(b)) return m;" "            for (GmpfModel g : m.models) if (g.model.equals(b)) return RS30;"
mut rs30_pm_guard_x50 "$PA/Gmpf.java" "if (!ModelMenu.of(App.bootModel()).offered(id)) {" "if (!ModelMenu.X50.offered(id)) {"
mut t14_pm_source_1 "$PA/Gmpf.java" "call(GmpfCall.GET_PICTURE_MODE, p -> p.writeInt(Hal.PICTURE_SOURCE)" "call(GmpfCall.GET_PICTURE_MODE, p -> p.writeInt(1)"
mut t14_pm_code "$PA/GmpfCall.java" "SET_PICTURE_MODE(GmpfIface.TV, HalCodes.TV_SET_PICTURE_MODE, \"setPictureMode\")" "SET_PICTURE_MODE(GmpfIface.TV, 32, \"setPictureMode\")"
mut t14_pm_row_tsv "$A" "GmTvManager	33	setPictureMode" "GmTvManager	33	setPictureModeX"
mut t14_pm_name "$P/Menu.java" "if (token != null) return \"pm_\" + token;" "if (token != null) return \"pm_other\";"
mut t14_black_inverted "$PA/Gmpf.java" "call(GmpfCall.SET_DYNAMIC_BLACK_TYPE, p -> p.writeInt(on ? 1 : 0)" "call(GmpfCall.SET_DYNAMIC_BLACK_TYPE, p -> p.writeInt(on ? 0 : 1)"
mut t14_black_on_any "$PA/Sequences.java" "        return read == 1;" "        return read != 0;"
mut t14_black_office_allowed "$PA/Sequences.java" "NO_DYNAMIC_BLACK_MODES = {6, 25, 26};" "NO_DYNAMIC_BLACK_MODES = {6, 26};"
mut t14_black_unchecked "$P/MenuActivity.java" "        if (!Sequences.dynamicBlackAllowed(mode)) {
            showBlack(" "        if (false) {
            showBlack("
mut t14_black_shows_request "$PA/Sequences.java" "        h.dynamicBlackSet(on);
        return dynamicBlackOn(h.dynamicBlack());" "        h.dynamicBlackSet(on);
        return on;"
mut t14_black_code "$PA/GmpfCall.java" "SET_DYNAMIC_BLACK_TYPE(GmpfIface.DISPLAY, HalCodes.DM_SET_DYNAMIC_BLACK_TYPE," "SET_DYNAMIC_BLACK_TYPE(GmpfIface.DISPLAY, 173,"
mut t14_dyncontrast_source "$PA/Gmpf.java" "call(GmpfCall.SET_TV_DYNAMIC_CONTRAST_ENABLE, p -> { p.writeInt(Hal.PICTURE_SOURCE);" "call(GmpfCall.SET_TV_DYNAMIC_CONTRAST_ENABLE, p -> { p.writeInt(1);"
mut t14_dyncontrast_no_readback "$PA/Sequences.java" "        h.dynamicContrastSet(on);
        return h.dynamicContrast();" "        h.dynamicContrastSet(on);
        return on;"
mut t14_watch_no_pause "$PA/Sequences.java" "            if (akPaused) h.moveAkTriggerSet(false);" ""
mut t14_watch_no_resume "$PA/Sequences.java" "                if (resume) h.moveAkTriggerSet(true);" ""
mut t14_watch_resume_always "$PA/Sequences.java" "            boolean resume = akPaused;" "            boolean resume = true;"
mut t14_watch_no_cal_off "$PA/Sequences.java" "                h.motionCalSet(false);" ""
mut t14_watch_beat_stopped "$PA/Sequences.java" "            if (active) h.motionCalSet(true);" "            h.motionCalSet(true);"
mut t14_watch_heartbeat_10s "$PA/Sequences.java" "ANGLE_HEARTBEAT_MS = 5_000" "ANGLE_HEARTBEAT_MS = 10_000"
mut t14_watch_kept_on_pause "$P/MenuActivity.java" "        angleVisibility();
        super.onPause();" "        super.onPause();"
mut t14_watch_trigger_index "$PA/Hal.java" "int MOVE_AK_TRIGGER = 2;" "int MOVE_AK_TRIGGER = 1;"
mut t14_watch_always_on "$P/MenuActivity.java" "boolean on = resumed && v != null && v.isShown() && v.getLocalVisibleRect(new Rect());" "boolean on = resumed;"
mut t14_log_no_result "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java" "                logCall(c, args, show(v));
" ""
mut t14_log_eye_no_result "vendors/xgimi/apps/eyeguard/src/org/lumen/x50/eyeguard/Gmpf.java" "    boolean connect() {" "    @Override protected String show(Object v) { return \"x\"; }

    boolean connect() {"
mut hal_grid_shown "$PA/Gmpf.java" "        if (v instanceof Keystone.Grid) return \"corners\";" ""
mut hal_proj_get_service "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java" "b = ServiceManager.checkService(instance);" "b = ServiceManager.getService(instance);"
mut t14_halog_no_pace "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HalLog.java" "same ? now - t < HEARTBEAT_MS" "same ? false"
mut t14_halog_no_getter_gap "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HalLog.java" "getter && now - t < GETTER_GAP_MS" "false"
mut t14_halog_setter_gap "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HalLog.java" "getter && now - t < GETTER_GAP_MS" "now - t < GETTER_GAP_MS"
mut t14_halog_heartbeat "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HalLog.java" "HEARTBEAT_MS = 60_000" "HEARTBEAT_MS = 30_000"
mut t14_pm_locale "apps/core/lumen-common-strings/res/values-kk/lumen_strings.xml" "name=\"lumen_soft\"" "name=\"lumen_soft_x\""
# t15 (t14 live fixes): picture mode list, row layout, manual focus over the menu, corner BACK, unclipped buttons
mut t15_pm_one_read "$PA/Sequences.java" "for (int i = 1; i < tries && now != id; i++) {" "for (int i = 1; i < 1 && now != id; i++) {"
mut t15_pm_no_pause "$PA/Sequences.java" "            pause.ms(PICTURE_READ_GAP_MS);" ""
mut t15_pm_sets_current "$PA/Sequences.java" "if (cur == id || !m.offered(id)) return cur;" "if (!m.offered(id)) return cur;"
mut t15_pm_unoffered_sent "$PA/Sequences.java" "if (cur == id || !m.offered(id)) return cur;" "if (cur == id) return cur;"
mut t15_pm_list_drops_current "$PA/Sequences.java" "if (current < 0 || m.offered(current)) return modes;" "if (true) return modes;"
mut t15_pm_list_shared "$P/ModelMenu.java" "int[] pictureModes() { return ids.clone(); }" "int[] pictureModes() { return ids; }"
mut rs30_pm_names_x50 "$P/Menu.java" "        String token = m.pictureToken(id);" "        String token = ModelMenu.X50.pictureToken(id);"
mut t15_pm_left_opens "$P/Menu.java" "case LIST: return k == MenuKey.LEFT ? null : MenuAct.PICK;" "case LIST: return MenuAct.PICK;"
mut t15_pm_kind_choice "$P/MenuRow.java" "PICTURE_MODE(MenuSection.PICTURE, RowKind.LIST, null)," "PICTURE_MODE(MenuSection.PICTURE, RowKind.CHOICE, null),"
mut t15_pm_no_reread "$P/MenuActivity.java" "                    Log.w(App.TAG, \"picture mode in game: \" + t);
                }
            }
            readPicture();" "                    Log.w(App.TAG, \"picture mode in game: \" + t);
                }
            }"
mut t15_pm_back_closes_menu "$P/MenuActivity.java" "if (pickerShown && e.getKeyCode() == KeyEvent.KEYCODE_BACK) {" "if (false) {"
mut t15_pm_no_mark "$P/MenuActivity.java" "LinearLayout item = choice(str(Menu.pictureModeKey(stockMenu, m)), m == cur);" "LinearLayout item = choice(str(Menu.pictureModeKey(stockMenu, m)), false);"
mut icons_radio_never_on "$P/MenuActivity.java" "        Icons.radio(radio, on);" "        Icons.radio(radio, false);"
mut icons_link_no_chevron "$P/MenuActivity.java" "if (r.kind == RowKind.LINK) end(l, Icons.chevron(this), Icons.tint(VALUE, Theme.Color.WHITE, VALUE));" "if (r.kind == RowKind.LINK) value.setText(\"\\u203A\");"
mut t15_pm_reopen_keeps_list "$P/MenuActivity.java" "        if (pickerShown) closePicker();
        focusRow(i);" "        focusRow(i);"
mut t15_row_value_unbounded "$P/MenuActivity.java" "        value.setMaxWidth(dp(VALUE_MAX_DP));" ""
mut t15_row_value_wraps "$P/MenuActivity.java" "        value.setSingleLine(true);" ""
mut t15_row_no_ellipsis "$P/MenuActivity.java" "        value.setEllipsize(TextUtils.TruncateAt.END);" ""
mut t15_row_value_wide "$P/MenuActivity.java" "VALUE_MAX_DP = 160;" "VALUE_MAX_DP = 200;"
mut t15_row_title_squeezed "$P/MenuActivity.java" "l.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));" "l.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));"
mut t15_page_clipped "$P/MenuActivity.java" "        p.setClipToPadding(false);
        p.setClipChildren(false);" ""
mut t15_overlay_under_panel "$P/FocusActivity.java" "        if (getIntent().getBooleanExtra(EXTRA_OVER_MENU, false)) lp.rightMargin = dp(MenuActivity.PANEL_DP);" ""
mut t15_overlay_extra_lost "$P/FocusActivity.java" ".putExtra(EXTRA_OVER_MENU, overMenu)" ".putExtra(EXTRA_OVER_MENU, false)"
mut t15_corner_back_home "$P/CornerActivity.java" "        if (fromMenu) KeyReceiver.openMenu(this, MenuRow.MANUAL_KEYSTONE);" ""
mut t15_corner_reset_drops_menu "$P/CornerActivity.java" "        if (i.getBooleanExtra(EXTRA_FROM_MENU, false)) fromMenu = true;" ""
mut t15_corner_not_marked "$P/MenuActivity.java" ".putExtra(CornerActivity.EXTRA_FROM_MENU, true)" ".putExtra(CornerActivity.EXTRA_FROM_MENU, false)"
mut t15_unclip_dropped "$U/TvFocus.java" "        scale(b, b.isFocused());
        unclip(b);" "        scale(b, b.isFocused());"
mut t15_unclip_padding_kept "$U/TvFocus.java" "                g.setClipToPadding(false);" ""
mut t15_unclip_scroll "$U/TvFocus.java" "                if (g instanceof android.widget.ScrollView" "                if (g == null"
mut t15_hdmi_only_long "apps/core/lumen-common-strings/res/values-ru/lumen_strings.xml" "<string name=\"lumen_hdmi_only\">Только HDMI</string>" "<string name=\"lumen_hdmi_only\">Доступно только при просмотре входа HDMI</string>"
mut t15_remote_long "apps/core/lumen-remote/res/values-de/lumen_strings_remote.xml" "<string name=\"lumen_remote_pair_searching\">Fernbedienung wird gesucht…</string>" "<string name=\"lumen_remote_pair_searching\">Fernbedienung wird gesucht. In den Kopplungsmodus versetzen.</string>"
mut t15_enhance_back "$P/MenuRow.java" "    DYNAMIC_BLACK(MenuSection.PICTURE, RowKind.SWITCH, null)," "    DYNAMIC_BLACK(MenuSection.PICTURE, RowKind.SWITCH, null),
    CONTRAST_ENHANCE(MenuSection.PICTURE, RowKind.SWITCH, null),"
mut t15_enhance_row_tsv "$A" "DisplayManager	172	setDynamicBlackType" "DisplayManager	166	setDispContrastEnhanceLvl	int(int)	x
DisplayManager	172	setDynamicBlackType"
# t16 (t15 live BUG A): the ALLM row = the stock "switch when" choice, only in Auto, a step sends the other value
mut t16_allm_always_true "$PA/HdmiSequences.java" "        return allmSet(h, !h.allm());" "        return allmSet(h, true);"
mut t16_allm_no_auto_check "$PA/HdmiSequences.java" "        if (!AudioRules.allmShown(gameModeRead(h))) throw new NotAuto();" "        gameModeRead(h);"
mut t16_allm_no_hdmi_check "$PA/HdmiSequences.java" "        needHdmi(h);
        if (!AudioRules.allmShown" "        if (!AudioRules.allmShown"
mut t16_allm_shown_always "$P/AudioRules.java" "        return level == GAME_AUTO;" "        return level >= GAME_OFF;"
mut t16_allm_keys_swapped "$P/Menu.java" "return allm ? \"allm_signal\" : \"allm_device\";" "return allm ? \"allm_device\" : \"allm_signal\";"
mut t16_allm_switch_kind "$P/MenuRow.java" "    ALLM(MenuSection.HDMI, RowKind.CHOICE, null)," "    ALLM(MenuSection.HDMI, RowKind.SWITCH, null),"
mut t16_allm_visible_at_start "$P/MenuActivity.java" "        if (r == MenuRow.ALLM || r == MenuRow.GAME_SPEED) l.setVisibility(View.GONE);" "        if (r == MenuRow.GAME_SPEED) l.setVisibility(View.GONE);"
mut t16_allm_not_after_game_step "$P/MenuActivity.java" "                        allmFor(now);
" ""
mut t16_allm_not_on_open "$P/MenuActivity.java" "            allmFor(level);
" ""
mut t16_allm_menu_blind "$P/MenuActivity.java" "HdmiSequences.allmStep(hdmi)" "HdmiSequences.allmSet(hdmi, true)"
mut t16_allm_not_auto_shown "$P/MenuActivity.java" "        if (e instanceof HdmiSequences.NotAuto) {" "        if (false) {"
mut t16_allm_text "apps/LumenProjector/host/activity/res/values/strings_hdmi.xml" "<string name=\"allm_device\">@string/lumen_on_game_console</string>" "<string name=\"allm_device\">@string/lumen_auto_short</string>"
# t17 (gsi-stock analysis B1-B4, B6, B7): the X50 tree's sound list, no power-on AF / AF-when-moved,
# the speaker-mode key sends nothing, the focus key over the overlay only closes it, the picture tile on the mode row
mut t17_sound_news "$PA/Sequences.java" "SOUND_MODES = {3, 2, 1, 4, 12, 20}" "SOUND_MODES = {3, 2, 1, 4, 12, 20, 5}"
mut t17_sound_vocal "$PA/Sequences.java" "SOUND_MODES = {3, 2, 1, 4, 12, 20}" "SOUND_MODES = {3, 2, 1, 4, 12, 21, 20}"
mut t17_sound_game "$PA/Sequences.java" "SOUND_MODES = {3, 2, 1, 4, 12, 20}" "SOUND_MODES = {22, 3, 2, 1, 4, 12, 20}"
mut t17_sound_old_order "$PA/Sequences.java" "SOUND_MODES = {3, 2, 1, 4, 12, 20}" "SOUND_MODES = {20, 1, 2, 12, 4, 3}"
mut t17_sound_unknown_from_index0 "$PA/Sequences.java" "        int i = -1;
        for (int k = 0; k < SOUND_MODES.length; k++) if (SOUND_MODES[k] == cur) i = k;" "        int i = 0;
        for (int k = 0; k < SOUND_MODES.length; k++) if (SOUND_MODES[k] == cur) i = k;"
mut t17_sound_ai_named_auto "$P/Menu.java" "case 3: return \"sound_ai\";" "case 3: return \"sound_standard\";"
mut t17_sound_ai_text "apps/LumenProjector/host/activity/res/values/strings.xml" "<string name=\"sound_ai\">@string/lumen_ai_sound</string>" "<string name=\"sound_ai\">@string/lumen_auto_short</string>"
mut t17_sound_gmpf_unguarded_news "$PA/Gmpf.java" "if (!Sequences.isStockSoundMode(mode)) {" "if (!Sequences.isStockSoundMode(mode) && mode != 5) {"
mut t17_call4_gmpf "$PA/GmpfCall.java" "    SEND_FOCUS_STATUS(GmpfIface.FOCUS, HalCodes.PF_SEND_FOCUS_STATUS, \"sendFocusStatus\")," "    POWER_ON_AF_ENABLE(GmpfIface.FOCUS, 4, \"powerOnAFEnable\"),
    SEND_FOCUS_STATUS(GmpfIface.FOCUS, HalCodes.PF_SEND_FOCUS_STATUS, \"sendFocusStatus\"),"
mut t17_call4_row "$A" "ProjectorFocusManager	8	sendFocusStatus" "ProjectorFocusManager	4	powerOnAFEnable	void(boolean)	x
ProjectorFocusManager	8	sendFocusStatus"
mut t17_call5_row "$A" "ProjectorFocusManager	8	sendFocusStatus" "ProjectorFocusManager	5	isPowerOnAFEnabled	boolean()	x
ProjectorFocusManager	8	sendFocusStatus"
mut t17_md5_row "$A" "MotionDetectionManager	6	setAccTriggerAK" "MotionDetectionManager	5	getAngTriggerAF	boolean()	x
MotionDetectionManager	6	setAccTriggerAK"
mut t17_md5_gmpf "$PA/GmpfCall.java" "    SET_ACC_TRIGGER_AK(GmpfIface.MOTION, HalCodes.MD_SET_ACC_TRIGGER_AK, \"setAccTriggerAK\")," "    GET_ANG_TRIGGER_AF(GmpfIface.MOTION, 5, \"getAngTriggerAF\"),
    SET_ACC_TRIGGER_AK(GmpfIface.MOTION, HalCodes.MD_SET_ACC_TRIGGER_AK, \"setAccTriggerAK\"),"
mut t17_toggle_power_on_af "$PA/HalToggle.java" "    SMART_AF,
" "    POWER_ON_AF,
    SMART_AF,
"
mut t17_row_move_af "$P/MenuRow.java" "    SMART_AF(MenuSection.FOCUS, RowKind.TOGGLE, HalToggle.SMART_AF),
" "    SMART_AF(MenuSection.FOCUS, RowKind.TOGGLE, HalToggle.SMART_AF),
    MOVE_AF(MenuSection.FOCUS, RowKind.TOGGLE, HalToggle.MOVE_AK),
"
mut t17_setup_power_on_af_set "$P/X50SetupBridge.java" "if (!\"MOVE_AK\".equals(name)) return err(\"denied\");" "if (!\"MOVE_AK\".equals(name) && !\"POWER_ON_AF\".equals(name)) return err(\"denied\");"
mut t17_setup_power_on_af_get "$P/X50SetupBridge.java" "        b.putBoolean(\"MOVE_AK\", hal.get(HalToggle.MOVE_AK));" "        b.putBoolean(\"MOVE_AK\", hal.get(HalToggle.MOVE_AK));
        b.putBoolean(\"POWER_ON_AF\", hal.get(HalToggle.SMART_AF));"
mut t17_key64_steps_sound "$P/KeyReceiver.java" "                    TvFocus.toast(c, R.string.unavailable, false);" "                    new Thread(() -> { try { Sequences.soundStep(new Gmpf(), 1); } catch (Exception ex) { Log.w(App.TAG, \"x\"); } }).start();"
mut t17_focus_overlay_then_af "$P/KeyReceiver.java" "if (FocusActivity.closeOnFocusKey()) return;" "FocusActivity.closeOnFocusKey();"
mut t17_focus_close_says_closed "$P/FocusActivity.java" "        if (!sShown || a == null || a.isFinishing()) return false;" "        if (a == null || a.isFinishing()) return true;"
mut t17_focus_close_no_finish "$P/FocusActivity.java" "        Focuser.stop();
        a.finish();" "        Focuser.stop();"
mut t17_picture_tile_brightness "$P/HomePanel.java" "case \"picture\": return menu(MenuRow.PICTURE_MODE);" "case \"picture\": return menu(MenuRow.BRIGHTNESS);"
mut t17_tvinput_no_source_card "apps/tvinput/src/org/lumen/tvinput/HdmiInputs.java" "        openSourceOverlay(c);" ""
mut t17_viewer_menu_no_card "apps/tvinput/src/org/lumen/tvinput/PassthroughActivity.java" "                        HdmiInputs.openSourceOverlay(this);" ""
mut t17_tvinput_module_back "vendors/xgimi/platforms/mt9681/app/LumenTvInput.layers" "include   apps/tvinput/app.modules" "include   apps/tvinput/app.modules
module    lumen-source"
mut t17_tvinput_no_theme "vendors/xgimi/platforms/mt9681/app/LumenTvInput.layers" "include   apps/tvinput/app.modules
" ""
mut ui_old_accent "$U/theme/Theme.java" "LUMEN_BLUE = 0xFF3B78E7;" "LUMEN_BLUE = 0xFF2F6BFF;"
mut ui_menu_own_accent "$P/MenuActivity.java" "static final int ACCENT = Theme.Color.LUMEN_BLUE;" "static final int ACCENT = 0xFF2F6BFF;"
mut ui_icon_old_accent "apps/LumenProjector/host/activity/res/drawable/icon_projector.xml" "#FF3B78E7" "#FF2F6BFF"
mut ui_recipe_no_module "vendors/xgimi/platforms/mt9681/app/LumenProjector.layers" "module    lumen-ui" "# no module"
mut vocab_alias_unknown "apps/LumenProjector/host/activity/res/values/strings.xml" "@string/lumen_focus</string>" "@string/lumen_focus_x</string>"
mut vocab_text_missing_in_ja "apps/core/lumen-common-strings/res/values-ja/lumen_strings.xml" "<string name=\"lumen_focus\">" "<string name=\"lumen_focus_gone\">"
# t18: the projection Auto radio; MotionDetectionManager 8 true only from the Auto choice
mut t18_md8_true_in_desk_v5 "$PA/Sequences.java" "        h.autoReverseOff();
        h.putModeSet(b);" "        h.autoReverseOn();
        h.putModeSet(b);"
mut t18_md8_true_in_rear "$PA/Sequences.java" "        else if (!on) b = Hal.PUT_FRONT_DESK;" "        else if (!on) b = Hal.PUT_FRONT_DESK;
        h.autoReverseOn();"
mut t18_md8_true_in_ceiling_confirm "$PA/Sequences.java" "        h.pushPullScreenOff();" "        h.pushPullScreenOff();
        h.autoReverseOn();"
mut t18_md8_true_menu_desk "$P/MenuActivity.java" "bg(MenuRow.PLACEMENT, () -> showPlacement(false, Sequences.placement(hal, false)));" "bg(MenuRow.PLACEMENT, () -> { hal.autoReverseOn(); showPlacement(false, Sequences.placement(hal, false)); });"
mut t18_md8_true_menu_open "$P/MenuActivity.java" "            boolean auto = hal.autoReverse();
            int p = hal.putMode();" "            hal.autoReverseOn();
            boolean auto = hal.autoReverse();
            int p = hal.putMode();"
mut t18_md8_true_key "$P/KeyReceiver.java" "                    TvFocus.toast(c, R.string.unavailable, false);" "                    new Thread(() -> { try { new Gmpf().autoReverseOn(); } catch (Exception ex) { Log.w(App.TAG, \"x\"); } }).start();"
mut t18_md8_true_turn_always "$PA/Sequences.java" "        if (on) h.autoReverseOn();
        else h.autoReverseOff();" "        h.autoReverseOn();"
mut t18_md8_true_target_always "$PA/Sequences.java" "        return !autoNow;" "        return true;"
mut t18_md8_true_menu_target "$P/MenuActivity.java" "boolean target = Sequences.autoTurnTarget(autoBefore);" "boolean target = true;"
mut t18_gmpf_off_sends_true "$PA/Gmpf.java" "return call(GmpfCall.SET_AUTO_REVERSE, p -> p.writeBoolean(false), Parcel::readBoolean);" "return call(GmpfCall.SET_AUTO_REVERSE, p -> p.writeBoolean(true), Parcel::readBoolean);"
mut t18_gmpf_on_sends_false "$PA/Gmpf.java" "return call(GmpfCall.SET_AUTO_REVERSE, p -> p.writeBoolean(true), Parcel::readBoolean);" "return call(GmpfCall.SET_AUTO_REVERSE, p -> p.writeBoolean(false), Parcel::readBoolean);"
mut t18_gmpf_getter_sets_true "$PA/Gmpf.java" "return call(GmpfCall.GET_AUTO_REVERSE, null, Parcel::readBoolean);" "return call(GmpfCall.SET_AUTO_REVERSE, p -> p.writeBoolean(true), Parcel::readBoolean);"
mut t18_gmpf_getter_code "$PA/GmpfCall.java" "GET_AUTO_REVERSE(GmpfIface.MOTION, HalCodes.MD_GET_AUTO_REVERSE, \"getAutoReverse\")," "GET_AUTO_REVERSE(GmpfIface.MOTION, 10, \"getAutoReverse\"),"
mut t18_order "$PA/Sequences.java" "PLACEMENTS = {Placement.AUTO, Placement.DESK, Placement.CEILING};" "PLACEMENTS = {Placement.DESK, Placement.CEILING, Placement.AUTO};"
mut t18_orientation_under_auto "$PA/Sequences.java" "        if (auto) return Placement.AUTO;
" ""
mut t18_no_reread "$PA/Sequences.java" "            pause.ms(AUTO_READ_GAP_MS);
            now = h.autoReverse();" "            pause.ms(AUTO_READ_GAP_MS);"
mut t18_kind_choice "$P/MenuRow.java" "PLACEMENT(MenuSection.PROJECTION, RowKind.LIST, null)," "PLACEMENT(MenuSection.PROJECTION, RowKind.CHOICE, null),"
mut t18_ceiling_no_confirm "$P/MenuActivity.java" "if (!Sequences.ceilingNeedsConfirm(cur)) {" "if (true) {"
mut t18_menu_no_auto_read "$P/MenuActivity.java" "                    auto = hal.autoReverse();" "                    auto = false;"
mut t18_list_no_mark "$P/MenuActivity.java" "LinearLayout item = choice(str(Menu.placementKey(c)), c == shown);" "LinearLayout item = choice(str(Menu.placementKey(c)), false);"
mut t18_back_focus_picture "$P/MenuActivity.java" "View v = views.get(pickerRow);" "View v = views.get(MenuRow.PICTURE_MODE);"
mut t18_auto_text_desk "$P/Menu.java" "case AUTO: return \"put_auto\";" "case AUTO: return \"put_desk\";"
mut t18_put_auto_text "apps/LumenProjector/host/activity/res/values/strings.xml" "<string name=\"put_auto\">@string/lumen_auto_short</string>" "<string name=\"put_auto\">@string/lumen_ai_sound</string>"
mut t18_row9_missing "$A" "
MotionDetectionManager	9	getAutoReverse	" "
#MotionDetectionManager	9	getAutoReverse	"
mut t18_row8_false_only "$A" "MotionDetectionManager	8	setAutoReverse	boolean(boolean)	(false | true): " "MotionDetectionManager	8	setAutoReverse	boolean(boolean)	(false) only: "
# t19: game speed (stock game mode level: basic / top speed)
mut t19_top_no_reset "$PA/HdmiSequences.java" "        k.reset();" "        // no reset"
mut t19_reset_before_76 "$PA/HdmiSequences.java" "        h.gameOptionSet(topOption(cur));
        k.reset();" "        k.reset();
        h.gameOptionSet(topOption(cur));"
mut t19_top_hfr_lost "$PA/HdmiSequences.java" "return option == HdmiHal.GAME_OPTION_BASIC_HFR ? HdmiHal.GAME_OPTION_TOP_HFR : HdmiHal.GAME_OPTION_TOP;" "return HdmiHal.GAME_OPTION_TOP;"
mut t19_basic_hfr_lost "$PA/HdmiSequences.java" "return option == HdmiHal.GAME_OPTION_TOP_HFR ? HdmiHal.GAME_OPTION_BASIC_HFR : HdmiHal.GAME_OPTION_BASIC;" "return HdmiHal.GAME_OPTION_BASIC;"
mut t19_top_resent "$PA/HdmiSequences.java" "        if (cur < 0 || topSpeed(cur)) return cur;" "        if (cur < 0) return cur;"
mut t19_basic_resent "$PA/HdmiSequences.java" "        if (cur < 0 || !topSpeed(cur)) return cur;" "        if (cur < 0) return cur;"
mut t19_bad_option_sent "$PA/HdmiSequences.java" "        return o >= HdmiHal.GAME_OPTION_BASIC && o <= HdmiHal.GAME_OPTION_MAX ? o : -1;" "        return o;"
mut t19_top_one_value "$PA/HdmiSequences.java" "        return option == HdmiHal.GAME_OPTION_TOP_HFR || option == HdmiHal.GAME_OPTION_TOP;" "        return option == HdmiHal.GAME_OPTION_TOP;"
mut t19_speed_no_hdmi_check "$PA/HdmiSequences.java" "    static int gameSpeedRead(HdmiHal h) throws Exception {
        needHdmi(h);" "    static int gameSpeedRead(HdmiHal h) throws Exception {"
mut t19_menu_no_dialog "$P/MenuActivity.java" "                                    if (ans == ConfirmAnswer.CONFIRM) bg(r" "                                    if (true) bg(r"
mut t19_menu_skip_dialog "$P/MenuActivity.java" "                        // stock: top speed only after its dialog (the picture goes back to the default shape)" "                        if (true) { show(r, str(Menu.speedKey(HdmiSequences.gameSpeedTop(hdmi, () -> true)))); return; }"
mut t19_menu_no_open_read "$P/MenuActivity.java" "            show(MenuRow.GAME_SPEED, str(Menu.speedKey(HdmiSequences.gameSpeedRead(hdmi))));" ""
mut t19_speed_keys_swapped "$P/Menu.java" "return HdmiSequences.topSpeed(option) ? \"speed_top\" : \"speed_standard\";" "return HdmiSequences.topSpeed(option) ? \"speed_standard\" : \"speed_top\";"
mut t19_row_moved "$P/MenuRow.java" "    GAME_SPEED(MenuSection.HDMI, RowKind.CHOICE, null),
    HDMI_INPUTS(MenuSection.HDMI, RowKind.LINK, null)," "    HDMI_INPUTS(MenuSection.HDMI, RowKind.LINK, null),
    GAME_SPEED(MenuSection.HDMI, RowKind.CHOICE, null),"
mut t19_text_drift "apps/LumenProjector/host/activity/res/values/strings_speed.xml" "<string name=\"speed_top\">@string/lumen_top_speed</string>" "<string name=\"speed_top\">@string/lumen_position</string>"
mut t19_confirm_text_gone "apps/core/lumen-common-strings/res/values-de/lumen_strings.xml" "name=\"lumen_top_speed_turns_keystone_correction\"" "name=\"lumen_top_speed_turns_keystone_correction_x\""
mut t19_allow76_no_basic "$A" "t19 game speed row: 2 -> 1 / 3 -> 0" "t19 game speed row:"
# t20: zoom (stock ZoomStateView), lens shift (TiltShiftLensViewModel), the screen, the argument ranges, the unban
H=vendors/xgimi/modules/lumen-hal/src/org/lumen/hal
UB=devices/g0111/research/unbanned_lumenprojector.tsv
mut t20_zoom_no_start "$P/Zoom.java" "        h.zoomStart();
        session = true;" "        session = true;"
mut t20_zoom_no_finish_first "$P/Zoom.java" "            session = false;
            h.zoomFinish();
        }
        h.zoomStart();" "            session = false;
        }
        h.zoomStart();"
mut t20_zoom_no_prepare "$P/Zoom.java" "        h.kstPrepare(true, Hal.PREPARE_ZOOM);" "        // no prepare"
mut t20_zoom_prepare_type "$P/Zoom.java" "        h.kstPrepare(true, Hal.PREPARE_ZOOM);" "        h.kstPrepare(true, Hal.PREPARE_SHIFT);"
mut t20_zoom_no_hide_prepare "$P/Zoom.java" "        h.kstPrepare(false, Hal.PREPARE_ZOOM);" "        // no prepare off"
mut t20_zoom_left_dir "$P/Zoom.java" "                r = h.zoomOptical(opt + 1);" "                r = h.zoomOptical(opt - 1);"
mut t20_zoom_right_dir "$P/Zoom.java" "                r = h.zoomOptical(opt - 1);" "                r = h.zoomOptical(opt + 1);"
mut t20_zoom_limit_dir "$P/Zoom.java" "                int next = limit + 1;" "                int next = limit - 1;"
mut t20_zoom_no_end_min "$P/Zoom.java" "            if (p >= max) return ZoomResult.AT_MIN;" ""
mut t20_zoom_no_end_max "$P/Zoom.java" "            if (p <= 0) return ZoomResult.AT_MAX;" ""
mut t20_zoom_95_beyond "$P/Zoom.java" "            } else if (p < limitSteps + optMax) {" "            } else if (p <= limitSteps + optMax) {"
mut t20_zoom_digital_dir "$P/Zoom.java" "                int next = dig + 1;" "                int next = dig - 1;"
mut t20_zoom_no_range_check "$P/Zoom.java" "        if (oMax < 0 || oMax > MAX_OPTICAL || Math.abs(dMin) > MAX_DIGITAL || Math.abs(dMax) > MAX_DIGITAL) {" "        if (false) {"
mut t20_zoom_no_limit_check "$P/Zoom.java" "        if (lim > 0 || lim < -l) {" "        if (false) {"
mut t20_zoom_af_always "$P/Zoom.java" "s[1] != entryOpt && h.shiftProMode() != 1" "h.shiftProMode() != 1"
mut t20_zoom_af_pro "$P/Zoom.java" "s[1] != entryOpt && h.shiftProMode() != 1" "s[1] != entryOpt"
mut t20_zoom_no_finish_close "$P/Zoom.java" "            try {
                h.zoomFinish();
            } catch (Exception e) {
                if (first == null) first = e;
            }" ""
mut t20_zoom_limit_pos "$P/Zoom.java" "            return inLimit ? limitSteps - Math.abs(limit) : opt + limitSteps;" "            return opt + limitSteps;"
mut t20_zoom_debounce "$P/Zoom.java" "DEBOUNCE_MS = 220" "DEBOUNCE_MS = 100"
mut t20_zoom_ratio "$P/Zoom.java" "            if (v <= 100) v = 125;" ""
mut t20_shift_dir "$P/LensHold.java" "            case UP: return front ? Hal.SHIFT_UP : Hal.SHIFT_DOWN;" "            case UP: return front ? Hal.SHIFT_DOWN : Hal.SHIFT_UP;"
mut t20_shift_lr "$P/LensHold.java" "            case LEFT: return front ? Hal.SHIFT_LEFT : Hal.SHIFT_RIGHT;" "            case LEFT: return front ? Hal.SHIFT_RIGHT : Hal.SHIFT_LEFT;"
mut t20_shift_rear_desk "$P/LensHold.java" "putMode == Hal.PUT_FRONT_DESK || putMode == Hal.PUT_REAR_DESK" "putMode == Hal.PUT_FRONT_DESK"
mut t20_shift_no_stop "$P/LensHold.java" "        h.shiftMove(Hal.SHIFT_STOP);" "        // no stop"
mut t20_shift_no_comp "$P/LensHold.java" "        h.shiftCompensation();" "        // no compensation"
mut t20_shift_clear_first "$P/LensHold.java" "        h.shiftMove(Hal.SHIFT_STOP);
        moving = -1;" "        moving = -1;
        h.shiftMove(Hal.SHIFT_STOP);"
mut t20_shift_mark_after "$P/LensHold.java" "        moving = d;
        h.shiftMove(d);" "        h.shiftMove(d);
        moving = d;"
mut t20_shift_resend "$P/LensHold.java" "        if (moving == d) return;" ""
mut t20_shift_no_stop_first "$P/LensHold.java" "        if (moving >= 0) stop();" ""
mut t20_shift_no_prepare "$P/LensHold.java" "        h.kstPrepare(true, Hal.PREPARE_SHIFT);" "        // no prepare"
mut t20_shift_no_hide "$P/LensHold.java" "            h.kstPrepare(false, Hal.PREPARE_SHIFT);" "            // no prepare off"
mut t20_shift_watchdog "$P/LensHold.java" "WATCHDOG_MS = 700" "WATCHDOG_MS = 5000"
mut t20_act_no_focus_stop "$P/LensActivity.java" "        if (!has) stop();" ""
mut t20_act_no_feed "$P/LensActivity.java" "        } else if (down) {
            feed();
        } else {
            stop();" "        } else if (down) {
            press(k);
        } else {
            stop();"
mut t20_act_no_watchdog "$P/LensActivity.java" "            if (LENS.moving()) H.postDelayed(WATCHDOG, LensHold.WATCHDOG_MS);" ""
# x50-feedback1: the shift page's range picture (98 reads) and the shared corner page
mut fb1_range_no_read_on_open "$P/LensActivity.java" "                    HAL.shiftPage(true);
                    readShift();" "                    HAL.shiftPage(true);"
mut fb1_range_no_read_after_stop "$P/LensActivity.java" "            H.removeCallbacks(shiftRead);
            H.post(shiftRead);" "            H.removeCallbacks(shiftRead);"
mut fb1_range_not_followed "$P/LensActivity.java" "        if (LENS.moving() && !closed) H.postDelayed(shiftRead, SHIFT_READ_MS);" ""
mut fb1_range_on_zoom_page "$P/LensActivity.java" "range.setVisibility(shiftPage ? android.view.View.VISIBLE : android.view.View.GONE);" "range.setVisibility(android.view.View.VISIBLE);"
mut fb1_shift_any_orientation "$PA/Gmpf.java" "if (orientation != 0 && orientation != 1) throw" "if (orientation < 0) throw"
mut fb1_shift_call_dropped "$PA/GmpfCall.java" '    GET_TILT_SHIFT_MOVE_POSITION_PERCENTAGE(GmpfIface.FOCUS, HalCodes.PF_GET_TILT_SHIFT_MOVE_POSITION_PERCENTAGE, "getTiltShiftMovePositionPercentage", "0..1"),' ''
mut fb1_corner_back_to_text "$P/CornerActivity.java" "        view.show(corner, Boolean.TRUE.equals(can.get(KeystoneDir.UP)), Boolean.TRUE.equals(can.get(KeystoneDir.DOWN))," "        view.show(corner, true, Boolean.TRUE.equals(can.get(KeystoneDir.DOWN)),"
mut t20_act_no_debounce "$P/LensActivity.java" "                if (now - lastZoomKey < Zoom.DEBOUNCE_MS) return true;   // stock fastClickTime, repeats included" ""
mut t20_act_no_close "$P/LensActivity.java" "    @Override protected void onPause() {
        closeAll();" "    @Override protected void onPause() {"
mut t20_act_no_pushpull "$P/LensOpen.java" "        step(failed, \"setPushPullScreenState(0)\", () -> h.pushPullScreenState(0));" "        // no 147(0)"
# x50-zoom-texts: the lens screen opening, each stock call on its own (LensOpen), the reason of a not ready zoom page
mut lens_open_one_try "$P/LensOpen.java" "    private static void step(List<String> failed, String what, Step s) {
        try {
            s.run();
        } catch (Exception e) {
            failed.add(what + \": \" + e);
        }
    }" "    private static void step(List<String> failed, String what, Step s) {
        try {
            if (failed.isEmpty()) s.run();
        } catch (Exception e) {
            failed.add(what + \": \" + e);
        }
    }"
mut lens_open_zoom_first "$P/LensOpen.java" "        step(failed, \"getUitiltShiftSwithStatus(false)\", () -> h.shiftPage(false));
        step(failed, \"zoom page\", zoom::open);" "        step(failed, \"zoom page\", zoom::open);
        step(failed, \"getUitiltShiftSwithStatus(false)\", () -> h.shiftPage(false));"
mut lens_open_147_every_time "$P/LensOpen.java" "        if (!onVendor) {
            onVendor = true;" "        if (true) {
            onVendor = true;"
mut lens_open_no_104 "$P/LensOpen.java" "            step(failed, \"setTiltShiftKstAlgInfo\", h::shiftKstAlgInfo);" ""
mut lens_open_failures_lost "$P/LensOpen.java" "            failed.add(what + \": \" + e);" "            // dropped"
mut lens_leave_always "$P/LensOpen.java" "        if (!onVendor) return null;" ""
mut lens_leave_keeps_state "$P/LensOpen.java" "        onVendor = false;" ""
mut lens_act_old_open "$P/LensActivity.java" "            for (String f : SCREEN.open()) Log.w(App.TAG, \"zoom open: \" + f);   // each stock call on its own (LensOpen)" "            try { HAL.pushPullScreenState(1); ZOOM.open(); } catch (Exception e) { Log.w(App.TAG, \"zoom open: \" + e); }"
mut lens_act_en_dash "$P/LensActivity.java" "%.2fx - %.2fx" "%.2fx – %.2fx"
# the network API's lens steps (DirectLens over the screen's engines, the shared LensPulse)
mut ctl_zoom_dir "$P/DirectLens.java" "BIGGER.equals(dir) ? -1 : ProjectorFeatures.LensSteps.SMALLER.equals(dir) ? 1 : 0;" "BIGGER.equals(dir) ? 1 : ProjectorFeatures.LensSteps.SMALLER.equals(dir) ? -1 : 0;"
mut ctl_zoom_no_debounce "$P/DirectLens.java" "                    if (i > 0) sleep.sleep(Zoom.DEBOUNCE_MS);" ""
mut ctl_zoom_no_close "$P/DirectLens.java" "        close(false);" ""
mut ctl_zoom_at_end_done "$P/DirectLens.java" "            return ProjectorFeatures.Result.refused(ProjectorFeatures.LensSteps.AT_END, null);" "            return ProjectorFeatures.Result.done(null);"
mut ctl_zoom_unready_steps "$P/DirectLens.java" "            if (zoom.ready()) {" "            if (true) {"
mut ctl_shift_no_page "$P/DirectLens.java" "            h.shiftPage(true);" ""
mut ctl_shift_hold "$P/DirectLens.java" "}, steps, LensPulse.SHIFT_MS, sleep);" "}, steps, LensPulse.SHIFT_MS + 1, sleep);"
mut ctl_shift_no_leave "$P/DirectLens.java" "        String left = screen.leave();" "        String left = null;"
mut ctl_shift_key_up "$P/DirectLens.java" "            case ProjectorFeatures.LensSteps.UP: return LensKey.UP;" "            case ProjectorFeatures.LensSteps.UP: return LensKey.DOWN;"
mut ctl_shift_no_hide "$P/DirectLens.java" "            shift.hide();" ""
mut ctl_shift_partial_done "$P/DirectLens.java" "        return n == steps ? ProjectorFeatures.Result.done(null) : ProjectorFeatures.Result.failed(null);" "        return ProjectorFeatures.Result.done(null);"
mut ctl_pulse_no_gap apps/core/lumen-menu/src/org/lumen/menu/LensPulse.java "                    s.sleep(GAP_MS);" ""
mut ctl_pulse_focus_ms apps/core/lumen-menu/src/org/lumen/menu/LensPulse.java "FOCUS_MS = 400;" "FOCUS_MS = 300;"
mut ctl_pulse_no_stop_on_fail apps/core/lumen-menu/src/org/lumen/menu/LensPulse.java "            m.stop();" "            if (failed == null) m.stop();"
mut ctl_pulse_cut_goes_on apps/core/lumen-menu/src/org/lumen/menu/LensPulse.java "            if (cut) {" "            if (false) {"
mut ctl_pulse_fail_lost apps/core/lumen-menu/src/org/lumen/menu/LensPulse.java "            if (failed != null) throw failed;" ""
mut zoom_problem_kept "$P/Zoom.java" "        problem = null;
        limitSteps = l;" "        limitSteps = l;"
mut zoom_problem_190_vague "$P/Zoom.java" "{ problem = \"190 limit \" + lim + \" of \" + l; return; }" "{ problem = \"reads\"; return; }"
mut t20_act_reset_partial "$P/LensActivity.java" "                Sequences.keystoneReset(HAL);" "                Sequences.iChipReset(HAL);"
mut t20_act_eye_cover "$P/LensActivity.java" "!Menu.mayOpenOver(KeyReceiver.topPackage(this))" "false"
mut t20_menu_row_order "$P/MenuRow.java" "    ZOOM_SHIFT(MenuSection.KEYSTONE, RowKind.LINK, null),
    KEYSTONE_RESET(MenuSection.KEYSTONE, RowKind.ACTION, null)," "    KEYSTONE_RESET(MenuSection.KEYSTONE, RowKind.ACTION, null),
    ZOOM_SHIFT(MenuSection.KEYSTONE, RowKind.LINK, null),"
mut t20_menu_light_section "$P/MenuRow.java" "    LIGHT(MenuSection.PICTURE, RowKind.SLIDER, null)," "    LIGHT(MenuSection.PROJECTION, RowKind.SLIDER, null),"
mut t20_menu_no_open "$P/MenuActivity.java" "new Intent(this, LensActivity.class)" "new Intent(this, CornerActivity.class)"
mut t20_manifest_exported "apps/LumenProjector/host/activity/AndroidManifest.xml" "            android:name=\".LensActivity\"
            android:exported=\"false\"" "            android:name=\".LensActivity\"
            android:exported=\"true\""
mut t20_gmpf_11_value "$PA/Gmpf.java" "p -> p.writeByte((byte) Hal.KEYSTONE_LOW_DEFAULT)" "p -> p.writeByte((byte) 51)"
mut t20_gmpf_af_value "$PA/Gmpf.java" "p -> p.writeByte((byte) Hal.AF_AFTER_ZOOM)" "p -> p.writeByte((byte) 46)"
mut t20_gmpf_88_float "$PA/Gmpf.java" "p.writeInt(type); p.writeFloat(0f);" "p.writeInt(type); p.writeFloat(1f);"
mut t20_gmpf_88_range "$PA/Gmpf.java" "if (type < Hal.SHIFT_UP || type > Hal.SHIFT_STOP) throw" "if (false) throw"
mut t20_gmpf_query_any "$PA/Gmpf.java" "final int steps = q == Hal.ZOOM_Q_START ? 1 : 10;" "final int steps = 10;"
mut t20_spec_11 "$PA/GmpfCall.java" "\"correctKeystone\", \"50\")" "\"correctKeystone\", \"0..100\")"
mut t20_spec_88 "$PA/GmpfCall.java" "\"setTiltShiftMove\", \"1..5,f:0;9..10,f:-5000..5000;13,f:0;18..21,f:20\")" "\"setTiltShiftMove\", \"1..13,f:0\")"
mut t20_spec_95 "$PA/GmpfCall.java" "\"setOpticalZoomStep\", \"0..200\")" "\"setOpticalZoomStep\", \"0..100\")"
# x50-zoom: the X50 Ultra reads optical 0..94 (97), the beta4 bound 64 kept the zoom page shut
mut zoom_spec_95_old "$PA/GmpfCall.java" "\"setOpticalZoomStep\", \"0..200\")" "\"setOpticalZoomStep\", \"0..64\")"
mut zoom_row_95_old "$A" "setOpticalZoomStep	int(int)	args:0..200	" "setOpticalZoomStep	int(int)	args:0..64	"
mut zoom_bound_old "$P/Zoom.java" "static final int MAX_OPTICAL = 200," "static final int MAX_OPTICAL = 64,"
mut zoom_bound_edge "$P/Zoom.java" "if (oMax < 0 || oMax > MAX_OPTICAL ||" "if (oMax < 0 || oMax >= MAX_OPTICAL ||"
mut zoom_bound_none "$P/Zoom.java" "if (oMax < 0 || oMax > MAX_OPTICAL ||" "if (oMax < 0 ||"
mut zoom_bound_digital "$P/Zoom.java" "MAX_DIGITAL = 200, MAX_LIMIT = 16;" "MAX_DIGITAL = 100, MAX_LIMIT = 16;"
mut zoom_bound_limit "$P/Zoom.java" "MAX_DIGITAL = 200, MAX_LIMIT = 16;" "MAX_DIGITAL = 200, MAX_LIMIT = 0;"
mut t20_spec_gone "$PA/GmpfCall.java" "\"setDlpLumensLevel\", \"1..11\")" "\"setDlpLumensLevel\")"
mut t20_spec_eye "$PA/GmpfCall.java" "\"setHumanDetectOnOff\", \"0..1\")" "\"setHumanDetectOnOff\")"
mut t20_row_range "$A" "setDlpLumensLevel	void(byte)	args:1..11	" "setDlpLumensLevel	void(byte)	args:0..11	"
mut t20_row_147_gone "$A" "
SystemManager	147	setPushPullScreenState	" "
#SystemManager	147	setPushPullScreenState	"
mut t20_unban_gone "$UB" "LumenProjector	ProjectorFocusManager	3	autoFocus	args:47	" "#LumenProjector	ProjectorFocusManager	3	autoFocus	args:47	"
mut t20_unban_range "$UB" "correctKeystone	args:50	" "correctKeystone	args:0..127	"
mut t20_unban_other_app "$UB" "LumenProjector	DisplayManager	11" "apps/eyeguard	DisplayManager	11"
mut t20_transport_no_check "$H/AidlTransport.java" "            if (spec != null && !ArgSpec.matches(spec, words(data, start))) {" "            if (false) {"
mut t20_transport_check_after "$H/AidlTransport.java" "    default String args() { return null; }" "    default String args() { return \"\"; }"
mut t20_argspec_lower "$H/ArgSpec.java" "return v >= r[0] && v <= r[1];" "return v > r[0] && v <= r[1];"
mut t20_argspec_upper "$H/ArgSpec.java" "return v >= r[0] && v <= r[1];" "return v >= r[0];"
mut t20_argspec_len "$H/ArgSpec.java" "            if (at >= words.length) return false;" ""
mut t20_argspec_none "$H/ArgSpec.java" "                if (words.length == 0) return true;" "                return true;"
mut t20_argspec_reversed "$H/ArgSpec.java" "            return a <= b ? new long[] {a, b} : null;" "            return new long[] {Math.min(a, b), Math.max(a, b)};"
mut t20_argspec_float "$H/ArgSpec.java" "        return Float.floatToIntBits(f);" "        return (int) f;"
mut t20_zoom_text_drift "apps/LumenProjector/host/activity/res/values/strings_zoom.xml" "<string name=\"zs_mode_shift\">@string/lumen_position</string>" "<string name=\"zs_mode_shift\">@string/lumen_top_speed</string>"
mut t20_zoom_text_gone "apps/core/lumen-common-strings/res/values-de/lumen_strings.xml" "name=\"lumen_zoom_and_shift\"" "name=\"lumen_zoom_and_shift_x\""
mut t20_readme_never "vendors/xgimi/apps/eyeguard/README.md" "## Eye-protection settings: only the projector menu writes them" "## Rule: never change the user's eye-protection settings"
# beta2 (gsi-stock analysis): the v1.2.54 hash only through the firmware-bound rule
mut rule_v1254_dropped_proj "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java" "X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254, X50_V1338_FIRMWARE, X50_V1338);" "X50_RULE = new HashRule(X50, X50_V1338_FIRMWARE, X50_V1338);"
# stock v1.3.38 (gsi-stock analysis): its hash only on v1.3.38, through the same rule
mut rule_v1338_dropped_proj "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java" "X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254, X50_V1338_FIRMWARE, X50_V1338);" "X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254);"
mut rule_v1338_other_fw_proj "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java" 'X50_V1338_FIRMWARE = "v1.3.38";' 'X50_V1338_FIRMWARE = "v1.2.64";'
mut rule_v1254_other_fw_proj "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java" 'X50_V1254_FIRMWARE = "v1.2.54";' 'X50_V1254_FIRMWARE = "v1.2.64";'
mut rule_any_firmware_proj vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HashRule.java 'if (h.equals(hash[i]) && f.equals(firmware[i])) return true;' 'if (h.equals(hash[i])) return true;'
mut rule_codes54_dropped_proj apps/LumenProjector/host/activity/test/run.sh ' --codes "$G/devices/g0111/research/aidl_codes_v1254.tsv"' ''
mut rule_codes1338_dropped_proj apps/LumenProjector/host/activity/test/run.sh ' --codes "$G/devices/g0111/research/aidl_codes_v1338.tsv"' ''
# the TITAN stock v1.3.44 (stock analysis): its own hash, only on v1.3.44 and only through the TITAN rule
mut rule_v1344_dropped_proj "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java" "X50_V1338_FIRMWARE, X50_V1338, TITAN_V1344_FIRMWARE, TITAN_V1344);" "X50_V1338_FIRMWARE, X50_V1338);"
mut rule_v1344_other_fw_proj "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java" 'TITAN_V1344_FIRMWARE = "v1.3.44";' 'TITAN_V1344_FIRMWARE = "v1.3.38";'
mut rule_v1344_on_other_line_proj "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java" "X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254, X50_V1338_FIRMWARE, X50_V1338);" "X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254, X50_V1338_FIRMWARE, X50_V1338, TITAN_V1344_FIRMWARE, TITAN_V1344);"
mut rule_codes1344_dropped_proj apps/LumenProjector/host/activity/test/run.sh ' --codes "$G/vendors/xgimi/lines/titan/research/aidl_codes_v1344.tsv"' ''
mut fw1344_level_dropped "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfFirmware.java" "DYNAMIC_BLACK_LEVEL(GmpfHash.X50_V1338, GmpfHash.TITAN_V1344)," "DYNAMIC_BLACK_LEVEL(GmpfHash.X50_V1338),"
mut fw1344_lens_dropped "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfFirmware.java" "LENS_MEMORY(GmpfHash.X50, GmpfHash.X50_V1254, GmpfHash.X50_V1338, GmpfHash.TITAN_V1299, GmpfHash.TITAN_V1344, GmpfHash.RS30)," "LENS_MEMORY(GmpfHash.X50, GmpfHash.X50_V1254, GmpfHash.X50_V1338, GmpfHash.TITAN_V1299, GmpfHash.RS30),"
# rs30-menu: the RS30's picture rows, screen displacement and pan-tilt head (Rs30RowsTest, ProjectorTest rs30Guards)
mut rs30_memc_no_fd_off "$PA/PictureSequences.java" "        h.fdBoostOff();
" ""
mut rs30_memc_read_ignores_fd "$PA/PictureSequences.java" "if (h.fdBoost() == PictureHal.ON) return MEMC_ORIGINAL;" "h.fdBoost();"
mut rs30_memc_level_4 "$PA/PictureSequences.java" "        if (level < PictureHal.MEMC_OFF || level > PictureHal.MEMC_MAX) throw new IllegalArgumentException(\"memc \" + level);" "        if (level < 0) throw new IllegalArgumentException(\"memc \" + level);"
mut rs30_gamut_order "$PA/PictureSequences.java" '{"native", "bt2020", "adobe", "p3", "bt709"}' '{"native", "bt2020", "p3", "adobe", "bt709"}'
mut rs30_gamut_mode_any "$PA/PictureSequences.java" "        if (mode < PictureHal.PICTURE_MODE_MIN || mode > PictureHal.PICTURE_MODE_MAX) return -1;
" ""
mut rs30_gamut_mode_max "$PA/PictureHal.java" "int PICTURE_MODE_MAX = 41;" "int PICTURE_MODE_MAX = 63;"
mut rs30_gamut_office "$PA/PictureSequences.java" "return pictureMode != OFFICE_MODE;" "return true;"
mut rs30_gamut_source "$PA/PictureSequences.java" "return hdmiPort >= 1 && hdmiPort <= PictureHal.SOURCE_MAX ? hdmiPort : PictureHal.SOURCE_NONE;" "return Math.max(0, hdmiPort);"
mut rs30_gamut_set_any "$PA/PictureSequences.java" "        if (token(GAMUT_TOKENS, GAMUT_VALUES, value) == null) throw new IllegalArgumentException(\"gamut \" + value);" ""
mut rs30_ai_readback "$PA/PictureSequences.java" "        return h.aiContrast() == PictureHal.ON;" "        h.aiContrast();
        return on;"
mut rs30_rbe_readback "$PA/PictureSequences.java" "        return h.antiRbe() == PictureHal.ON;" "        return h.antiRbe() != 0;"
# x50fam-parity: the TITAN rainbow reduction mode (shown only while the switch is on, enhanced closed in Boost)
mut rbemode_shown_while_off "$PA/X50PictureRows.java" "        x.hideIf(FeatureId.PICTURE_ANTI_RBE_MODE, !on);
" ""
mut rbemode_boost_ignored "$PA/PictureSequences.java" "        return boostModel && lensDispMode != Hal.LENS_DISP_BOOST;" "        return boostModel;"
mut rbemode_no_grey "$PA/X50PictureRows.java" "        x.greyIf(FeatureId.PICTURE_ANTI_RBE_MODE, \"enhanced\", !enhancedOpen());" ""
mut rbemode_write_while_off "$PA/X50PictureRows.java" "                if (p.antiRbe() != PictureHal.ON) return Result.refused(R_UNAVAILABLE, readNow());   // stock: hidden while off
" ""
mut rbemode_enhanced_in_boost "$PA/X50PictureRows.java" "                if (mode == PictureHal.RBE_ENHANCED && !enhancedOpen()) return Result.refused(R_NOT_BOOST, readNow());
" ""
mut rbemode_no_readback "$PA/X50PictureRows.java" "                return check(PictureSequences.antiRbeModeSet(p, mode) == mode);" "                PictureSequences.antiRbeModeSet(p, mode); return check(true);"
mut rbemode_tokens_swapped "$PA/PictureSequences.java" "RBE_TOKENS = {\"standard\", \"enhanced\"};" "RBE_TOKENS = {\"enhanced\", \"standard\"};"
mut rbemode_titan_dropped "$P/ModelMenu.java" "FeatureId.KEYSTONE_COLOR_UNIFORMITY, FeatureId.PICTURE_ANTI_RBE_MODE)," "FeatureId.KEYSTONE_COLOR_UNIFORMITY),"
mut rbemode_guard_dropped "$PA/Gmpf.java" "        firmwareGuard(FeatureId.PICTURE_ANTI_RBE_MODE, GmpfFirmware.RAINBOW_REDUCTION, GmpfIface.DISPLAY, \"antiRbeModeSet\");
" ""
mut rbemode_any_value "$PA/Gmpf.java" "        if (mode != PictureHal.RBE_STANDARD && mode != PictureHal.RBE_ENHANCED) {" "        if (false) {"
mut rbemode_no_firmware_row "$PA/X50FirmwareRows.java" "            case PICTURE_ANTI_RBE_MODE:
" ""
mut rs30_sr_readback "$PA/PictureSequences.java" "        return superResOn(h.aisr());" "        h.aisr();
        return on;"
mut rs30_pan_ignored "$P/PanTiltMove.java" "case PanTiltHal.LEFT: return pan ? PanTiltHal.HEAD_LEFT : 0;" "case PanTiltHal.LEFT: return PanTiltHal.HEAD_LEFT;"
mut rs30_stop_swapped "$P/PanTiltMove.java" "? PanTiltHal.HEAD_STOP_TILT : PanTiltHal.HEAD_STOP_PAN;" "? PanTiltHal.HEAD_STOP_PAN : PanTiltHal.HEAD_STOP_TILT;"
mut rs30_head_every_repeat "$P/PanTiltMove.java" "if (headMoving || h.translate(d, true) != PanTiltHal.AT_EDGE) return PanTiltStep.EDGE;" "if (h.translate(d, true) != PanTiltHal.AT_EDGE) return PanTiltStep.EDGE;"
mut rs30_head_no_recheck "$P/PanTiltMove.java" "if (headMoving || h.translate(d, true) != PanTiltHal.AT_EDGE) return PanTiltStep.EDGE;" "if (headMoving) return PanTiltStep.EDGE;"
mut rs30_up_keeps_moving "$P/PanTiltMove.java" "        stops(stop, headMoving ? stopCommand(headDirection) : stop);
        headMoving = false;
        return true;" "        stops(stop, headMoving ? stopCommand(headDirection) : stop);
        return true;"
mut rs30_up_only_moving "$P/PanTiltMove.java" "        if (d == 0) return false;
        int stop = stopCommand(d);" "        if (d == 0 || !headMoving) return false;
        int stop = stopCommand(d);"
mut rs30_close_no_stop "$P/PanTiltMove.java" "        try {
            stopHead();
        } finally {" "        try {
        } finally {"
# review P3-1 / P3-2: the turning axis stopped by another arrow's UP, the flag dropped only after the stops, retries
mut rs30_up_second_stop_dropped "$P/PanTiltMove.java" "stops(stop, headMoving ? stopCommand(headDirection) : stop);" "stops(stop, stop);"
mut rs30_up_clear_first "$P/PanTiltMove.java" "        int stop = stopCommand(d);
        stops(stop, headMoving ? stopCommand(headDirection) : stop);
        headMoving = false;" "        int stop = stopCommand(d);
        int moving = headMoving ? stopCommand(headDirection) : stop;
        headMoving = false;
        stops(stop, moving);"
mut rs30_stophead_one_axis "$P/PanTiltMove.java" "stops(PanTiltHal.HEAD_STOP_PAN, PanTiltHal.HEAD_STOP_TILT);" "stops(PanTiltHal.HEAD_STOP_PAN, PanTiltHal.HEAD_STOP_PAN);"
mut rs30_stophead_only_moving "$P/PanTiltMove.java" "    void stopHead() throws Exception {
        stops(" "    void stopHead() throws Exception {
        if (!headMoving) return;
        stops("
mut rs30_stophead_clear_first "$P/PanTiltMove.java" "        stops(PanTiltHal.HEAD_STOP_PAN, PanTiltHal.HEAD_STOP_TILT);
        headMoving = false;" "        headMoving = false;
        stops(PanTiltHal.HEAD_STOP_PAN, PanTiltHal.HEAD_STOP_TILT);"
mut rs30_stops_end_at_failure "$P/PanTiltMove.java" "                if (failed == null) failed = e;" "                throw e;"
mut rs30_stops_failure_hidden "$P/PanTiltMove.java" "        if (failed != null) throw failed;" ""
mut rs30_retry_unbounded "$P/PanTiltMove.java" "return headMoving && retries++ < STOP_RETRIES;" "return headMoving;"
mut rs30_retry_never "$P/PanTiltMove.java" "return headMoving && retries++ < STOP_RETRIES;" "return false;"
mut rs30_retry_no_reset "$P/PanTiltMove.java" "        headDirection = d;
        retries = 0;" "        headDirection = d;"
mut rs30_close_resume_lost_on_fail "$P/PanTiltMove.java" "        try {
            stopHead();
        } finally {
            try {
                if (ak) h.moveAkTriggerSet(true);" "        stopHead();
        {
            try {
                if (ak) h.moveAkTriggerSet(true);"
# review P3-3: at most one repeat waits for the HAL thread
mut rs30_gate_repeat_always "$P/RepeatGate.java" "        return waiting.compareAndSet(0, 1);" "        waiting.incrementAndGet();
        return true;"
mut rs30_gate_first_gated "$P/RepeatGate.java" "        if (repeatCount == 0) {
            waiting.incrementAndGet();
            return true;
        }
" ""
mut rs30_gate_taken_noop "$P/RepeatGate.java" "        waiting.decrementAndGet();" ""
mut rs30_move_ungated "$P/MoveActivity.java" "        else if (REPEATS.offer(e.getRepeatCount())) H.post(() -> press(code));" "        else H.post(() -> press(code));"
mut rs30_move_taken_missing "$P/MoveActivity.java" "        REPEATS.taken();
" ""
mut rs30_move_retry_unarmed "$P/MoveActivity.java" "        if (MOVE.retryStop()) H.postDelayed(WATCHDOG, LensHold.WATCHDOG_MS);" "        MOVE.retryStop();"
mut rs30_move_release_no_retry "$P/MoveActivity.java" "            MOVE.up(code);
        } catch (Exception ex) {
            Log.w(App.TAG, \"pan-tilt stop: \" + ex);
        }
        retryStop();" "            MOVE.up(code);
        } catch (Exception ex) {
            Log.w(App.TAG, \"pan-tilt stop: \" + ex);
        }"
mut rs30_move_close_no_retry "$P/MoveActivity.java" "                Log.w(App.TAG, \"screen displacement close: \" + ex);
            }
            retryStop();" "                Log.w(App.TAG, \"screen displacement close: \" + ex);
            }"
mut rs30_move_watchdog_no_retry "$P/MoveActivity.java" "            Log.w(App.TAG, \"pan-tilt watchdog stop: \" + e);
        }
        retryStop();" "            Log.w(App.TAG, \"pan-tilt watchdog stop: \" + e);
        }"
mut rs30_open_no_pause "$P/PanTiltMove.java" "        ak = h.moveAk();
        if (ak) h.moveAkTriggerSet(false);" "        ak = h.moveAk();"
mut rs30_head_no_resume "$P/PanTiltMove.java" "        if (ak) h.moveAkTriggerSet(true);
        h.headMove(cmd);" "        h.headMove(cmd);"
mut rs30_numpad_lost "$P/PanTiltMove.java" "case KEY_LEFT: case KEY_NUMPAD_4: return PanTiltHal.LEFT;" "case KEY_LEFT: return PanTiltHal.LEFT;"
mut rs30_head_up_value "$PA/PanTiltHal.java" "int HEAD_UP = 6;" "int HEAD_UP = 2;"
mut rs30_guard_memc_set "$PA/Gmpf.java" "        extraGuard(FeatureId.PICTURE_MEMC, \"memcLevelSet\");
" ""
mut rs30_guard_head "$PA/Gmpf.java" "        extraGuard(FeatureId.ZOOM_MOVE, \"headMove\");
" ""
mut rs30_guard_gamut_set "$PA/Gmpf.java" "        extraGuard(FeatureId.PICTURE_GAMUT, \"gamutSet\");
" ""
mut rs30_guard_noop "$PA/Gmpf.java" "        if (!ModelMenu.of(m).has(f)) throw new IllegalStateException(" "        if (false) throw new IllegalStateException("
mut rs30_head_range "$PA/Gmpf.java" "if (cmd < PanTiltHal.HEAD_LEFT || cmd > PanTiltHal.HEAD_STOP_TILT)" "if (cmd < 0 || cmd > 13)"
mut rs30_head_float "$PA/Gmpf.java" "p.writeInt(cmd); p.writeFloat(0f);" "p.writeInt(cmd); p.writeFloat(1f);"
mut rs30_fd_value "$PA/Gmpf.java" "p.writeInt(PictureHal.WINDOW); p.writeInt(0); }, Parcel::readBoolean);" "p.writeInt(PictureHal.WINDOW); p.writeInt(1); }, Parcel::readBoolean);"
mut rs30_lens_boost_open "$PA/Gmpf.java" "        if (!StockLight.boost(m)) throw new IllegalStateException(" "        if (false) throw new IllegalStateException("
mut rs30_gmpf_mode_any "$PA/Gmpf.java" "if (pictureMode < PictureHal.PICTURE_MODE_MIN || pictureMode > PictureHal.PICTURE_MODE_MAX) {" "if (false) {"
mut rs30_spec_122 "$PA/GmpfCall.java" '"pantiltElectricMove", "3..8,f:0")' '"pantiltElectricMove", "0..13,f:0")'
mut rs30_spec_103 "$PA/GmpfCall.java" '"getDispColorSpace", "0..3,0..41")' '"getDispColorSpace", "0..3,0..63")'
mut rs30_spec_102 "$PA/GmpfCall.java" '"switchDispColorSpace", "1..4;7")' '"switchDispColorSpace", "0..7")'
mut rs30_row_122 "$A" "pantiltElectricMove	boolean(int, float)	args:3..8,f:0	" "pantiltElectricMove	boolean(int, float)	args:0..8,f:0	"
mut rs30_unban_122_gone "$UB" "LumenProjector	SystemManager	122	pantiltElectricMove	" "#LumenProjector	SystemManager	122	pantiltElectricMove	"
mut rs30_x50_extras "$P/ModelMenu.java" "Sequences.PICTURE_MODES, true, Family.with(FeatureId.SETTINGS_HIGH_ALTITUDE," "Sequences.PICTURE_MODES, true, Family.with(FeatureId.ZOOM_MOVE, FeatureId.SETTINGS_HIGH_ALTITUDE,"
mut rs30_light_boost_read "$PA/Sequences.java" "        if (boost && h.lensDispMode() == Hal.LENS_DISP_BOOST) return Hal.LIGHT_BOOST;
        int v = h.lightLevel();" "        if (h.lensDispMode() == Hal.LENS_DISP_BOOST) return Hal.LIGHT_BOOST;
        int v = h.lightLevel();"
mut rs30_move_watchdog "$P/MoveActivity.java" "if (MOVE.headMoving()) H.postDelayed(WATCHDOG, LensHold.WATCHDOG_MS);" ""
mut rs30_move_up_ignored "$P/MoveActivity.java" "        if (!down) H.post(() -> release(code));" "        if (!down) H.post(() -> { });"
mut rs30_move_focus "$P/MoveActivity.java" "if (!has) H.post(MoveActivity::stopHeadNow);" ""
mut rs30_move_any_model "$P/MoveActivity.java" "|| !ModelMenu.of(App.bootModel()).has(FeatureId.ZOOM_MOVE)" ""
mut rs30_move_exported "apps/LumenProjector/host/activity/AndroidManifest.xml" 'android:name=".MoveActivity"
            android:exported="false"' 'android:name=".MoveActivity"
            android:exported="true"'
mut rs30_key_pro_popup "$P/KeyReceiver.java" "if (up) keyMenu(c, MenuRow.PICTURE_MODE, MenuRequest.PRO_PAGE);" "if (up) keyMenu(c, MenuRow.PICTURE_MODE);"
mut rs30_key_light_row "$P/KeyReceiver.java" "if (up) keyMenu(c, MenuRow.LIGHT);" "if (up) keyMenu(c, MenuRow.PICTURE_MODE);"
mut key_place_unmarked "$P/KeyReceiver.java" "        openMenu(c, asked, MenuRequest.key(section), false);" "        openMenu(c, asked, section, false);"
# x50-iris: the iris calls of Gmpf (GmTvManager 199 / 200): the StockLight gate and the stock values before the transact
mut iris_gmpf_get_unguarded "$PA/Gmpf.java" '        stockGuard(FeatureId.PICTURE_IRIS, "irisLevel");' ''
mut iris_gmpf_set_unguarded "$PA/Gmpf.java" '        stockGuard(FeatureId.PICTURE_IRIS, "irisLevelSet");' ''
mut iris_gmpf_any_level "$PA/Gmpf.java" '        if (!Sequences.isIrisLevel(level)) throw new IllegalArgumentException("iris level " + level);' ''
mut iris_allow_set_dropped devices/g0111/research/allowed_lumenprojector.tsv 'GmTvManager	199	SetIrisLevel' 'GmTvManager	199	SetIrisLevelX'
# quick-3d-x50: the stock 3D (X50ThreeD over ThreeDHal, X50PictureRows, Mt9681Features.set3d, Gmpf, the 3D key)
mut q3d_off_refused "$P/X50ThreeD.java" "if (want == null || want == ThreeDMode.OFF) return null;" "if (want == null) return null;"
mut q3d_picture_mode_dropped "$P/X50ThreeD.java" "if (is(in.pictureMode, PICTURE_MODE_NO_3D) || is(in.gameState, GAME_RUNNING)) return R_GAME;" "if (is(in.gameState, GAME_RUNNING)) return R_GAME;"
mut q3d_game_dropped "$P/X50ThreeD.java" "if (is(in.pictureMode, PICTURE_MODE_NO_3D) || is(in.gameState, GAME_RUNNING)) return R_GAME;" "if (is(in.pictureMode, PICTURE_MODE_NO_3D)) return R_GAME;"
mut q3d_no_video_dropped "$P/X50ThreeD.java" "        if (Boolean.FALSE.equals(in.videoPlaying)) return R_NO_VIDEO;" ""
mut q3d_4k_dropped "$P/X50ThreeD.java" "        if (Boolean.FALSE.equals(in.support4k)) return R_4K;" ""
mut q3d_4k_note "$P/X50ThreeD.java" "if (Boolean.FALSE.equals(in.support4k)) return R_4K;" "if (Boolean.FALSE.equals(in.support4k)) return R_HDR;"
mut q3d_hdr_dropped "$P/X50ThreeD.java" "if (in.hdrType != null && in.hdrType != ThreeDHal.HDR_SDR) return R_HDR;" "if (in.hdrType != null && in.hdrType > 1) return R_HDR;"
mut q3d_high_fps_dropped "$P/X50ThreeD.java" "        if (is(in.userTiming, ThreeDHal.TIMING_HIGH_FPS)) return R_HIGH_FPS;" ""
mut q3d_order_hdr_first "$P/X50ThreeD.java" "        if (Boolean.FALSE.equals(in.videoPlaying)) return R_NO_VIDEO;" "        if (in.hdrType != null && in.hdrType != ThreeDHal.HDR_SDR) return R_HDR;
        if (Boolean.FALSE.equals(in.videoPlaying)) return R_NO_VIDEO;"
mut q3d_hdmi_any_source "$P/X50ThreeD.java" "if (in.source != null && AudioRules.isHdmi(in.source) && in.hdmiFrameRate != null" "if (in.hdmiFrameRate != null"
mut q3d_hdmi_boundary "$P/X50ThreeD.java" "&& in.hdmiFrameRate > ThreeDHal.HDMI_120_CENTI) return R_HDMI_120;" "&& in.hdmiFrameRate >= ThreeDHal.HDMI_120_CENTI) return R_HDMI_120;"
mut q3d_hdmi_read_everywhere "$P/X50ThreeD.java" "if (in.source != null && AudioRules.isHdmi(in.source)) in.hdmiFrameRate = tryRead(h::hdmiFrameRate);" "in.hdmiFrameRate = tryRead(h::hdmiFrameRate);"
mut q3d_notes_swapped "$P/X50ThreeD.java" 'R_HIGH_FPS = "lumen_m_3d_120hz", R_HDMI_120 = "lumen_m_3d_high_fps";' 'R_HIGH_FPS = "lumen_m_3d_high_fps", R_HDMI_120 = "lumen_m_3d_120hz";'
mut q3d_failed_read_refuses "$P/X50ThreeD.java" "if (Boolean.FALSE.equals(in.videoPlaying)) return R_NO_VIDEO;" "if (!Boolean.TRUE.equals(in.videoPlaying)) return R_NO_VIDEO;"
mut q3d_to2d_as_enable "$P/X50ThreeD.java" "return m.to2d ? h.enable3dTo2d(m.format) : h.enable3d(m.format);" "return h.enable3d(m.format);"
mut q3d_rs30_six "$P/ModelMenu.java" "X50ThreeD.FIVE, Family.NONE, GmpfModel.rs30Flagship())," "X50ThreeD.SIX, Family.NONE, GmpfModel.rs30Flagship()),"
mut q3d_any_model "$P/X50ThreeD.java" "if (m.model.equals(b)) return ModelMenu.of(b).threeD;" "return ModelMenu.of(b).threeD;"
mut q3d_untrimmed "$P/X50ThreeD.java" 'String b = bootModel == null ? "" : bootModel.trim();' 'String b = bootModel == null ? "" : bootModel;'
mut q3d_watch_never "$PA/X50PictureRows.java" "        watch.watchIfOn(m);" ""
mut q3d_watch_twice "$P/X50ThreeD.java" "if (now == null || !now.on() || watching) return;" "if (now == null || !now.on()) return;"
mut q3d_watch_off_while_playing "$P/X50ThreeD.java" "again = !ThreeDMode.videoEnded(now, hal.videoPlaying());" "again = false;"
mut q3d_watch_off_unchecked "$P/X50ThreeD.java" "again = !hal.enable3d(ThreeDHal.FORMAT_OFF);" "hal.enable3d(ThreeDHal.FORMAT_OFF);"
mut q3d_watch_no_refresh "$P/X50ThreeD.java" "                    host.menuChanged();
" ""
mut q3d_watch_refresh_while_playing "$P/X50ThreeD.java" "                    host.menuChanged();
                    if (!again) host.later(() -> halThread.execute(() -> ended.accept(read(hal))), READBACK_DELAY_MS);
                }" "                    if (!again) host.later(() -> halThread.execute(() -> ended.accept(read(hal))), READBACK_DELAY_MS);
                }
                host.menuChanged();"
mut q3d_menu_changed_dropped "$P/X50Menu.java" "MAIN.post(() -> { MenuController menu = menu(); if (menu != null) menu.refreshIfShowing(); });" "{ }"
mut q3d_menu_changed_rereads_closed "$P/X50Menu.java" "MAIN.post(() -> { MenuController menu = menu(); if (menu != null) menu.refreshIfShowing(); });" "MAIN.post(() -> { MenuController menu = menu(); if (menu != null) menu.refresh(); });"
mut side_menu_not_core "$P/X50Menu.java" "            return menu != null ? menu : ProjectorMenu.built();" "            return menu;"
mut q3d_watch_once "$P/X50ThreeD.java" "        if (again) lookLater();" ""
mut q3d_watch_interval "$P/X50ThreeD.java" "host.later(() -> halThread.execute(this::look), ThreeDMode.WATCH_MS);" "host.later(() -> halThread.execute(this::look), 1_000);"
mut q3d_read_other_option "$PA/X50PictureRows.java" "if (m != null && options3d().contains(m.token)) b.put(FeatureId.PICTURE_3D, m.token);" "if (m != null) b.put(FeatureId.PICTURE_3D, m.token);"
mut q3d_read_without_feature "$PA/X50PictureRows.java" "boolean threeD() { return features.contains(FeatureId.PICTURE_3D) && env.threeD != null" "boolean threeD() { return env.threeD != null"
mut q3d_token_outside "$PA/X50PictureRows.java" "if (m == null || !options3d().contains(m.token)) throw" "if (m == null) throw"
mut q3d_off_reads_rules "$PA/X50PictureRows.java" "X50ThreeD.refusal(m, m == ThreeDMode.OFF ? null : X50ThreeD.readIn(env.threeD));" "X50ThreeD.refusal(m, X50ThreeD.readIn(env.threeD));"
mut q3d_untitled "$PA/X50PictureRows.java" "Result.refusedWith(Note.titledBy(X50ThreeD.TITLE, no), readNow());" "Result.refused(no, readNow());"
mut q3d_read_at_once "$PA/Mt9681Features.java" "            }), X50ThreeD.READBACK_DELAY_MS);" "            }), 0);"
mut q3d_no_delayed_path "$PA/Mt9681Features.java" "        if (FeatureId.PICTURE_3D == feature) {
            set3d(value, cb);
            return;
        }" ""
mut q3d_not_in_features "$PA/Mt9681Features.java" "        if (!X50ThreeD.options(bootModel).isEmpty()) s.add(FeatureId.PICTURE_3D);" ""
mut q3d_not_read "$PA/Mt9681Features.java" "        picture.readThreeD(b);" ""
mut q3d_gmpf_any_format "$PA/Gmpf.java" "if (format < FORMAT_OFF || format > FORMAT_FRAME_PACKING) {" "if (false) {"
mut q3d_gmpf_any_to2d "$PA/Gmpf.java" "if (format != FORMAT_SBS && format != FORMAT_TB) {" "if (false) {"
mut q3d_gmpf_4k_arg "$PA/Gmpf.java" "call(GmpfCall.IS_3D_FORMAT_SUPPORTED, p -> p.writeByte((byte) 0), Parcel::readBoolean)" "call(GmpfCall.IS_3D_FORMAT_SUPPORTED, p -> p.writeByte((byte) 1), Parcel::readBoolean)"
mut q3d_spec_22 "$PA/GmpfCall.java" '"enable3D", "1..4")' '"enable3D", "0..6")'
mut q3d_spec_23 "$PA/GmpfCall.java" '"enable3DTo2D", "2..3")' '"enable3DTo2D", "1..4")'
mut q3d_allow_22_gone "$A" "DisplayManager	22	enable3D	" "#DisplayManager	22	enable3D	"
mut q3d_allow_26 "$A" "GmTvManager	78	getHdrType	int()	args:-	" "DisplayManager	26	isPlayingHDRVideo	boolean()	args:-	"
mut q3d_key_ignored "$P/PanelReceiver.java" "if (MenuRequest.ours(i.getAction())) {" "if (false) {"
mut q3d_key_no_gate "$P/PanelReceiver.java" "KeyReceiver.openMenu(c, null, place);" "X50Menu.show(c, place);"
mut q3d_video_ended_ignores_video apps/core/lumen-menu/src/org/lumen/menu/ThreeDMode.java "return now != null && now.on() && !videoPlaying;" "return now != null && now.on();"
mut q3d_watch_ms apps/core/lumen-menu/src/org/lumen/menu/ThreeDMode.java "WATCH_MS = 5_000;" "WATCH_MS = 1_000;"
mut q3d_manifest_no_key apps/LumenProjector/host/activity/AndroidManifest.xml '                <action android:name="org.lumen.projector.action.QUICK_3D" />' ''
# rs30-parity-picture: the X50 family's stock picture rows (ProPictureSequences, X50ProPictureRows, Gmpf, the allow list)
PP=$PA/ProPictureSequences.java
PR=$PA/X50ProPictureRows.java
mut pp_x50_no_family "$P/ModelMenu.java" "        this.extras = extras;" "        this.extras = models.length == 0 ? Arrays.copyOfRange(extras, Family.ROWS.length, extras.length) : extras;"
mut pp_x50_balanced "$P/ModelMenu.java" "new String[]{\"standard\", \"movie\", \"d65\"},
            new String[]{\"native\", \"bt2020\", \"p3\", \"bt709\"}, X50ThreeD.SIX, Family.NONE)," "new String[]{\"standard\", \"movie\", \"d65\", \"balanced\"},
            new String[]{\"native\", \"bt2020\", \"p3\", \"bt709\"}, X50ThreeD.SIX, Family.NONE),"
mut pp_rs30_no_balanced "$P/ModelMenu.java" 'new String[]{"standard", "movie", "d65", "balanced"},' 'new String[]{"standard", "movie", "d65"},'
mut pp_ct_always_sent "$PP" '        if (h.lightMode() != mode) h.lightModeSet(mode);' '        h.lightModeSet(mode);'
mut pp_ct_values "$PA/ProPictureSequences.java" "COLOR_TEMP_VALUES = {0, 16, 24, 17, 17, 17};" "COLOR_TEMP_VALUES = {0, 16, 24, 18, 17, 17};"
mut pp_ct_office_x50 "$PP" 'return pictureMode != MODE_OFFICE && pictureMode != MODE_OFFICE_X50;' 'return pictureMode != MODE_OFFICE;'
mut pp_gamma_manual_level "$PP" 'static final int LEVEL_MANUAL_DEFAULT = 4;' 'static final int LEVEL_MANUAL_DEFAULT = 6;'
mut pp_gamma_sdr_st2084 "$PP" 'if (hdrType == HDR_SDR) return Arrays.asList(GAMMA_BT1886, GAMMA_MANUAL);' 'if (hdrType == HDR_SDR) return Arrays.asList(GAMMA_ST2084, GAMMA_MANUAL);'
mut pp_gamma_hlg_gone "$PP" '        if (hdrType == HDR_HLG) return Arrays.asList(GAMMA_HLG, GAMMA_MANUAL);
' ''
mut pp_gamma_any_curve "$PP" '        if (!gammaOptions(h.hdrType()).contains(token)) return null;
' ''
mut pp_gamma_manual_resent "$PP" '        if (!(GAMMA_MANUAL.equals(token) && manual(h.gamma()))) h.gammaSet(gammaLevel(token));' '        h.gammaSet(gammaLevel(token));'
mut pp_gamma_dicom "$PP" 'static boolean manual(int level) { return level >= 0 && level < GAMMA_INDEX_TOKENS.length; }' 'static boolean manual(int level) { return level >= 0 && level < 14; }'
mut pp_gamma_index_mutex "$PP" '        if (!manual(h.gamma())) return null;
' ''
mut pp_noise_order "$PP" 'NOISE_TOKENS = {"off", "low", "medium", "high", "auto"};' 'NOISE_TOKENS = {"off", "low", "medium", "auto", "high"};'
mut pp_ucd_order "$PP" 'LOCAL_CONTRAST_TOKENS = {"off", "low", "medium", "high"};' 'LOCAL_CONTRAST_TOKENS = {"low", "off", "medium", "high"};'
mut pp_noise_no_readback "$PP" '        return at(NOISE_TOKENS, h.noise());' '        return token;'
mut pp_hdr_imax "$PP" 'return hdrType == HDR_HDR10 && pictureMode != MODE_IMAX;' 'return hdrType == HDR_HDR10;'
mut pp_hdr_any_content "$PP" 'return hdrType == HDR_HDR10 && pictureMode != MODE_IMAX;' 'return pictureMode != MODE_IMAX;'
mut pp_elder_performance apps/core/lumen-menu/src/org/lumen/menu/ElderColorRule.java 'return !officeMode(pictureMode) && pictureMode != MODE_PERFORMANCE && pictureMode != MODE_COLOR_ACCURACY;' 'return !officeMode(pictureMode) && pictureMode != MODE_COLOR_ACCURACY;'
mut pp_elder_color_accuracy apps/core/lumen-menu/src/org/lumen/menu/ElderColorRule.java 'return !officeMode(pictureMode) && pictureMode != MODE_PERFORMANCE && pictureMode != MODE_COLOR_ACCURACY;' 'return !officeMode(pictureMode) && pictureMode != MODE_PERFORMANCE;'
mut pp_elder_level_offset apps/core/lumen-menu/src/org/lumen/menu/ElderColorRule.java '            p.elderLevelSet(i - 1);' '            p.elderLevelSet(i);'
mut pp_elder_off_resent apps/core/lumen-menu/src/org/lumen/menu/ElderColorRule.java '            if (on) p.elderToneSet(false);' '            p.elderToneSet(false);'
mut pp_elder_on_resent apps/core/lumen-menu/src/org/lumen/menu/ElderColorRule.java '            if (!on) p.elderToneSet(true);' '            p.elderToneSet(true);'
mut pp_elder_read_level apps/core/lumen-menu/src/org/lumen/menu/ElderColorRule.java '        if (p.elderTone() != ON) return TOKENS[0];
' ''
mut pp_reset_order "$PP" '        boolean basic = h.pictureReset(0, 1);
        return h.pictureReset(0, 2) && basic;' '        boolean basic = h.pictureReset(0, 2);
        return h.pictureReset(0, 1) && basic;'
mut pp_reset_basic_only "$PP" '        return h.pictureReset(0, 2) && basic;' '        return basic;'
mut pp_reset_all_mode "$PP" '        return h.pictureReset(-8, 0);' '        return h.pictureReset(0, 0);'
mut pp_rows_unread "$PA/Mt9681Features.java" '        proRows.readRows(b);
' ''
mut pp_rows_unrun "$PA/Mt9681Features.java" '        if (r == null) r = proRows.run(action);
' ''
mut pp_rows_unwritten "$PA/Mt9681Features.java" 'new X50Rows[]{keystone, picture, proRows, colorRows, eye,' 'new X50Rows[]{keystone, picture, colorRows, eye,'
mut pp_reset_all_unasked "$PA/Mt9681Features.java" 'return FeatureId.PICTURE_RESET_ALL == feature && features.contains(feature)' 'return false && features.contains(feature)'
mut pp_rows_any_model "$PR" 'boolean has(FeatureId f) { return features.contains(f) && env.menu.has(f) && env.pro != null; }' 'boolean has(FeatureId f) { return env.pro != null; }'
mut pp_rows_office "$PR" '                if (!ProPictureSequences.colorTempAllowed(mode)) return Result.refused(R_NOT_OFFICE, readNow());
' ''
mut pp_rows_hdr10 "$PR" '                if (!ProPictureSequences.hdrMappingAllowed(type, hal.pictureMode())) return Result.refused(R_HDR10, readNow());
' ''
mut pp_rows_gamma_note "$PR" 'if (back == null) return Result.refused(R_GAMMA_MANUAL, readNow());' 'if (back == null) return Result.refused(R_UNAVAILABLE, readNow());'
mut pp_rows_ct_model "$PR" '                if (!env.menu.colorTemp(value)) throw new IllegalArgumentException("colour temperature " + value);
' ''
mut pp_rows_gamma_options "$PR" '            read(b, x -> x.options(FeatureId.PICTURE_GAMMA, ProPictureSequences.gammaOptions(p.hdrType())));
' ''
mut pp_hdr_rows_shown "$PP" '        return hdrType <= HDR_SDR;' '        return true;'
mut pp_rows_hdr_unhidden "$PR" '                    if (!PictureHolds.hdr10Shown(t)) x.hide(FeatureId.PICTURE_LOCAL_CONTRAST);   // the user'"'"'s option
' ''
mut pp_rows_hdr_written "$PR" '                if (!ProPictureSequences.sdrRowsShown(t) && !PictureHolds.hdr10Shown(t)) return Result.refused(R_UNAVAILABLE, readNow());
                boolean done' '                boolean done'
mut pp_rows_elder_mode "$PR" '                if (!ProPictureSequences.elderAllowed(mode)) {' '                if (false) {'
mut pp_host_drops_options "$PA/Mt9681Features.java" '        return s.with(b.build());' '        MenuState.Builder c = MenuState.builder();
        org.lumen.menu.utils.MenuValues.copyValues(s, c);
        return c.build().with(b.build());'
mut pp_gmpf_ct_guard "$PA/Gmpf.java" '        extraGuard(FeatureId.PICTURE_COLOR_TEMP, "lightModeSet");
' ''
mut pp_gmpf_ct_range "$PA/Gmpf.java" '        if (PictureSequences.token(ProPictureSequences.COLOR_TEMP_TOKENS, ProPictureSequences.COLOR_TEMP_VALUES, mode) == null) {' '        if (mode < 0) {'
mut pp_gmpf_window "$PA/Gmpf.java" '    private static final int W = ProPictureHal.WINDOW;' '    private static final int W = 1;'
mut pp_gmpf_elder_range "$PA/Gmpf.java" 'level > ElderColorRule.MAX_LEVEL) throw' 'level > ElderColorRule.MAX_LEVEL + 1) throw'
mut pp_spec_4 "$PA/GmpfCall.java" '"setDlpLumensMode", "0;16..17;24")' '"setDlpLumensMode", "0..24")'
mut pp_spec_115 "$PA/GmpfCall.java" '"setTvGammaLevel", "0,0..8;0,10..12")' '"setTvGammaLevel", "0,0..17")'
mut pp_spec_164 "$PA/GmpfCall.java" '"ResetPictureToDefault", "0,0,1..2;0,-8,0;' '"ResetPictureToDefault", "0,-8..2,0..2;0,-8,0;'
mut pp_spec_182 "$PA/GmpfCall.java" '"setElderColorLevel", "0..2")' '"setElderColorLevel", "0..3")'
mut pp_row_29 "$A" "set3DNR	boolean(int, int)	args:0,0..4	" "set3DNR	boolean(int, int)	args:0,0..5	"
mut pp_row_4_gone "$A" "DisplayManager	4	setDlpLumensMode	" "#DisplayManager	4	setDlpLumensMode	"
# rs30-parity-system: the stock sound page rows of the X50 family (strong effect, volume balance, key sounds)
mut snd_dts_off_dropped "$PA/SoundSequences.java" "        s.dtsEffectsOff();
" ""
mut snd_same_choice_resent "$PA/SoundSequences.java" "        if (process(s) == type) return true;
" ""
mut snd_no_read_back "$PA/SoundSequences.java" "        wait.run();
        return process(s) == type;" "        wait.run();
        return true;"
mut snd_no_wait "$PA/SoundSequences.java" "        wait.run();
" ""
mut snd_any_choice "$PA/SoundSequences.java" "return type == SoundHal.PROCESS_HARMAN || type == SoundHal.PROCESS_DTS_VX;" "return type >= 0;"
mut snd_fusion_dts_ignored "$PA/SoundSequences.java" "return s.dtsEffects() ? SoundHal.PROCESS_DTS : s.soundProcess();" "return s.soundProcess();"
mut snd_token_default "$PA/X50MenuTokens.java" "        return ENHANCEMENT_TOKENS[0];
    }" "        return \"\";
    }"
mut snd_token_dts_marked "$PA/X50MenuTokens.java" "if (type == SoundHal.PROCESS_DTS || type == STOCK_PROCESS_DOLBY" "if (type == STOCK_PROCESS_DOLBY"
mut snd_types_swapped "$PA/X50MenuTokens.java" "{SoundHal.PROCESS_HARMAN, SoundHal.PROCESS_DTS_VX}" "{SoundHal.PROCESS_DTS_VX, SoundHal.PROCESS_HARMAN}"
mut snd_leveling_no_read_back "$PA/X50SoundRows.java" "return check(sound.volumeBalance() == on);" "return check(true);"
mut snd_leveling_inverted "$PA/X50SoundRows.java" "                sound.volumeBalanceSet(on);
" "                sound.volumeBalanceSet(!on);
"
mut snd_no_client_sends "$PA/X50SoundRows.java" "                if (sound == null) return Result.refused(R_UNAVAILABLE, readNow());
                boolean on" "                boolean on"
mut snd_read_dropped "$PA/Mt9681Features.java" "        sound.readEffects(b);
" ""
mut snd_dts_true "$PA/Gmpf.java" "p -> p.writeBoolean(false), Parcel::readBoolean);
    }

    @Override public int soundProcess()" "p -> p.writeBoolean(true), Parcel::readBoolean);
    }

    @Override public int soundProcess()"
mut snd_gmpf_guard "$PA/Gmpf.java" "        if (!SoundSequences.isChoice(type)) throw new IllegalArgumentException(\"setSoundProcessType \" + type + \" is not a strong effect choice\");
" ""
mut snd_args_wide "$PA/GmpfCall.java" "\"setSoundProcessType\", \"2;5\"" "\"setSoundProcessType\", \"0..7\""
mut snd_allow_row_dropped "devices/g0111/research/allowed_lumenprojector.tsv" "GmAudioManager	24	setVolumeBalanceEnable" "#GmAudioManager	24	setVolumeBalanceEnable"
mut snd_profile_options "devices/_menu/base.menu.json" "\"sound.enhancement\": {\"options\": [\"harman\", \"dts_vx\"]}" "\"sound.enhancement\": {\"options\": [\"dts_vx\", \"harman\"]}"
mut snd_hdmi_adapter_offers "$PA/Mt9681Features.java" "FeatureId.LAMP_OFF,
" "FeatureId.LAMP_OFF, FeatureId.SETTINGS_HDMI,
"
mut snd_hdmi_adapter_opens "$PA/Mt9681Features.java" "FeatureId.SETTINGS_SLEEP_TIMER,
            FeatureId.SETTINGS_CEC," "FeatureId.SETTINGS_SLEEP_TIMER,
            FeatureId.SETTINGS_HDMI, FeatureId.SETTINGS_CEC,"
# rs30-parity-system2: colour vision, the system temperature, the sleep timer's stock warnings (SystemRowsTest)
mut sys2_temp_not_read "$PA/Mt9681Features.java" "        readTemperature(b);
" ""
# the row text is the shared lumen-menu TemperatureText since stock-gaps-2 (3736992f)
mut sys2_temp_signed apps/core/lumen-menu/src/org/lumen/menu/TemperatureText.java "return (vendorByte & 0xFF) + \" \\u00B0C\";" "return vendorByte + \" \\u00B0C\";"
mut alt_no_readback "$PA/X50SystemRows.java" "return check(hal.highAltitude() == want);" "return check(true);"
mut alt_inverted "$PA/X50SystemRows.java" "hal.highAltitudeSet(want);" "hal.highAltitudeSet(!want);"
mut alt_not_read "$PA/Mt9681Features.java" "        system.readRows(b);
" ""
mut alt_not_written "$PA/Mt9681Features.java" "projection, power,
                system, serial," "projection, power,
                serial,"
mut alt_on_rs30 "$P/ModelMenu.java" "Family.with(FeatureId.ZOOM_MOVE)," "Family.with(FeatureId.ZOOM_MOVE, FeatureId.SETTINGS_HIGH_ALTITUDE),"
mut alt_unguarded "$PA/Gmpf.java" "        extraGuard(FeatureId.SETTINGS_HIGH_ALTITUDE, \"highAltitudeSet\");
" ""
mut alt_allow_row "devices/g0111/research/allowed_lumenprojector.tsv" "SystemManager	226	setHighAltitudeMode" "#SystemManager	226	setHighAltitudeMode"
mut sys2_temp_iface "$PA/GmpfCall.java" "GET_SYSTEM_TEMPERATURE(GmpfIface.TEMPERATURE," "GET_SYSTEM_TEMPERATURE(GmpfIface.SYSTEM,"
mut sys2_laser_other_sensor "$PA/Gmpf.java" "RED_LASER_SENSOR = 5;" "RED_LASER_SENSOR = 1;"
mut sys2_dmd_other_sensor "$PA/Gmpf.java" "DMD_SENSOR = 2;" "DMD_SENSOR = 3;"
mut sys2_dmd_any_sensor "$PA/GmpfCall.java" "\"getTemperatureFromSensor\", \"2|5\")" "\"getTemperatureFromSensor\", \"0..12\")"
mut sys2_dmd_allow_row "devices/g0111/research/allowed_lumenprojector.tsv" "getTemperatureFromSensor	byte(byte)	args:2|5" "getTemperatureFromSensor	byte(byte)	args:5"
mut sys2_temp_args "$PA/GmpfCall.java" "\"getSystemTemperature\", \"-\")" "\"getSystemTemperature\", \"0..1\")"
mut sys2_temp_allow_row "devices/g0111/research/allowed_lumenprojector.tsv" "TemperatureManager	6	getSystemTemperature" "#TemperatureManager	6	getSystemTemperature"
mut sys2_temp_not_offered "$PA/Mt9681Features.java" "            FeatureId.SETTINGS_TEMPERATURE, FeatureId.SETTINGS_CEC, FeatureId.KEYSTONE_ROTATION," "            FeatureId.SETTINGS_CEC, FeatureId.KEYSTONE_ROTATION,"
mut sys2_vision_profile "devices/_menu/base.menu.json" "[\"off\", \"gray\", \"red_green\", \"green_red\", \"blue_yellow\"]" "[\"off\", \"gray\", \"green_red\", \"red_green\", \"blue_yellow\"]"
mut sys2_warn_offset "$P/Menu.java" "SLEEP_WARN_BEFORE_MS = 300_000;" "SLEEP_WARN_BEFORE_MS = 60_000;"
mut sys2_count_offset "$P/Menu.java" "SLEEP_COUNTDOWN_MS = 10_000;" "SLEEP_COUNTDOWN_MS = 5_000;"
mut sys2_notice_ms "$P/Menu.java" "SLEEP_NOTICE_MS = 10_000;" "SLEEP_NOTICE_MS = 30_000;"
mut sys2_notice_past "$P/Menu.java" "return at > 0 && t > now ? t : -1;" "return at > 0 ? t : -1;"
mut sys2_seconds_floor "$P/Menu.java" "(at - now + 999) / 1000;" "(at - now) / 1000;"
mut sys2_warn_not_cancelled "$PC/power/SleepAlarm.java" "        am.cancel(pending(c, ACTION_WARN));
" ""
mut sys2_count_not_cancelled "$PC/power/SleepAlarm.java" "        am.cancel(pending(c, ACTION_COUNTDOWN));
" ""
mut sys2_warn_not_set "$PC/power/SleepAlarm.java" "        if (warn > 0) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, warn, pending(c, ACTION_WARN));
" ""
mut sys2_count_on_warn "$PC/power/SleepAlarm.java" "count, pending(c, ACTION_COUNTDOWN));" "count, pending(c, ACTION_WARN));"
mut sys2_warn_when_off "$PC/power/SleepAlarm.java" "if (host.mayPress(at, pm != null && pm.isInteractive())) {" "if (true) {"
mut sys2_ok_ignored "$P/SleepNotice.java" "if (ok) SleepAlarm.stopFromNotice(app);" "if (!ok) SleepAlarm.stopFromNotice(app);"
mut sys2_two_buttons "$P/SleepNotice.java" "app.getString(R.string.sleep_timer_stop), null, ok -> {" "app.getString(R.string.sleep_timer_stop), app.getString(R.string.sleep_timer_stop), ok -> {"
mut sys2_minutes_long "$P/SleepNotice.java" "R.string.sleep_warn_minutes), 0, Menu.SLEEP_NOTICE_MS)" "R.string.sleep_warn_minutes), 0, Menu.SLEEP_COUNTDOWN_MS * 3)"
mut sys2_stop_silent "$P/TimerHost.java" "        X50Menu.host(c).note(c.getString(R.string.sleep_timer_stopped));
" ""
# step 4: the seams of the shared sleep timer (core power/SleepAlarm over the family's SleepHost, TimerHost here)
mut sleep_host_any_image "$P/TimerHost.java" "        return App.isX50();" "        return true;"
mut sleep_host_warn_is_countdown "$P/TimerHost.java" "return Menu.sleepNoticeAt(at, Menu.SLEEP_WARN_BEFORE_MS, now);" "return Menu.sleepNoticeAt(at, Menu.SLEEP_COUNTDOWN_MS, now);"
mut sleep_host_count_is_warn "$P/TimerHost.java" "return Menu.sleepNoticeAt(at, Menu.SLEEP_COUNTDOWN_MS, now);" "return Menu.sleepNoticeAt(at, Menu.SLEEP_WARN_BEFORE_MS, now);"
mut sleep_host_notices_swapped "$P/TimerHost.java" "minutes ? SleepNotice.minutes(c) : SleepNotice.countdown(c, at)" "minutes ? SleepNotice.countdown(c, at) : SleepNotice.minutes(c)"
mut sleep_host_no_press "$P/TimerHost.java" "        Standby.press(why, r);" "        if (r != null) r.finish();"
mut sleep_host_rule_off "$P/TimerHost.java" "        return Menu.sleepMayPress(at, interactive);" "        return at > 0;"
mut sleep_core_no_active "$PC/power/SleepAlarm.java" "        if (!host.active()) return;" ""
mut sleep_core_stop_silent "$PC/power/SleepAlarm.java" "        Family.sleepHost().stopped(c);" ""
mut sleep_core_notice_kind "$PC/power/SleepAlarm.java" "host.notice(c, ACTION_WARN.equals(action), at);" "host.notice(c, ACTION_COUNTDOWN.equals(action), at);"
mut sleep_family_no_host "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/Family.java" "        return new org.lumen.x50.projector.TimerHost();" "        return null;"
mut sleep_receiver_host_name "apps/LumenProjector/host/activity/AndroidManifest.xml" "android:name=\"org.lumen.projector.power.SleepAlarm\"" "android:name=\".SleepAlarm\""
mut sys2_string_drift "apps/LumenProjector/host/activity/res/values/strings_sleep.xml" "<string name=\"sleep_timer_stopped\">@string/lumen_sleep_timer_off</string>" "<string name=\"sleep_timer_stopped\">@string/lumen_position</string>"
mut sys2_seconds_number "apps/LumenProjector/host/activity/res/values-de/strings_sleep.xml" "Ausschalten in %1\$d s" "Ausschalten in Kürze"
# rs30-parity-projection: the corner / rotation window session, the stock game check, the rotation dial, the lens
# memory list, the new ArgSpec words, the Gmpf guards and the adapter's refusal (GeometryTest, ProjectorTest)
mut proj_session_no_pause "$P/GeometrySession.java" "            h.moveAkTriggerSet(false);" "            // no pause"
mut proj_session_key_every "$P/GeometrySession.java" "        if (!open || keyed) return;" "        if (!open) return;"
mut proj_session_kst_order "$P/GeometrySession.java" "new Call[]{prepare, resume, screen} :" "new Call[]{screen, resume, prepare} :"
mut proj_session_rot_order "$P/GeometrySession.java" ": new Call[]{screen, resume, prepare};" ": new Call[]{prepare, resume, screen};"
mut proj_session_stop_at_failure "$P/GeometrySession.java" "        for (Call c : order) if (c != null) first = step(first, c);" "        for (Call c : order) if (c != null && first == null) first = step(first, c);"
mut proj_session_no_type0 "$P/GeometrySession.java" "h.kstPrepare(true, GeometryHal.PREPARE_KEYSTONE);" "h.kstPrepare(true, 2);"
mut proj_game_picture "$P/GeometrySession.java" "        if (pictureMode.get() == GeometryHal.PICTURE_GAME) return true;" "        if (pictureMode.get() == GeometryHal.PICTURE_GAME) return false;"
mut proj_game_state "$P/GeometrySession.java" "p.length > 0 && p[0] == 0;" "p.length > 0 && p[0] == 1;"
mut proj_game_speed "$P/GeometrySession.java" "        if (!HdmiSequences.topSpeed(option)) return false;" "        if (option < 0) return false;"
mut proj_game_set "$PA/Mt9681Features.java" "FeatureId.ZOOM_MOVE, FeatureId.KEYSTONE_ROTATION));" "FeatureId.ZOOM_MOVE));"
mut proj_game_blocked "$PA/Mt9681Features.java" "if (gameFast && GAME_FAST_REFUSED.contains(feature))" "if (false && GAME_FAST_REFUSED.contains(feature))"
mut proj_game_not_read "$PA/Mt9681Features.java" "        gameFast = gameFastNow();" ""
mut proj_game_ak_live "$PA/Mt9681Features.java" "        if (GAME_FAST_REFUSED.contains(action) && gameFastNow()) return Result.refused(gameFastText(action), null);" ""
mut proj_game_text_keystone "$PA/Mt9681Features.java" "case KEYSTONE_MANUAL: return \"game_fast_keystone\";" "case KEYSTONE_MANUAL: return \"game_fast_zoom\";"
mut proj_game_text_shift "$PA/Mt9681Features.java" "case ZOOM: case ZOOM_MOVE: return \"game_fast_zoom\";" "case ZOOM: return \"game_fast_zoom\";"
mut proj_game_text_rotation "$PA/Mt9681Features.java" "case KEYSTONE_ROTATION: return \"game_fast_rotation\";" "case KEYSTONE_ROTATION: return \"game_fast_zoom\";"
mut proj_game_text_corner "$P/CornerActivity.java" "R.string.game_fast_keystone" "R.string.game_fast_zoom"
mut proj_game_corner "$P/CornerActivity.java" "if (GeometrySession.gameFast(gmpf)) {" "if (false) {"
mut proj_game_rotate "$P/RotateActivity.java" "if (GeometrySession.gameFast(HAL)) {" "if (false) {"
mut proj_rot_left_dir "$P/ScreenRotation.java" "h.rotate(GeometryHal.ROTATE_COUNTER, GeometryHal.ROTATE_STEP)" "h.rotate(GeometryHal.ROTATE_CLOCKWISE, GeometryHal.ROTATE_STEP)"
mut proj_rot_right_dir "$P/ScreenRotation.java" "h.rotate(GeometryHal.ROTATE_CLOCKWISE, GeometryHal.ROTATE_STEP)" "h.rotate(GeometryHal.ROTATE_COUNTER, GeometryHal.ROTATE_STEP)"
mut proj_rot_left_limit "$P/ScreenRotation.java" "        if (at <= 0) return Step.LIMIT;" "        if (at < 0) return Step.LIMIT;"
mut proj_rot_right_limit "$P/ScreenRotation.java" "        if (at >= total) return Step.LIMIT;" "        if (at > total) return Step.LIMIT;"
mut proj_rot_reset_dir "$P/ScreenRotation.java" "session > 0 ? GeometryHal.ROTATE_COUNTER : GeometryHal.ROTATE_CLOCKWISE" "session > 0 ? GeometryHal.ROTATE_CLOCKWISE : GeometryHal.ROTATE_COUNTER"
mut proj_rot_reset_no_read "$P/ScreenRotation.java" "        read();
        return ok;" "        return ok;"
mut proj_rot_refused_moves "$P/ScreenRotation.java" "        if (!h.rotate(GeometryHal.ROTATE_COUNTER, GeometryHal.ROTATE_STEP)) return Step.REFUSED;" "        h.rotate(GeometryHal.ROTATE_COUNTER, GeometryHal.ROTATE_STEP);"
mut proj_rot_wide "$P/ScreenRotation.java" "hi - lo > GeometryHal.ROTATE_MAX) return false;" "hi - lo > 2 * GeometryHal.ROTATE_MAX) return false;"
mut proj_rot_round "$P/ScreenRotation.java" "/ GeometryHal.ROTATE_STEP + 0.5f);" "/ GeometryHal.ROTATE_STEP);"
mut proj_lens_newid "$PA/LensMemory.java" "        return max + 1;" "        return max;"
mut proj_lens_taken "$PA/LensMemory.java" "        if (taken(now, n, -1)) return Save.TAKEN_NAME;" ""
mut proj_lens_rename_option "$PA/LensMemory.java" "json(e.id, n, RENAME_ONLY)" "json(e.id, n, UPDATE_ALL)"
mut proj_lens_update_option "$PA/LensMemory.java" "json(e.id, e.name, UPDATE_ALL)" "json(e.id, e.name, RENAME_ONLY)"
mut proj_lens_escape "$PA/LensMemory.java" "if (c == '\"' || c == '\\\\') b.append('\\\\').append(c);" "if (false) b.append('\\\\').append(c);"
mut proj_lens_empty "$PA/LensMemory.java" "        if (n.isEmpty()) return Save.EMPTY_NAME;
        List<Entry> now = list();" "        List<Entry> now = list();"
mut proj_lens_current "$PA/LensMemory.java" "return Boolean.TRUE.equals(m.get(\"isAtPosition\")) ? idOf" "return true ? idOf"
mut proj_lens_full "$PA/LensMemory.java" " || newId(list) > LensMemoryHal.ID_MAX" ""
mut proj_lens_full_unchecked "$PA/LensMemory.java" "        if (full(now)) return Save.FULL;
" ""
# the lens memory's own restore without autofocus (LensSnapshot, the option per position) and the
# shift page's fine steps (LensHold.nudge / settle, LensActivity); GeometryTest.LensRecall kills them
mut ux2_recall_always_stock "$PA/LensMemory.java" "lens != null && noAutofocus(id) ? LensSnapshot.decode" "false ? LensSnapshot.decode"
mut ux2_recall_always_own "$PA/LensMemory.java" "lens != null && noAutofocus(id) ? LensSnapshot.decode" "lens != null ? LensSnapshot.decode"
mut ux2_recall_unguarded "$PA/LensMemory.java" "        if (!MOVING.compareAndSet(false, true)) return Recall.BUSY;
        try {
            LensSnapshot own" "        MOVING.set(true);
        try {
            LensSnapshot own"
mut ux2_option_unkept "$PA/LensMemory.java" "        if (on && !kept(id)) return Option.NOT_KEPT;" ""
mut ux2_option_off_kept "$PA/LensMemory.java" "store.put(NO_AF + id, on ? \"1\" : null);" "store.put(NO_AF + id, \"1\");"
mut ux2_keep_none "$PA/LensMemory.java" "        store.put(SNAP + id, s == null ? null : s.encode());" ""
mut ux2_snap_h_as_v "$PD/lens/LensSnapshot.java" "if (moveH) ok &= h.shiftAim(Axis.H, hallH);" "if (moveH) ok &= h.shiftAim(Axis.H, hallV);"
mut ux2_snap_no_v "$PD/lens/LensSnapshot.java" "            if (moveV) ok &= h.shiftAim(Axis.V, hallV);" ""
mut ux2_snap_no_wait "$PD/lens/LensSnapshot.java" "if (now != null && Math.abs(now[0] - hallH) <= HALL_NEAR && Math.abs(now[1] - hallV) <= HALL_NEAR) break;" "if (true) break;"
mut ux2_snap_wait_refused "$PD/lens/LensSnapshot.java" "            while (ok) {                                             // a refused aim" "            while (true) {                                             // a refused aim"
mut ux2_snap_no_iris "$PD/lens/LensSnapshot.java" "if (h.irisLevel() != iris) h.irisLevelSet(iris);" "h.irisLevel();"
mut ux2_snap_no_light "$PD/lens/LensSnapshot.java" "if (h.lightLevel() != light) h.lightLevelSet(light);" "h.lightLevel();"
mut ux2_snap_no_corners "$PD/lens/LensSnapshot.java" "        if (corners != null) ok &= corners(h);" ""
mut ux2_snap_no_finish "$PD/lens/LensSnapshot.java" "                h.zoomFinish();" ""
mut ux2_snap_no_optical "$PD/lens/LensSnapshot.java" "            ok &= walk(h, clock, OPTICAL, optical);" ""
mut ux2_snap_no_digital "$PD/lens/LensSnapshot.java" "            if (!down && digital != NONE) ok &= walk(h, clock, DIGITAL, digital);" ""
# the zoom walks one step per call (a user report), along the stock dial, again after the shift
mut lens_walk_jump "$PD/lens/LensSnapshot.java" "            int next = at + Integer.signum(target - at);" "            int next = target;"
mut lens_walk_no_readback "$PD/lens/LensSnapshot.java" "            while ((at = at(h, axis)) != next) {" "            while ((at = at(h, axis)) != next && false) {"
mut lens_walk_no_timeout "$PD/lens/LensSnapshot.java" "                if (clock.now() >= end) return false;" "                if (clock.now() >= end + WAIT_MS) return false;"
mut lens_walk_waits_refused "$PD/lens/LensSnapshot.java" "            if (r < 0) return false;                                 // refused" "            if (r < -1) return false;                                 // refused"
mut lens_walk_down_digital_last "$PD/lens/LensSnapshot.java" "            if (down && digital != NONE) ok &= walk(h, clock, DIGITAL, digital);" ""
mut lens_walk_up_limit_after "$PD/lens/LensSnapshot.java" "            if (!down) ok &= walk(h, clock, LIMIT, lim);" ""
mut lens_walk_down_no_limit "$PD/lens/LensSnapshot.java" "            if (down) ok &= walk(h, clock, LIMIT, lim);" ""
mut lens_zoom_no_retry "$PD/lens/LensSnapshot.java" "        if (!zoomed) zoomed = zoom(h, clock);" ""
mut lens_zoom_fail_ignored "$PD/lens/LensSnapshot.java" "        ok &= zoomed;" ""
mut ux2_snap_hall_limits "$PD/lens/LensSnapshot.java" "        if (h < HALL_MIN || h > HALL_MAX || v < HALL_MIN || v > HALL_MAX) return null;" ""
mut ux2_fine_unoriented "$P/LensHold.java" "h.shiftSteps(direction(k, put) + Hal.SHIFT_STEPS_OFFSET" "h.shiftSteps(direction(k, 0) + Hal.SHIFT_STEPS_OFFSET"
mut ux2_fine_past_end "$P/LensHold.java" "        if (spent(k, ShiftRange.of(h.shiftPosition(0), h.shiftPosition(1), put))) return false;" ""
mut ux2_fine_no_stop_first "$P/LensHold.java" "        if (moving >= 0) stop();
        nudged = true;" "        nudged = true;"
mut ux2_fine_never_settles "$P/LensHold.java" "        if (!nudged) return false;" "        if (true) return false;"
mut ux2_fine_settles_twice "$P/LensHold.java" "        if (!nudged) return false;
        nudged = false;" "        if (!nudged) return false;"
mut ux2_fine_mark_after "$P/LensHold.java" "        nudged = true;                                               // before the call: one failing half way still settles
        h.shiftSteps(direction(k, put) + Hal.SHIFT_STEPS_OFFSET, Hal.SHIFT_FINE_STEPS);" "        h.shiftSteps(direction(k, put) + Hal.SHIFT_STEPS_OFFSET, Hal.SHIFT_FINE_STEPS);
        nudged = true;"
mut ux2_fine_hide_unsettled "$P/LensHold.java" "            settle();" ""
mut ux2_act_no_gap "$P/LensActivity.java" "if (now - lastFineKey < LensHold.FINE_GAP_MS) return true;" ""
mut ux2_act_no_toggle "$P/LensActivity.java" "                fine = !fine;" ""
mut ux2_gmpf_aim_unbounded "$PA/Gmpf.java" " || hall < Hal.HALL_MIN || hall > Hal.HALL_MAX" ""
mut ux2_argspec_below_zero_by_bits vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/ArgSpec.java "            if (lo < 0) {" "            if (false) {"
# the v1.3.38 vendor texts (ids and count as JSON strings, isAtPosition a raw byte), its six slots,
# no quote or backslash in a stored name (v1.2.64 lists it unescaped)
mut proj_lens_string_id "$PA/LensMemory.java" '        if (!(o instanceof String) || !((String) o).matches("-?[0-9]{1,9}")) return -1;' '        if (true) return -1;'
mut proj_lens_string_id_one_digit "$PA/LensMemory.java" '"-?[0-9]{1,9}"' '"-?[0-9]{2,9}"'
mut proj_lens_status_byte_on "$PA/LensMemory.java" '.replace("\u0001", "true")' ''
mut proj_lens_status_byte_off "$PA/LensMemory.java" '.replace("\u0000", "false")' '.replace("\u0000", "true")'
mut proj_lens_slots_none "$PA/LensMemory.java" "list.size() >= LensMemoryHal.SLOTS || " ""
mut proj_lens_slots_seven "$PA/LensMemory.java" "list.size() >= LensMemoryHal.SLOTS" "list.size() > LensMemoryHal.SLOTS"
mut proj_lens_slots_value "$PA/LensMemoryHal.java" "    int SLOTS = 6;" "    int SLOTS = 7;"
mut proj_lens_clean_quote "$PA/LensMemory.java" " && c != '\"' && c != '\\\\'" ""
mut proj_lens_clean_backslash "$PA/LensMemory.java" " && c != '\\\\'" ""
# the move to a stored position without the page (LensMemory.recall, Mt9681Features as LensPositions,
# X50Menu.AndroidSide.lensBusy, lumen-menu MenuRemote)
mut lens_recall_no_gate "$PA/LensMemory.java" "        if (!MOVING.compareAndSet(false, true)) return Recall.BUSY;" ""
mut lens_recall_gate_stuck "$PA/LensMemory.java" "            MOVING.set(false);" ""
mut lens_recall_no_refused "$PA/LensMemory.java" "? Recall.DONE : Recall.REFUSED;" "? Recall.DONE : Recall.DONE;"
mut lens_apply_any "$PA/LensMemory.java" "        return recall(e.id) == Recall.DONE;" "        return recall(e.id) != Recall.REFUSED;"
mut lens_moving_never "$PA/LensMemory.java" "        return MOVING.get();" "        return false;"
mut lens_row_any "$PA/Mt9681Features.java" "        this.lens = features.contains(FeatureId.ZOOM_MEMORY) && hal instanceof LensMemoryHal" "        this.lens = hal instanceof LensMemoryHal"
mut lens_list_no_moving "$PA/Mt9681Features.java" "lens.current(), LensMemory.moving())" "lens.current(), false)"
mut lens_busy_ignored "$PA/Mt9681Features.java" "        return lens == null ? null : host.lensBusy();" "        return null;"
mut lens_busy_no_row "$PA/Mt9681Features.java" "        return lens == null ? null : host.lensBusy();" "        return host.lensBusy();"
mut lens_busy_moving_done "$PA/Mt9681Features.java" "                case BUSY: return Result.refused(LensPositions.MOVING, null);" "                case BUSY: return Result.done(null);"
mut lens_vendor_no_done "$PA/Mt9681Features.java" "                default: return Result.failed(null);
            }" "                default: return Result.done(null);
            }"
mut lens_side_no_tools "$P/X50Menu.java" "org.lumen.menu.KeyTools.front() != null || " ""
mut lens_side_no_owed "$P/X50Menu.java" " || GeometryOwed.any() || Focuser.isMoving();" " || Focuser.isMoving();"
mut lens_remote_no_row "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuRemote.java" " && has(FeatureId.ZOOM_MEMORY)" ""
mut lens_remote_silent_main "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuRemote.java" 'return why == null ? "not_ready" : why.isEmpty()' 'return why == null ? null : why.isEmpty()'
mut proj_lens_guard "$PA/Gmpf.java" '        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensCreate");' ""
mut proj_lens_rs30 "$PA/X50FirmwareRows.java" "                return GmpfFirmware.LENS_MEMORY;" "                return null;"
mut proj_gmpf_type0_off "$PA/Gmpf.java" " && type != GeometryHal.PREPARE_KEYSTONE) {" ") {"
mut proj_gmpf_angle "$PA/Gmpf.java" " || steps != Math.round(steps)) {" ") {"
mut proj_gmpf_parcel "$PA/Gmpf.java" "if (size < 20) throw" "if (size < 4) throw"
mut proj_args_kst "$PA/GmpfCall.java" "\"setKstPrepare\", \"0..1,0..2\"" "\"setKstPrepare\", \"0..1,1..2\""
mut proj_args_rot "$PA/GmpfCall.java" "\"setScreenRotation\", \"5..6,f:0.5..90\"" "\"setScreenRotation\", \"5..6,f:0.5..180\""
mut proj_args_lens "$PA/GmpfCall.java" "\"executeNimbleOpticalPos\", \"1..999\"" "\"executeNimbleOpticalPos\", \"0..999\""
mut proj_unban_row "devices/g0111/research/unbanned_lumenprojector.tsv" "LumenProjector	ProjectorFocusManager	110	deleteNimbleOpticalPos	args:1..999	" "LumenProjector	ProjectorFocusManager	110	deleteNimbleOpticalPos	args:1..99	"
mut proj_argspec_neg "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/ArgSpec.java" "return a >= 0 && b >= 0 && a <= b ? new long[] {a, b} : null;" "return a <= b ? new long[] {a, b} : null;"
mut proj_argspec_strlen "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/ArgSpec.java" "if (chars < 0 || chars > r[1]) return false;" "if (chars < 0) return false;"
mut proj_argspec_left "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/ArgSpec.java" "        return at == words.length;" "        return true;"
mut proj_argspec_pad "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/ArgSpec.java" "return ((chars + 1) * 2 + 3) / 4;" "return (chars * 2 + 3) / 4;"
mut proj_rot_text "apps/LumenProjector/host/activity/res/values/strings_projection.xml" "<string name=\"rot_limit\">@string/lumen_this_is_the_largest_angle</string>" "<string name=\"rot_limit\">@string/lumen_position</string>"
# x50-parity-gaps: the stock picture settings page rule (shared PictureSettingsRule, pageRule), the HDMI aspect ratio,
# the family rows on the X50 (gamut list and Boost rule, AI contrast under HDR, the super resolution read)
mut pg_game_never "$PA/HdmiSequences.java" 'return prop != null && prop.length > 0 && prop[0] == PictureSettingsRule.GAME_STATE_ON;' 'return false;'
mut pg_game_value "$PA/HdmiSequences.java" 'prop[0] == PictureSettingsRule.GAME_STATE_ON;' 'prop[0] == 1;'
mut pg_layout_basic "$PR" 'PICTURE_PAGES = PictureSettingsRule.ONE_PAGE;' 'PICTURE_PAGES = PictureSettingsRule.BASIC_AND_PRO;'
mut pg_rule_no_game "$PR" '() -> HdmiSequences.gameOn(hdmi.gameProp()),' '() -> null,'
mut pg_rule_no_mode "$PR" '                hal::pictureMode, () ->' '                () -> null, () ->'
mut pg_rule_dolby_unread "$PR" '() -> env.pro == null ? null : env.pro.hdrType());' '() -> null);'
mut pg_rule_note_dropped "$PR" 'return why == null ? null : Result.refused(why, readNow());' 'return null;'
mut pg_set_unchecked "$PA/Mt9681Features.java" '        Result page = proRows.pageRule(feature);
        if (page != null) return page;
' ''
mut pg_run_unchecked "$PA/Mt9681Features.java" 'Result r = features.contains(action) ? proRows.pageRule(action) : null;' 'Result r = null;'
# ai-lock-ui: the same rule before a row moves (blocked, from the reads kept with every state read)
mut pg_blocked_unchecked "$PA/Mt9681Features.java" 'return PictureSettingsRule.blocked(X50ProPictureRows.PICTURE_PAGES, feature, pageReads);' 'return null;'
mut pg_blocked_not_kept "$PA/Mt9681Features.java" '        pageReads = proRows.readPage();
' ''
mut pg_press_not_the_look "$PA/Mt9681Features.java" '        return locked(feature, now);
' '        return null;
'
mut pg_kept_no_game "$PR" 'PictureSettingsRule.Reads.read(() -> HdmiSequences.gameOn(hdmi.gameProp()), hal::pictureMode,' 'PictureSettingsRule.Reads.read(() -> null, hal::pictureMode,'
mut pg_kept_no_mode "$PR" '(hdmi.gameProp()), hal::pictureMode,' '(hdmi.gameProp()), () -> null,'
mut pg_kept_no_content "$PR" '                    () -> env.pro == null ? null : env.pro.hdrType());' '                    () -> null);'
mut asp_value_auto "$PA/HdmiHal.java" 'int ASPECT_AUTO = 2;' 'int ASPECT_AUTO = 3;'
mut asp_value_4_3 "$PA/HdmiHal.java" 'int ASPECT_4_3 = 0;' 'int ASPECT_4_3 = 3;'
mut asp_value_original "$PA/HdmiHal.java" 'int ASPECT_ORIGINAL = 4;' 'int ASPECT_ORIGINAL = 5;'
mut asp_tokens_order "$PA/X50MenuTokens.java" '{"auto", "r4_3", "r16_9", "original"}' '{"auto", "r16_9", "r4_3", "original"}'
mut asp_no_hdmi "$PA/HdmiSequences.java" '        needHdmi(h);
        if (h.aspect() != value) h.aspectSet(value);' '        if (h.aspect() != value) h.aspectSet(value);'
mut asp_resent "$PA/HdmiSequences.java" 'if (h.aspect() != value) h.aspectSet(value);' 'h.aspectSet(value);'
mut asp_game_mode_free "$PA/HdmiSequences.java" 'return pictureMode == GAME_PICTURE_MODE || gameOn(gameProp);' 'return gameOn(gameProp);'
mut asp_game_prop_free "$PA/HdmiSequences.java" 'return pictureMode == GAME_PICTURE_MODE || gameOn(gameProp);' 'return pictureMode == GAME_PICTURE_MODE;'
mut asp_rows_game_free "$PA/X50HdmiRows.java" '                if (HdmiSequences.aspectGameRefused(hal.pictureMode(), hdmi.gameProp())) return Result.refused(R_GAME, readNow());
' ''
mut asp_read_foreign "$PA/X50HdmiRows.java" '        return null;
    }

    /** The 35 value' '        return ASPECT_TOKENS[0];
    }

    /** The 35 value'
mut asp_unread "$PA/X50HdmiRows.java" '            if (features.contains(FeatureId.PICTURE_ASPECT)) {
' '            if (false) {
'
mut asp_family_gone "$P/ModelMenu.java" 'FeatureId.PICTURE_ANTI_RBE, FeatureId.PICTURE_ASPECT, FeatureId.EYE_ELDER_COLOR,' 'FeatureId.PICTURE_ANTI_RBE, FeatureId.EYE_ELDER_COLOR,'
mut asp_gmpf_guard "$PA/Gmpf.java" '        extraGuard(FeatureId.PICTURE_ASPECT, caller);
' ''
mut asp_gmpf_range "$PA/Gmpf.java" 'if (X50HdmiRows.aspectToken(value) == null) throw' 'if (value < 0) throw'
mut asp_spec_35 "$PA/GmpfCall.java" '"setAspectRatio", "0..2;4..6")' '"setAspectRatio", "0..6")'
mut asp_row_35 "$A" 'setAspectRatio	boolean(int)	args:0..2;4..6	' 'setAspectRatio	boolean(int)	args:0..6	'
mut gm_x50_adobe "$P/ModelMenu.java" "new String[]{\"native\", \"bt2020\", \"p3\", \"bt709\"}, X50ThreeD.SIX, Family.NONE)," "new String[]{\"native\", \"bt2020\", \"adobe\", \"p3\", \"bt709\"}, X50ThreeD.SIX, Family.NONE),"
mut gm_rs30_no_adobe "$P/ModelMenu.java" 'new String[]{"native", "bt2020", "adobe", "p3", "bt709"},' 'new String[]{"native", "bt2020", "p3", "bt709"},'
mut gm_set_any_model "$PA/X50PictureRows.java" 'if (v < 0 || !env.menu.gamut(value)) throw' 'if (v < 0) throw'
mut gm_read_any_model "$PA/X50PictureRows.java" 'return t != null && env.menu.gamut(t) ? t : null;' 'return t;'
mut gm_office_note "$PA/X50PictureRows.java" 'if (!PictureSequences.gamutAllowed(p.pictureMode())) return Result.refused(R_NOT_OFFICE, readNow());' 'if (!PictureSequences.gamutAllowed(p.pictureMode())) return Result.refused(R_UNAVAILABLE, readNow());'
mut gm_boost_free "$PA/X50PictureRows.java" '                if (boostRead() && PictureSequences.gamutBoostRefused(hal.lensDispMode())) return Result.refused(R_NOT_BOOST, readNow());
' ''
mut gm_boost_note "$PA/X50PictureRows.java" 'return Result.refused(R_NOT_BOOST, readNow());' 'return Result.refused(R_UNAVAILABLE, readNow());'
mut gm_boost_every_model "$PA/X50PictureRows.java" 'private boolean boostRead() { return boost(); }' 'private boolean boostRead() { return true; }'
mut gm_boost_rs30 "$PA/X50PictureRows.java" 'private boolean boostRead() { return boost(); }' 'private boolean boostRead() { return env.light != null; }'
mut gm_boost_value "$PA/PictureSequences.java" 'return lensDispMode == Hal.LENS_DISP_BOOST;' 'return lensDispMode > Hal.LENS_DISP_BOOST;'
mut ai_hdr_shown "$PA/X50PictureRows.java" '            read(b, x -> x.hideIf(FeatureId.PICTURE_AI_CONTRAST, !aiContrastShown(hdrType())));
' ''
mut ai_hdr_written "$PA/X50PictureRows.java" '                if (!aiContrastShown(hdrType())) return Result.refused(R_UNAVAILABLE, readNow());
' ''
mut ai_hdr_rule "$PA/PictureSequences.java" '        return ProPictureSequences.sdrRowsShown(hdrType);' '        return true;'
mut sr_on_only_1 "$PA/PictureSequences.java" 'return aisrType != PictureHal.AISR_OFF && aisrType != PictureHal.AISR_NONE;' 'return aisrType == 1;'
mut sr_minus_1_on "$PA/PictureSequences.java" 'return aisrType != PictureHal.AISR_OFF && aisrType != PictureHal.AISR_NONE;' 'return aisrType != PictureHal.AISR_OFF;'
mut sr_row_read_1 "$PA/X50PictureRows.java" 'PictureSequences.superResOn(p.aisr())' 'p.aisr() == PictureHal.ON'
mut fam_no_memc "$P/ModelMenu.java" 'static final FeatureId[] ROWS = {FeatureId.PICTURE_MEMC, FeatureId.PICTURE_COLOR_TEMP,' 'static final FeatureId[] ROWS = {FeatureId.PICTURE_COLOR_TEMP,'
mut fam_no_rbe "$P/ModelMenu.java" 'FeatureId.PICTURE_RESET_ALL,
                FeatureId.PICTURE_ANTI_RBE,' 'FeatureId.PICTURE_RESET_ALL,
                '
mut fam_no_super_res "$P/ModelMenu.java" 'FeatureId.PICTURE_NOISE, FeatureId.PICTURE_SUPER_RES,' 'FeatureId.PICTURE_NOISE,'
# rs30-parity-picture2: the colour and screen pages (GmpfParcels, ColorSequences, X50ColorRows, Gmpf, the allow list) and
# the original frame (PictureSequences, X50PictureRows)
CS=$PA/ColorSequences.java
CR=$PA/X50ColorRows.java
GP=$PA/GmpfParcels.java
PW=vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/ParcelWords.java
mut p2_gmpf_wb2_guard "$PA/Gmpf.java" '        extraGuard(ColorSequences.WB2_ROWS[item], what);
' ''
mut p2_gmpf_wb2_range "$PA/Gmpf.java" '        if (!ColorSequences.inRange(value)) throw new IllegalArgumentException("white balance " + value);
' ''
mut p2_gmpf_wb2_swap "$PA/Gmpf.java" 'case 1: return wb2Put(GmpfCall.SET_COLOR_TEMP_GREEN_GAIN, value);' 'case 1: return wb2Put(GmpfCall.SET_COLOR_TEMP_BLUE_GAIN, value);'
mut p2_gmpf_hsy_range "$PA/Gmpf.java" '        for (byte b : values) if (!ColorSequences.inRange(b)) throw new IllegalArgumentException("HSY value " + b);
' ''
mut p2_gmpf_dv_range "$PA/Gmpf.java" '        if (!ColorSequences.gain(gain) || !ColorSequences.contains(ColorSequences.DV_SIZES, size)) {' '        if (!ColorSequences.gain(gain)) {'
mut p2_gmpf_wb11_guard "$PA/Gmpf.java" '        extraGuard(FeatureId.PICTURE_WB11, "wbPointSet");
' ''
mut p2_gmpf_cc_guard "$PA/Gmpf.java" '        extraGuard(FeatureId.PICTURE_CC, "hsySet");
' ''
mut p2_gmpf_reset_any "$PA/Gmpf.java" '        else throw new IllegalArgumentException("colour reset " + paramClass);' '        else row = FeatureId.PICTURE_CC_RESET;'
mut p2_gmpf_lut_model "$PA/Gmpf.java" 'ColorSequences.lutOriginal(App.bootModel())' 'ColorSequences.lutOriginal("G0155")'
mut p2_gmpf_screen_guard "$PA/Gmpf.java" '        extraGuard(FeatureId.PICTURE_HDR, "screenSet");
' ''
mut p2_gmpf_fd_on_value "$PA/Gmpf.java" 'p.writeInt(PictureHal.WINDOW); p.writeInt(1); }' 'p.writeInt(PictureHal.WINDOW); p.writeInt(0); }'
mut p2_parcel_marker "$GP" 'NON_NULL = 1;' 'NON_NULL = 0;'
mut p2_parcel_wb_size "$GP" 'WB_POINT_SIZE = 20;' 'WB_POINT_SIZE = 24;'
mut p2_parcel_per_gain "$GP" '{level, NON_NULL, WB_POINT_SIZE, level, red, green, blue}' '{level, NON_NULL, WB_POINT_SIZE, 0, red, green, blue}'
mut p2_parcel_meta_order "$GP" '{NON_NULL, SCREEN_META_SIZE, 0, 0, gain, size, 0, 0}' '{NON_NULL, SCREEN_META_SIZE, 0, 0, size, gain, 0, 0}'
mut p2_parcel_reserved "$GP" 'SCREEN_RESERVED = 54;' 'SCREEN_RESERVED = 56;'
mut p2_parcel_hsy_window "$GP" 'new int[] {ColorHal.WINDOW, type}, ParcelWords' 'new int[] {type, ColorHal.WINDOW}, ParcelWords'
mut p2_parcel_hsy_out_len "$GP" 'return new int[] {ColorHal.WINDOW, type, HSY_BYTES};' 'return new int[] {ColorHal.WINDOW, type};'
mut p2_parcel_screen_read "$GP" 'return new int[] {w[5], w[6]};' 'return new int[] {w[6], w[5]};'
mut p2_parcel_wb_read_ok "$GP" 'w.length < WB_POINT_REPLY || w[0] == 0 ||' 'w.length < WB_POINT_REPLY ||'
mut p2_pw_pad "$PW" 'int[] w = new int[1 + (b.length + 3) / 4];' 'int[] w = new int[1 + (b.length + 4) / 4];'
mut p2_pw_terminator "$PW" 'byte[] withEnd = new byte[u.length + 2];' 'byte[] withEnd = new byte[u.length];'
mut p2_pw_endian "$PW" '(b[i] & 0xff) << (8 * (i % 4))' '(b[i] & 0xff) << (8 * (3 - i % 4))'
mut p2_seq_wb11_colour "$CS" '        next[color] = value;' '        next[0] = value;'
mut p2_seq_hsy_range "$CS" '        for (byte b : now) if (!inRange(b)) return -1;
' ''
mut p2_seq_hdr_dv "$CS" '        return hdrType > ProPictureSequences.HDR_SDR && hdrType != HDR_DOLBY;' '        return hdrType > ProPictureSequences.HDR_SDR;'
mut p2_seq_imax_sizes "$CS" 'return pictureMode == ProPictureSequences.MODE_IMAX ? IMAX_SIZES : HDR_SIZES;' 'return HDR_SIZES;'
mut p2_seq_dv_gain_12 "$CS" 'h.dvSet(gain(g) ? g : GAIN_DEFAULT, size);' 'h.dvSet(gain(g) ? g : 12, size);'
mut p2_seq_dv_size_88 "$CS" 'contains(DV_SIZES, s) ? s : DV_SIZE_DEFAULT' 'contains(DV_SIZES, s) ? s : 88'
mut p2_seq_lut_empty "$CS" 'path == null || path.isEmpty() || path.equals' 'path == null || path.equals'
mut p2_seq_screen_gain_read "$CS" '        if (now == null || !gain(now[0])) return -1;' '        if (now == null) return -1;'
mut p2_rows_hdr_hidden "$CR" '                x.hideIf(FeatureId.PICTURE_HDR, !ColorSequences.hdrPageShown(c.hdrType()));' '                c.hdrType();'
mut p2_rows_dv_disable "$CR" 'if (!ColorSequences.dvShown(c.hdrType())) x.disable(FeatureId.PICTURE_DV_SCREEN);' 'c.hdrType();'
mut p2_rows_imax_gain "$CR" '                if (!ColorSequences.hdrGainAllowed(hal.pictureMode())) return Result.refused(R_IMAX_GAIN, readNow());
' ''
mut p2_rows_level_reset "$CR" '        if (FeatureId.PICTURE_WB11_RESET == action) level = ColorSequences.WB_LEVELS[0];
' ''
mut p2_rows_filter_hidden "$CR" '                x.hideIf(FeatureId.PICTURE_STYLE_FILTER, ColorSequences.LUT_ORIGINAL.equals(t));
' ''
mut p2_rows_filter_imax "$CR" '                if (!ColorSequences.filterAllowed(hal.pictureMode())) return Result.refused(R_IMAX_FILTER, readNow());
' ''
mut p2_rows_dv_refuse "$CR" '                if (!ColorSequences.dvShown(c.hdrType())) return Result.refused(R_UNAVAILABLE, readNow());
                return check(ColorSequences.dvSizeSet(c, size) == size);' '                return check(ColorSequences.dvSizeSet(c, size) == size);'
mut p2_rows_level_kept "$CR" '                level = l;
' ''
mut p2_rows_colour_kept "$CR" '                color = i;
' ''
mut p2_rows_filter_choose "$CR" '                    if (ColorSequences.LUT_FILTER.equals(value)) return Result.refused(R_UNAVAILABLE, readNow());
' ''
mut p2_orig_120 "$PA/X50PictureRows.java" '                if (PictureSequences.highFrameRate(p)) return Result.refused(R_ORIGINAL_120, readNow());
' ''
mut p2_orig_3d "$PA/X50PictureRows.java" '                if (PictureSequences.in3d(p)) return Result.refused(R_ORIGINAL_3D, readNow());
' ''
mut p2_orig_timing "$PA/PictureSequences.java" 'TIMING_120 = 4,' 'TIMING_120 = 3,'
mut p2_orig_format "$PA/PictureSequences.java" '            return h.format3d() != FORMAT_2D;' '            return h.format3d() == 0;'
mut p2_orig_catch "$PA/PictureSequences.java" '            return h.userTiming() == TIMING_120;
        } catch (Exception e) {
            return false;' '            return h.userTiming() == TIMING_120;
        } catch (Exception e) {
            return true;'
mut p2_spec_165 "$PA/GmpfCall.java" '"setOneOfMultiPointWB", "5,1,20,5,' '"setOneOfMultiPointWB", "5,1,20,0..100,'
mut p2_spec_185 "$PA/GmpfCall.java" '"SetScreenMetaData", "1,88,0,0,5..20,' '"SetScreenMetaData", "1,88,0,0,0..20,'
mut p2_spec_160 "$PA/GmpfCall.java" '"toggleFDBoost", "0,0..1")' '"toggleFDBoost", "0,0..2")'
mut p2_spec_164 "$PA/GmpfCall.java" '393216|458752|851968")' '393216|458752|851968|65536")'
mut p2_spec_73 "$PA/GmpfCall.java" '"setDolbyVisionTmax", "5..20,' '"setDolbyVisionTmax", "0..20,'
mut p2_spec_117 "$PA/GmpfCall.java" '"setHsyColorModel", "0,0..2,7,b4:0..100,b3:0..100")' '"setHsyColorModel", "0,0..2,7,b4:0..255,b3:0..255")'
mut p2_row_154 "$A" "	154	setCustomized3DLut	boolean(String)	args:45," "	154	setCustomized3DLut	boolean(String)	args:46,"
mut p2_row_163_gone "$A" "GmTvManager	163	getExtDecInfo	" "#GmTvManager	163	getExtDecInfo	"
# stylefilter-h0063: the Original cube of every family model (the TITAN Noir Max path turned into a second Noir Pro one)
mut p2_lut_h0063_refused "$PA/GmpfCall.java" '3145800,3538992,3080243' '3145800,3538992,3080242'
mut p2_lut_cube_file "$PA/ColorSequences.java" '"/HDR/3dlut0.cube"' '"/HDR/3dlut1.cube"'
mut p2_model_filter "$P/ModelMenu.java" 'FeatureId.PICTURE_AUTO_SWITCH, FeatureId.PICTURE_STYLE_FILTER};' 'FeatureId.PICTURE_AUTO_SWITCH};'
AS=vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/ArgSpec.java
mut p2_argspec_set_any "$AS" 'if (Integer.parseInt(one) == v) return true;' 'if (Integer.parseInt(one) <= v) return true;'
mut p2_argspec_high_bytes "$AS" 'if (i < n ? b < r[0] || b > r[1] : b != 0) return false;' 'if (i < n && (b < r[0] || b > r[1])) return false;'
mut p2_argspec_byte_max "$AS" 'return a >= 0 && a <= b && b <= 255 ? new long[] {a, b} : null;' 'return a >= 0 && a <= b ? new long[] {a, b} : null;'
# x50-picture-all: the original frame on the X50 Ultra and Ultra Max (menu.json data)
mut x50_memc_no_original "vendors/xgimi/platforms/mt9681/mt9681.menu.json" "\"picture.memc\": {\"options\": [\"off\", \"low\", \"medium\", \"high\", \"original\"], \"ordered\": true}," "\"picture.memc\": {\"options\": [\"off\", \"low\", \"medium\", \"high\"], \"ordered\": true},"
# x50-picture-stock: the stock Boost switch (151 + 6 with 11 / 10, 127 IMAX read), the dynamic black level tuning
# (192 / 193), their guards, ranges, refusals and the per-model rows
mut ps_guard_151 "$PA/Gmpf.java" '        boostGuard("lensDispModeSet");
' ''
mut ps_guard_127 "$PA/Gmpf.java" '        boostGuard("imaxVideoPlaying");
' ''
mut ps_guard_11 "$PA/Gmpf.java" '        if (level == Hal.LIGHT_BOOST) boostGuard("lightLevelSet " + level);     // the Boost step: Boost models only
        else if' '        if (level == Hal.LIGHT_BOOST) { }
        else if'
mut ps_guard_body "$PA/Gmpf.java" '        if (!StockLight.boost(m)) throw' '        if (StockLight.boost(m) && m == null) throw'
mut ps_151_values "$PA/Gmpf.java" 'if (mode != Hal.LENS_DISP_BOOST && mode != Hal.LENS_DISP_NORMAL) throw' 'if (mode < 0) throw'
mut ps_guard_193 "$PA/Gmpf.java" '        stockGuard(FeatureId.PICTURE_BLACK_TUNING, "blackTuningSet");
' ''
mut ps_guard_192 "$PA/Gmpf.java" '        stockGuard(FeatureId.PICTURE_BLACK_TUNING, "blackTuning");
' ''
mut ps_193_range "$PA/Gmpf.java" 'if (!(value >= -lim && value <= lim)) throw' 'if (Double.isNaN(value)) throw'
mut ps_spec_151 "$PA/GmpfCall.java" '"setLensDispMode", "0..1")' '"setLensDispMode", "0..2")'
mut ps_spec_6 "$PA/GmpfCall.java" '"setDlpLumensLevel", "1..11")' '"setDlpLumensLevel", "1..12")'
mut ps_spec_193 "$PA/GmpfCall.java" '"setVibrantHDRXCoeff", "d:-0.02..0.02")' '"setVibrantHDRXCoeff", "d:-0.2..0.2")'
mut ps_row_151_gone "$A" "DisplayManager	151	setLensDispMode	" "#DisplayManager	151	setLensDispMode	"
mut ps_row_127_gone "$A" "GmTvManager	127	isImaxVideoPlaying	" "#GmTvManager	127	isImaxVideoPlaying	"
mut ps_row_6_range "$A" "setDlpLumensLevel	void(byte)	args:1..11	" "setDlpLumensLevel	void(byte)	args:1..10	"
mut ps_row_193_range "$A" "setVibrantHDRXCoeff	boolean(double)	args:d:-0.02..0.02	" "setVibrantHDRXCoeff	boolean(double)	args:d:-1..1	"
mut ps_seq_no_pause "$PA/Sequences.java" '        pause.ms(LIGHT_SEND_DELAY_MS);
        h.lightLevelSet(on ? Hal.LIGHT_BOOST : Hal.LIGHT_MAX);' '        h.lightLevelSet(on ? Hal.LIGHT_BOOST : Hal.LIGHT_MAX);'
mut ps_seq_no_151 "$PA/Sequences.java" '        h.lensDispModeSet(on ? Hal.LENS_DISP_BOOST : Hal.LENS_DISP_NORMAL);
' ''
mut ps_seq_levels_swapped "$PA/Sequences.java" 'h.lightLevelSet(on ? Hal.LIGHT_BOOST : Hal.LIGHT_MAX);' 'h.lightLevelSet(on ? Hal.LIGHT_MAX : Hal.LIGHT_BOOST);'
mut ps_seq_modes_swapped "$PA/Sequences.java" 'h.lensDispModeSet(on ? Hal.LENS_DISP_BOOST : Hal.LENS_DISP_NORMAL);' 'h.lensDispModeSet(on ? Hal.LENS_DISP_NORMAL : Hal.LENS_DISP_BOOST);'
mut ps_seq_order "$PA/Sequences.java" '        h.lensDispModeSet(on ? Hal.LENS_DISP_BOOST : Hal.LENS_DISP_NORMAL);
        pause.ms(LIGHT_SEND_DELAY_MS);
        h.lightLevelSet(on ? Hal.LIGHT_BOOST : Hal.LIGHT_MAX);' '        h.lightLevelSet(on ? Hal.LIGHT_BOOST : Hal.LIGHT_MAX);
        pause.ms(LIGHT_SEND_DELAY_MS);
        h.lensDispModeSet(on ? Hal.LENS_DISP_BOOST : Hal.LENS_DISP_NORMAL);'
mut ps_seq_no_readback "$PA/Sequences.java" '        return h.lensDispMode() == Hal.LENS_DISP_BOOST;
    }' '        return on;
    }'
mut ps_tune_scale "$PA/Hal.java" 'double BLACK_TUNING_SCALE = 2000.0;' 'double BLACK_TUNING_SCALE = 1000.0;'
mut ps_tune_max "$PA/Hal.java" 'int BLACK_TUNING_MAX = 40;' 'int BLACK_TUNING_MAX = 41;'
mut ps_tune_round "$PA/Sequences.java" 'return (int) Math.round(d);' 'return (int) d;'
mut ps_tune_read_bounds "$PA/Sequences.java" 'd < Hal.BLACK_TUNING_MIN - 0.5 || d > Hal.BLACK_TUNING_MAX + 0.5' 'd < Hal.BLACK_TUNING_MIN - 50 || d > Hal.BLACK_TUNING_MAX + 50'
mut ps_tune_read_nan "$PA/Sequences.java" 'if (Double.isNaN(d) || d < Hal.BLACK_TUNING_MIN' 'if (d < Hal.BLACK_TUNING_MIN'
mut ps_tune_send_bounds "$PA/Sequences.java" '        if (step < Hal.BLACK_TUNING_MIN || step > Hal.BLACK_TUNING_MAX) return blackTuningRead(h);
' ''
mut ps_tune_send_scale "$PA/Sequences.java" 'h.blackTuningSet(step / Hal.BLACK_TUNING_SCALE);' 'h.blackTuningSet(step / 2000.0 / 2);'
mut ps_rows_refuse_3d "$PA/X50PictureRows.java" '        if (m != null && m.on()) return R_BOOST_3D;
' ''
mut ps_rows_refuse_imax "$PA/X50PictureRows.java" '            return hal.imaxVideoPlaying() ? R_BOOST_IMAX : null;' '            return null;'
mut ps_rows_imax_both_ways "$PA/X50PictureRows.java" '        if (!on) return null;
        try {' '        try {'
mut ps_rows_refusal_skipped "$PA/X50PictureRows.java" '                if (refusal != null) return Result.refused(refusal, readNow());
' ''
mut ps_rows_boost_read "$PA/X50PictureRows.java" 'if (boostRow()) x.on(FeatureId.BOOST, v == Hal.LIGHT_BOOST);' 'if (boostRow()) x.on(FeatureId.BOOST, false);'
mut ps_rows_boost_unread "$PA/X50PictureRows.java" '                if (boostRow()) x.on(FeatureId.BOOST, v == Hal.LIGHT_BOOST);
' ''
mut ps_rows_tune_hide "$PA/X50PictureRows.java" '                    if (type == 0) x.hide(FeatureId.PICTURE_BLACK_TUNING);
                    else x.number' '                    x.number'
mut ps_rows_tune_black_off "$PA/X50PictureRows.java" '                if (hal.dynamicBlack() == 0) return Result.refused(R_UNAVAILABLE, readNow());   // stock: no row then
' ''
mut ps_rows_tune_readback "$PA/X50PictureRows.java" '                return check(back != null && back == v);' '                return check(true);'
mut ps_rows_tune_gate "$PA/X50PictureRows.java" 'boolean blackTuning() { return stockBlack() && stock(FeatureId.PICTURE_BLACK_TUNING); }' 'boolean blackTuning() { return stockBlack(); }'
mut ps_light_rs30_boost "$P/StockLight.java" "RS30_IRIS(IRIS_ATHENA3_ULTRA_MAX, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK}" "RS30_IRIS(IRIS_ATHENA3_ULTRA_MAX, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK}"
mut ps_light_titan_no_tuning "$P/StockLight.java" "new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING}, GmpfModel.X50_ULTRA, GmpfModel.X50_ULTRA_MAX,
            GmpfModel.TITAN_NOIR, GmpfModel.TITAN_NOIR_PRO, GmpfModel.TITAN_NOIR_MAX),
" "new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING}, GmpfModel.X50_ULTRA, GmpfModel.X50_ULTRA_MAX,
            GmpfModel.TITAN_NOIR, GmpfModel.TITAN_NOIR_MAX),
    TITAN_PRO_M(IRIS_DIANA, new int[0], new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK}, GmpfModel.TITAN_NOIR_PRO),
"
mut ps_light_max_no_boost "$P/StockLight.java" "new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING}, GmpfModel.X50_ULTRA, GmpfModel.X50_ULTRA_MAX,
            GmpfModel.TITAN_NOIR, GmpfModel.TITAN_NOIR_PRO, GmpfModel.TITAN_NOIR_MAX),
" "new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING}, GmpfModel.X50_ULTRA,
            GmpfModel.TITAN_NOIR, GmpfModel.TITAN_NOIR_PRO, GmpfModel.TITAN_NOIR_MAX),
    X50_MAX_M(IRIS_DIANA, new int[0], new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING}, GmpfModel.X50_ULTRA_MAX),
"
mut ps_page_no_tuning "apps/core/lumen-menu/src/org/lumen/menu/PictureSettingsRule.java" '            FeatureId.PICTURE_BLACK_TUNING, FeatureId.PICTURE_NOISE,' '            FeatureId.PICTURE_NOISE,'
mut ps_profile_tune_range "vendors/xgimi/lines/x50/x50.menu.json" "\"picture.black_tuning\": {\"min\": -40, \"max\": 40}," "\"picture.black_tuning\": {\"min\": -20, \"max\": 40},"
mut ps_profile_g0100_no_boost "devices/_menu/base.menu.json" "\"boost\": {\"level\": 11}," ""
mut ps_profile_h0063_boost_12 "devices/_menu/base.menu.json" "\"boost\": {\"level\": 11}," "\"boost\": {\"level\": 12},"
mut ps_argspec_double_order "$AS" '((long) words[at + 1] << 32)' '((long) words[at] << 32)'
mut ps_argspec_double_nan "$AS" 'if (Double.isNaN(d) || Double.isInfinite(d) || d < dr[0] || d > dr[1]) return false;' 'if (d < dr[0] || d > dr[1]) return false;'
mut ps_argspec_double_reversed "$AS" '|| Double.isInfinite(b) || a > b) return null;' '|| Double.isInfinite(b)) return null;'
# ai-mode-stock: the stock AI picture quality on the family (X50AiPq, the shared transport's callback)
mut ai_no_own_write "$PA/Sequences.java" "        h.pictureModeWritten(id);
" ""
mut ai_own_write_before_set "$PA/Sequences.java" "        h.pictureModeSet(id);
        h.pictureModeWritten(id);" "        h.pictureModeWritten(id);
        h.pictureModeSet(id);"
mut ai_scene_any "$PA/Gmpf.java" "if (scene < AI_SCENE_FIRST || scene > AI_SCENE_LAST) {" "if (scene < AI_SCENE_FIRST) {"
mut ai_scene_youku "$PA/Gmpf.java" "AI_SCENE_FIRST = 10, AI_SCENE_LAST = 17;" "AI_SCENE_FIRST = 10, AI_SCENE_LAST = 20;"
mut ai_gmpf_no_hook "$PA/Gmpf.java" "        X50AiPq.afterOwnWrite(this, id);
" ""
mut ai_vendor_menu_write "$PA/X50AiPq.java" "{ g.aiSceneSet(mode); }" "{ g.pictureModeSet(mode); }"
mut ai_sink_no_driver "$PA/X50AiPq.java" "            d.onTvEvent(type, msg);
" ""
mut ai_start_no_sink "$PA/X50AiPq.java" "                g.tvCallbackSet(sink(d));" "                g.tvCallbackSet(org.lumen.signal.SignalPanel::onTvEvent);"
mut ai_no_install "$P/App.java" "            X50AiPq.install(this);" "            X50AiPq.class.getName();"
mut ai_no_screen_on "$P/App.java" "                    X50AiPq.onScreenOn();
" ""
mut ai_tv_callback_wrong_call "$PA/Gmpf.java" "registerCallback(GmpfCall.SET_GM_TV_CALLBACK, TV_CALLBACK, sink)" "registerCallback(GmpfCall.SET_PICTURE_MODE, TV_CALLBACK, sink)"
# the picture values of every input (lumen-menu InputCopy): the X50 family's events and its input read
mut inputs_no_event "$PA/X50AiPq.java" "            org.lumen.projector.panel.ProjectorMenu.onTvEvent(type, msg);   // the picture values of every input
" ""
mut inputs_no_install "$P/App.java" "        org.lumen.projector.panel.ProjectorMenu.installInputs(this);
" ""
mut inputs_read_on_main "$PA/Mt9681Features.java" "    @Override public void readInput(Consumer<Integer> cb) {
        halThread.execute(() -> {" "    @Override public void readInput(Consumer<Integer> cb) {
        main.execute(() -> {"
mut inputs_read_nothing "$PA/Mt9681Features.java" "                s = hdmi == null ? null : hdmi.currentInputSource();" "                s = null;"
mut ai_tv_call_gone "$PA/GmpfCall.java" "    SET_GM_TV_CALLBACK(GmpfIface.TV, HalCodes.TV_SET_GM_TV_CALLBACK, \"setGmTvCallback\"),
" ""
mut ai_row_gone "$A" "GmTvManager	1	setGmTvCallback	" "#GmTvManager	1	setGmTvCallback	"
mut ai_cb_every_time "$H/AidlTransport.java" "            if (state(c.iface()).callbacks.contains(descriptor)) return false;
" ""
mut ai_cb_never_again "$H/AidlTransport.java" "                st.verified = false;
                st.callbacks.clear();" "                st.verified = false;"
mut ai_cb_not_vintf "$H/AidlTransport.java" "            markVintfStability();
            attachInterface(this, descriptor);" "            attachInterface(this, descriptor);"
mut ai_cb_no_reply "$H/AidlTransport.java" "            if ((flags & FLAG_ONEWAY) == 0 && reply != null) reply.writeNoException();
            EventSink s = sink;" "            EventSink s = sink;"
mut ai_cb_no_hash "$H/AidlTransport.java" "                st.hash = h;
" ""
# TITAN testers: picture values kept through vendor side effects (Keep, its X50 callers)
mut keep_no_write_back "$P/Keep.java" "        write.set(before);
        return read.get() == before;" "        return read.get() == before;"
mut keep_trusts_write "$P/Keep.java" "        write.set(before);
        return read.get() == before;" "        write.set(before);
        return true;"
mut keep_equal_writes "$P/Keep.java" "        if (after == before) return true;
" ""
mut keep_failed_read_true "$P/Keep.java" "        if (before == null) return false;" "        if (before == null) return true;"
mut keep_action_skipped "$P/Keep.java" "        action.run();
        if (before == null) return false;" "        if (before == null) return false;"
mut keep_no_neighbour "$P/Keep.java" "        write.set(v < max ? v + 1 : v - 1);
" ""
mut keep_neighbour_over_max "$P/Keep.java" "write.set(v < max ? v + 1 : v - 1);" "write.set(v + 1);"
mut keep_resend_out_of_range "$P/Keep.java" "        if (v < min || v > max) return false;
" ""
mut keep_resend_trusts_write "$P/Keep.java" "        write.set(v);
        return read.get() == v;" "        write.set(v);
        return true;"
mut keep_rbe_alone "$PA/PictureHoldTable.java" "            Keep.across(pro::lightMode, pro::lightModeSet, rbe);            // the vendor resets it" "            rbe.run();"
mut keep_rbe_office "$PA/PictureHoldTable.java" "                && ProPictureSequences.colorTempAllowed(h.pictureMode())) {" "                && true) {"
# IMAX Enhanced owns the picture: no held contrast / DBLE value written over it (beta34 blotches after the menu)
mut keep_over_imax "$PA/PictureHoldTable.java" "        for (int i = 0; i < t.size(); i++) t.set(i, t.get(i).and(imax));" ""
mut keep_imax_never_ends "$PA/PictureHoldTable.java" "            return mode[0] != ProPictureSequences.MODE_IMAX;" "            return false;"
mut keep_rbe_row_own_write "$PA/X50PictureRows.java" "                boolean on = PictureHoldTable.antiRbeWrite(hal, p, env.pro, want);   // the colour temperature kept" "                boolean on = PictureSequences.antiRbeSet(p, want);"
# no mutant for the PICTURE_PQ guard of resendSharpness: every X50 family model has the picture sliders (featuresOf),
# so the guard only matters for a future model without them
mut keep_sharp_never "$PA/Mt9681Features.java" "            if (proRows.pageRule(FeatureId.PICTURE_PQ) == null) picture.resendSharpness();" "            if (false) picture.resendSharpness();"
mut keep_sharp_locked_page "$PA/Mt9681Features.java" "            if (proRows.pageRule(FeatureId.PICTURE_PQ) == null) picture.resendSharpness();" "            picture.resendSharpness();"
# the style filter resend has no mutant yet: the fake colour client does not take a filter write in TitanUxTest
mut keep_hdr_alone "$PA/X50ProPictureRows.java" "        Keep.across(p::hdrMapping, v -> {
            ProPictureSequences.hdrMappingSet(p, v == ProPictureHal.ON);
            PictureHolds.after(aiField());                               // the vendor link tone mapping -> AI contrast
        }, gameSwitch);" "        gameSwitch.run();"
mut keep_hdr_not_allowed "$PA/X50ProPictureRows.java" "                || !ProPictureSequences.hdrMappingAllowed(p.hdrType(), hal.pictureMode())) {" "                ) {"
mut keep_hdr_game_unwrapped "$PA/Mt9681Features.java" "            proRows.keepHdrMapping(() -> game[0] = hdmiRows.set(feature, value));" "            game[0] = hdmiRows.set(feature, value);"

# the option Same contrast and DBLE everywhere (PictureHolds over org.lumen.aipq.PictureHold, off = stock);
# the engine's own mutants are in vendors/xgimi/modules/lumen-aipq/test/mutate.py. No mutant widens the option row to more models:
# every X50 family model offers a held setting's row, so such a mutant is equivalent today (pq_hold_models.py pins it).
PH=$PA/PictureHolds.java
PT=$PA/PictureHoldTable.java
mut uo_option_row_never "$PH" "                s.add(FeatureId.PICTURE_KEEP_CONTRAST);" ""
mut uo_offer_never "$PA/Mt9681Features.java" "        PictureHolds.offer(this.features);" ""
mut uo_video_any "$PH" "        return hdrType == SDR || hdrType == HDR10;" "        return true;"
mut uo_video_sdr_only "$PH" "        return hdrType == SDR || hdrType == HDR10;" "        return hdrType == SDR;"
mut uo_hdr10_any_hdr "$PH" "        return hdrType == HDR10 && sRows" "        return sRows"
mut uo_hdr10_option_off "$PH" "        return hdrType == HDR10 && sRows.contains(FeatureId.PICTURE_KEEP_CONTRAST) && on();" "        return hdrType == HDR10 && sRows.contains(FeatureId.PICTURE_KEEP_CONTRAST);"
mut uo_game_ai_any_model "$PH" "        return !sRows.contains(FeatureId.PICTURE_AI_CONTRAST) ? null : ai(hdr, read, write);" "        return ai(hdr, read, write);"
mut uo_moved_over_new "$PH" "        return (oldAi || oldBlack) && !newSet;" "        return oldAi || oldBlack;"
mut uo_moved_one_old "$PH" "        return (oldAi || oldBlack) && !newSet;" "        return oldAi && !newSet;"
mut uo_table_no_ai "$PT" "        if (p != null && rows.contains(FeatureId.PICTURE_AI_CONTRAST)) t.add(ai(p, pro));" ""
mut uo_table_no_black "$PT" "        if (b != null) t.add(b);" ""
mut uo_table_no_local "$PT" "        if (rows.contains(FeatureId.PICTURE_LOCAL_CONTRAST)) t.add(local(pro));" ""
mut uo_table_no_dynamic "$PT" "        if (rows.contains(FeatureId.PICTURE_DYNAMIC_CONTRAST)) t.add(dynamic(h, pro));" ""
mut uo_black_no_level "$PT" "        return dble(h, pro, rows.contains(FeatureId.PICTURE_DB_LEVEL));" "        return dble(h, pro, false);"
mut uo_black_level_raw "$PT" "        return read == Hal.DYNAMIC_BLACK_HIGH ? Hal.DYNAMIC_BLACK_HIGH : Hal.DYNAMIC_BLACK_LOW;" "        return read;"
mut uo_black_refused_modes "$PT" " && Sequences.dynamicBlackAllowed(h.pictureMode());" ";"
mut uo_black_any_video "$PT" "        PictureHold.Gate gate = () -> PictureHolds.video(pro.hdrType()) && " "        PictureHold.Gate gate = () -> "
mut uo_local_odd_value "$PT" "new PictureHold.Part(pro::localContrast, pro::localContrastSet, 0, 1, 2, 3)" "new PictureHold.Part(pro::localContrast, pro::localContrastSet, 0, 1, 2)"
mut uo_rbe_no_hold "$PA/X50PictureRows.java" "                PictureHolds.after(PictureHoldTable.black(hal, env.pro, env.threeD));" ""
mut uo_dtm_row_no_hold "$PA/X50ProPictureRows.java" "                PictureHolds.after(aiField());                           // the vendor link tone mapping -> AI contrast" ""
mut uo_dtm_game_no_hold "$PA/X50ProPictureRows.java" "            PictureHolds.after(aiField());                               // the vendor link tone mapping -> AI contrast" ""
mut uo_game_seq_no_hold "$PA/GameSequences.java" "                PictureHolds.after(PictureHolds.aiIfOffered(h::hdrType, h::aiContrast, v -> h.aiContrastSet(v == 1)));" ""
mut uo_option_no_table "$PA/X50PictureRows.java" "PictureHolds.hold().option(onOff(value), PictureHoldTable.table(hal, p, env.pro, env.threeD))" "PictureHolds.hold().option(onOff(value))"
mut uo_option_row_read_off "$PA/X50PictureRows.java" "        if (keepRow()) b.on(FeatureId.PICTURE_KEEP_CONTRAST, PictureHolds.on());" "        if (keepRow()) b.on(FeatureId.PICTURE_KEEP_CONTRAST, false);"
mut uo_chose_ai "$PA/X50PictureRows.java" "                if (done && env.pro != null) PictureHolds.chose(PictureHoldTable.ai(p, env.pro));   // the held value" ""
mut uo_chose_dynamic "$PA/X50PictureRows.java" "                if (done && env.pro != null) PictureHolds.chose(PictureHoldTable.dynamic(hal, env.pro));" ""
mut uo_chose_local "$PA/X50ProPictureRows.java" "                if (done) PictureHolds.chose(PictureHoldTable.local(p));      // the held value of the user's option" ""
mut uo_chose_db_level "$PA/X50DynamicBlackRows.java" "                if (done) PictureHolds.chose(PictureHoldTable.black(hal, env.pro, env.threeD));
                return check(done);
            }
            case PICTURE_DB_RESET" "                return check(done);
            }
            case PICTURE_DB_RESET"
mut uo_ai_shown_stock "$PA/X50PictureRows.java" "        return PictureSequences.aiContrastShown(hdrType) || PictureHolds.hdr10Shown(hdrType);" "        return PictureSequences.aiContrastShown(hdrType);"
mut uo_local_row_hidden "$PA/X50ProPictureRows.java" "                    if (!PictureHolds.hdr10Shown(t)) x.hide(FeatureId.PICTURE_LOCAL_CONTRAST);" "                    x.hide(FeatureId.PICTURE_LOCAL_CONTRAST);"
mut uo_local_hdr10_refused "$PA/X50ProPictureRows.java" "                if (!ProPictureSequences.sdrRowsShown(t) && !PictureHolds.hdr10Shown(t)) return" "                if (!ProPictureSequences.sdrRowsShown(t)) return"
mut uo_wire_no_event "$PA/X50AiPq.java" "            PictureChecks.onTvEvent(type, msg, X50AiPq::holdCheck);
" ""
mut uo_wire_no_wake "$PA/X50AiPq.java" "        d.screenOn();
        PictureChecks.screenOn(X50AiPq::holdCheck);" "        d.screenOn();"
mut uo_wire_no_boot "$PA/X50AiPq.java" "            d.connected();
            PictureChecks.screenOn(X50AiPq::holdCheck);" "            d.connected();"
mut uo_wire_not_later "$PA/X50AiPq.java" "        }, ms);
" "        }, 0L);
"
# an earlier change, an earlier change: the option "Allow lowering brightness at F5.5 and F7" (IrisLight, off = stock),
# its offer from the model data (StockIrisLight) and the unit's own laser tables (UnitLaserTables) and the top level of
# each narrow stop: never above the stock light
mut il_row_everywhere "$PA/Mt9681Features.java" "        if (!StockIrisLight.has(bootModel) || l == null" "        if (l == null"
mut il_offer_never "$PA/Mt9681Features.java" "        if (IrisLight.offer(has ? bootModel : null) || !has) return rows;" "        if (true) return rows;"
mut il_unit_row_kept "$PA/Mt9681Features.java" "        s.remove(FeatureId.PICTURE_IRIS_LIGHT);" ""
mut il_table_lost "$P/StockIrisLight.java" "    private static final String[] MODELS = {\"G0111\", \"G0100\", \"H0061\", \"H0062\", \"H0063\"};" "    private static final String[] MODELS = {\"G0111\", \"G0100\", \"H0061\", \"H0062\"};"
mut il_unit_no_done "$PA/UnitLaserTables.java" "            if (dir == null || !new File(dir, DONE).isFile()) return null;" "            if (dir == null) return null;"
mut il_unit_ota_ignored "$PA/UnitLaserTables.java" "            if (ota.isFile() && text(ota).contains(LENS)) return null;" ""
mut il_unit_one_segment "$PA/UnitLaserTables.java" "                for (Aperture.Segment s : ap.segments) {" "                for (Aperture.Segment s : ap.segments.subList(2, 3)) {"
mut il_unit_gap_skipped "$PA/UnitLaserTables.java" "                    if (!new File(dir, name).isFile()) return null;" "                    if (!new File(dir, name).isFile()) continue;"
mut il_unit_modes_differ "$PA/UnitLaserTables.java" "                    else if (!modes.equals(found)) return null;" "                    else modes.addAll(found);"
mut il_unit_any_size "$PA/UnitLaserTables.java" "        if (!(list instanceof List) || ((List<?>) list).size() != ENTRIES) return null;" "        if (!(list instanceof List) || ((List<?>) list).size() < ENTRIES) return null;"
mut il_unit_zero_current "$PA/UnitLaserTables.java" "            if (r <= 0 || g <= 0 || b <= 0) return null;" "            if (r < 0 || g < 0 || b < 0) return null;"
mut il_unit_other_laser "$PA/UnitLaserTables.java" "            for (String k : OTHER) if (m.containsKey(k) && current(m.get(k)) != 0) return null;" ""
mut il_unit_stops_swapped "$PA/UnitLaserTables.java" "{{IrisLight.F5_5, 400}, {IrisLight.F7, 200}}" "{{IrisLight.F5_5, 200}, {IrisLight.F7, 400}}"
mut il_unit_iris2_ignored "$PA/UnitLaserTables.java" "+ \"_iris2LvL\" + iris2.get(at)" ""
mut il_unit_big_read "$PA/UnitLaserTables.java" "        if (f.length() > MAX_FILE) throw new IOException(\"too big: \" + f);" ""
mut il_unit_level0 "$PA/UnitLaserTables.java" "            Object e = ((List<Object>) list).get(lv);" "            Object e = ((List<Object>) list).get(lv - 1);"
mut il_unit_type_one "$PA/UnitLaserTables.java" "                    for (Object type : ((Map<String, Object>) mode.getValue()).values()) {" "                    for (Object type : java.util.Collections.singletonList(((Map<String, Object>) mode.getValue()).get(\"0\"))) {"
mut il_offer_one_stop "$PA/IrisLight.java" "        boolean ok = t55 > 0 && t70 > 0;" "        boolean ok = t55 > 0 || t70 > 0;"
mut il_modes_unit_ignored "$PA/IrisLight.java" "        return m != null && sModes.contains(StockIrisLight.lumensMode(m, picture));" "        return m != null && StockIrisLight.lumensMode(m, picture) >= 0;"
mut il_cap_off_by_one "$PA/IrisLight.java" "            c = lv;
" "            c = lv + 1;
"
mut il_cap_not_prefix "$PA/IrisLight.java" "            if (e[0] > stock[0] || e[1] > stock[1] || e[2] > stock[2]) break;" "            if (e[0] > stock[0] || e[1] > stock[1] || e[2] > stock[2]) continue;"
mut il_cap_strict "$PA/IrisLight.java" "            if (e[0] > stock[0] || e[1] > stock[1] || e[2] > stock[2]) break;" "            if (e[0] >= stock[0] || e[1] >= stock[1] || e[2] >= stock[2]) break;"
mut il_cap_red_only "$PA/IrisLight.java" "            if (e[0] > stock[0] || e[1] > stock[1] || e[2] > stock[2]) break;" "            if (e[0] > stock[0]) break;"
mut il_cap_no_green "$PA/IrisLight.java" "            if (e[0] > stock[0] || e[1] > stock[1] || e[2] > stock[2]) break;" "            if (e[0] > stock[0] || e[2] > stock[2]) break;"
mut il_cap_no_blue "$PA/IrisLight.java" "            if (e[0] > stock[0] || e[1] > stock[1] || e[2] > stock[2]) break;" "            if (e[0] > stock[0] || e[1] > stock[1]) break;"
mut il_cap_max_of_modes "$PA/IrisLight.java" "        for (int[][] t : tables) c = Math.min(c, capOf(t));" "        c = 0;
        for (int[][] t : tables) c = Math.max(c, capOf(t));"
mut il_cap_first_mode "$PA/IrisLight.java" "        for (int[][] t : tables) c = Math.min(c, capOf(t));" "        c = capOf(tables.get(0));"
mut il_cap_no_table_free "$PA/IrisLight.java" "        if (tables == null || tables.isEmpty()) return 0;" "        if (tables == null || tables.isEmpty()) return STOCK;"
mut il_top_swap "$PA/IrisLight.java" "        return iris == F5_5 ? sTop55 : iris == F7 ? sTop70 : 0;" "        return iris == F5_5 ? sTop70 : iris == F7 ? sTop55 : 0;"
mut il_offer_swap "$PA/IrisLight.java" "        int t55 = u == null ? 0 : cap(u.at(F5_5)), t70 = u == null ? 0 : cap(u.at(F7));" "        int t55 = u == null ? 0 : cap(u.at(F7)), t70 = u == null ? 0 : cap(u.at(F5_5));"
mut il_top_open_iris "$PA/IrisLight.java" "        return iris == F5_5 ? sTop55 : iris == F7 ? sTop70 : 0;" "        return iris == F5_5 ? sTop55 : sTop70;"
mut il_clamp_missing "$PA/IrisLight.java" "        return v == 0 || t == 0 ? 0 : Math.min(v, t);" "        return v == 0 || t == 0 ? 0 : v;"
mut il_clamp_row_missing "$PA/X50PictureRows.java" "                if (free) v = Math.min(v, IrisLight.top(irisNow));              // never above the stock light there
" ""
mut il_shown_stock "$PA/IrisLight.java" "        return n > 0 ? n : top(iris);" "        return n > 0 ? n : Hal.LIGHT_MAX;"
mut il_top_unreported "$PA/X50PictureRows.java" "                x.top(FeatureId.LAMP, IrisLight.top(v));
" ""
mut il_free_always "$PA/X50PictureRows.java" "                boolean free = irisLight() && IrisLight.on() && IrisLight.free(hal, irisNow);   // the user's option" "                boolean free = irisLight() && IrisLight.free(hal, irisNow);"
mut il_free_never "$PA/X50PictureRows.java" "                boolean free = irisLight() && IrisLight.on() && IrisLight.free(hal, irisNow);   // the user's option" "                boolean free = false;"
mut il_free_row_any_mode "$PA/X50PictureRows.java" "                boolean free = irisLight() && IrisLight.on() && IrisLight.free(hal, irisNow);   // the user's option" "                boolean free = irisLight() && IrisLight.on() && IrisLight.narrow(irisNow);"
mut il_read_any_mode "$PA/X50PictureRows.java" "            if (irisLight() && IrisLight.on() && IrisLight.free(hal, v)) {" "            if (irisLight() && IrisLight.on() && IrisLight.narrow(v)) {"
mut il_free_dynamic "$PA/IrisLight.java" "    static boolean narrow(int iris) { return iris == F5_5 || iris == F7; }" "    static boolean narrow(int iris) { return iris == F5_5 || iris == F7 || iris == 0; }"
mut il_free_f7_not "$PA/IrisLight.java" "    static boolean narrow(int iris) { return iris == F5_5 || iris == F7; }" "    static boolean narrow(int iris) { return iris == F5_5; }"
mut il_light_not_kept "$PA/IrisLight.java" "        if (back == level) put(NARROW, level);" ""
mut il_light_kept_unread "$PA/IrisLight.java" "        if (back == level) put(NARROW, level);" "        put(NARROW, level);"
mut il_iris_stock "$PA/X50PictureRows.java" "                return check((irisLight() ? IrisLight.irisSend(hal, v, boost()) : Sequences.irisSend(hal, v)) == v);" "                return check(Sequences.irisSend(hal, v) == v);"
mut il_iris_no_level "$PA/IrisLight.java" "            if (n > 0 && tabled(h)) Sequences.lightSend(h, n, boost);   // after the vendor's forced 10, read back" ""
mut il_iris_any_mode "$PA/IrisLight.java" "            if (n > 0 && tabled(h)) Sequences.lightSend(h, n, boost);   // after the vendor's forced 10, read back" "            if (n > 0) Sequences.lightSend(h, n, boost);"
mut il_free_any_mode "$PA/IrisLight.java" "    static boolean free(Hal h, int iris) throws Exception { return narrow(iris) && tabled(h); }" "    static boolean free(Hal h, int iris) throws Exception { return narrow(iris); }"
mut il_hold_any_mode "$PA/IrisLight.java" "        if (n == 0 || !tabled(h)) return PictureHold.SKIPPED;" "        if (n == 0) return PictureHold.SKIPPED;"
mut il_modes_data_lost "$P/StockIrisLight.java" "            {0, 16, 24, 29}," "            {0, 16, 29},"
mut il_modes_data_extra "$P/StockIrisLight.java" "            {0, 15, 5, 6}," "            {0, 0, 5, 6},"
mut il_iris_level_first "$PA/IrisLight.java" "        int back = Sequences.irisSend(h, level);
        if (narrow(back)) {" "        if (narrow(level) && narrowLevel(level) > 0) Sequences.lightSend(h, narrowLevel(level), boost);
        int back = Sequences.irisSend(h, level);
        if (false) {"
mut il_open_not_back "$PA/IrisLight.java" "            else putOpenBack(h, boost);" ""
mut il_open_stale "$PA/IrisLight.java" "        if (narrow(level) && !narrow(before)) keepOpen(h, open(before));   // still the user's open level" "        if (narrow(level) && !narrow(before)) keepOpen(h, false);"
mut il_open_not_forgotten "$PA/IrisLight.java" "            if (open(before)) put(OPEN, 0);                             // the stored level is the user's open one" ""
mut il_open_kept_dynamic "$PA/IrisLight.java" "    private static final int[] OPEN_IRIS = {20, 30, 35, 40};" "    private static final int[] OPEN_IRIS = {0, 20, 30, 35, 40};"
mut il_hold_off_too "$PA/IrisLight.java" "    static boolean holding() { return on() && kept() > 0; }" "    static boolean holding() { return kept() > 0; }"
mut il_hold_any_iris "$PA/IrisLight.java" "        int n = narrowLevel(h.irisLevel());" "        int n = Math.max(narrowLevel(h.irisLevel()), narrowLevel(F7));"
mut il_hold_no_readback "$PA/IrisLight.java" "        return Sequences.lightSend(h, n, boost) == n ? PictureHold.WRITTEN : PictureHold.FAILED;" "        Sequences.lightSend(h, n, boost);
        return PictureHold.WRITTEN;"
mut il_hold_read_gate "$PA/IrisLight.java" "        keepOpen(h, false);
        return Sequences.lightSend(h, n, boost) == n" "        keepOpen(h, false);
        if (h.lightLevel() == n) return PictureHold.SAME;
        return Sequences.lightSend(h, n, boost) == n"
mut il_store_trusted "$PA/IrisLight.java" "            return s != null && s.put(key, v) && s.get(key, 0) == v;" "            return s != null;"
mut il_iris_no_trigger "$PA/IrisLight.java" "        PictureChecks.irisSet(back);" ""
# the open level goes to the store before the iris opens (no flash above it), and the per mille names
mut il_open_order_gone "$PA/IrisLight.java" "        if (open(level)) dimBeforeOpening(h, before, boost);
" ""
mut il_open_order_after "$PA/IrisLight.java" "        if (!level(open) || n == 0 || open >= n) return;" "        if (!level(open) || n == 0 || open > n || open < n) return;"
mut il_open_order_over_top "$PA/IrisLight.java" "Sequences.lightSend(h, Math.min(open, top(before)), boost);" "Sequences.lightSend(h, n, boost);"
mut il_per_mille_gone "$PA/UnitLaserTables.java" "name = s.perMilleName(stop[1]);" "name = name == null ? \"\" : name;"
mut il_iris_trigger_open "$PA/PictureChecks.java" "IrisLight.holding() && IrisLight.narrow(iris)) schedule(l);" "IrisLight.holding()) schedule(l);"
mut il_iris_trigger_unset "$PA/X50AiPq.java" "        PictureChecks.checks(X50AiPq::holdCheck);" ""
mut il_hold_not_triggered "$PA/PictureChecks.java" "        return PictureHolds.on() || PictureHolds.threeD().active() || PictureHolds.rbe3d().active()
                || PictureHolds.frame3d().owes() || IrisLight.holding();" "        return PictureHolds.on() || PictureHolds.threeD().active() || PictureHolds.rbe3d().active()
                || PictureHolds.frame3d().owes();"
mut d3_hold_not_triggered "$PA/PictureChecks.java" "        return PictureHolds.on() || PictureHolds.threeD().active() || PictureHolds.rbe3d().active()
                || PictureHolds.frame3d().owes() || IrisLight.holding();" "        return PictureHolds.on() || PictureHolds.rbe3d().active()
                || PictureHolds.frame3d().owes() || IrisLight.holding();"
mut il_hold_trigger_any_event "$PA/PictureChecks.java" "        if (holding() && PictureHold.trigger(type, msg)) schedule(later);" "        if (holding()) schedule(later);"
mut il_wire_no_check "$PA/X50AiPq.java" "            logHold(\"iris light hold\", () -> IrisLight.check(g, StockLight.boost(App.bootModel())));" ""
mut il_wire_no_contrast "$PA/X50AiPq.java" "            logHold(\"contrast hold\", () -> PictureHolds.hold().checkAll(PictureHoldTable.table(g, g, g, g)));" ""
mut il_off_no_iris "$PA/IrisLight.java" "        if (sent || held && narrow(iris)) Sequences.irisSend(h, iris);" ""
mut il_off_no_open "$PA/IrisLight.java" "        boolean sent = putOpenBack(h, boost);" "        boolean sent = false;"
mut il_on_no_level "$PA/IrisLight.java" "        if (want) {
            check(h, boost);" "        if (want) {"
mut il_shown_stored "$PA/X50PictureRows.java" "                x.number(FeatureId.LAMP, IrisLight.shown(v));
" ""
mut il_option_unread "$PA/X50PictureRows.java" "        if (irisLight()) b.on(FeatureId.PICTURE_IRIS_LIGHT, IrisLight.on());" ""
mut il_store_unset "$P/App.java" "        IrisLight.use(picture);" ""
mut il_menu_free_dynamic "apps/core/lumen-menu/src/org/lumen/menu/IrisRule.java" "        return (F5_5.equals(iris) || F7.equals(iris)) && profile != null" "        return iris != null && profile != null"
mut il_menu_free_off "apps/core/lumen-menu/src/org/lumen/menu/IrisRule.java" " && \"on\".equals(now.get(FeatureId.PICTURE_IRIS_LIGHT))
                && now.top(FeatureId.LAMP) != null;" "
                && now.top(FeatureId.LAMP) != null;"
mut il_menu_free_no_top "apps/core/lumen-menu/src/org/lumen/menu/IrisRule.java" " && \"on\".equals(now.get(FeatureId.PICTURE_IRIS_LIGHT))
                && now.top(FeatureId.LAMP) != null;" " && \"on\".equals(now.get(FeatureId.PICTURE_IRIS_LIGHT));"
mut il_menu_top_ignored "apps/core/lumen-menu/src/org/lumen/menu/IrisRule.java" "        return t == null || t >= max ? max : Math.max(t, min);" "        return max;"
mut il_menu_boost_past_top "apps/core/lumen-menu/src/org/lumen/menu/IrisRule.java" "        return lampTop(now, min, max) >= max;" "        return true;"
mut il_menu_top_merge_lost "apps/core/lumen-menu/src/org/lumen/menu/MenuState.java" "        b.tops.putAll(part.tops);
" ""
mut il_menu_top_stale "apps/core/lumen-menu/src/org/lumen/menu/MenuState.java" "        tops.forEach((k, t) -> { if (!part.values.containsKey(k)) b.tops.put(k, t); });   // a new value: its own top" "        b.tops.putAll(tops);"

# the option Turn off DBLE in 3D (PictureHoldTable.look over org.lumen.aipq.ThreeDBlack, off = stock); the
# engine's own mutants are in vendors/xgimi/modules/lumen-aipq/test/mutate.py. The four the brief names: no restore, the wrong level
# restored, the hold re-enables DBLE in 3D, the 3D off recorded as the user's value (engine and family both). No mutant
# drops the 3D row from dble3d's guard: every X50 family model has the 3D row, so it is equivalent today.
P3=$PA/X50PictureRows.java
mut d3_row_never "$PH" "            s.add(FeatureId.PICTURE_DBLE_OFF_3D);" ""
mut d3_row_without_black "$PH" "        if (rows.contains(FeatureId.PICTURE_3D) && (rows.contains(FeatureId.PICTURE_DYNAMIC_BLACK)
                || rows.contains(FeatureId.PICTURE_DB_SWITCH))) {" "        if (rows.contains(FeatureId.PICTURE_3D)) {"
mut d3_use_no_engine "$PH" "        s3d = new ThreeDBlack(h, s);
" ""
mut d3_no_look_on_read "$P3" "        look3d(m);
    }" "    }"
mut d3_menu_not_reread "$P3" "        if (r == org.lumen.aipq.PictureHold.WRITTEN || a == org.lumen.aipq.PictureHold.WRITTEN
                || f == org.lumen.aipq.PictureHold.WRITTEN) host.menuChanged();" "        if (a == org.lumen.aipq.PictureHold.WRITTEN
                || f == org.lumen.aipq.PictureHold.WRITTEN) host.menuChanged();"
mut d3_option_row_read_off "$P3" "        if (dbleOff3dRow()) b.on(FeatureId.PICTURE_DBLE_OFF_3D, PictureHolds.threeD().on());" "        if (dbleOff3dRow()) b.on(FeatureId.PICTURE_DBLE_OFF_3D, false);"
mut d3_option_not_now "$P3" "                if (done && want) look3d(X50ThreeD.read(env.threeD));     // 3D on already: DBLE off now" ""
mut d3_chose_black_in_3d "$P3" "                if (done) PictureHolds.chose(PictureHoldTable.black(hal, env.pro, env.threeD));" "                if (done) PictureHolds.chose(PictureHoldTable.dble(hal, env.pro));"
mut d3_chose_page_in_3d "$PA/X50DynamicBlackRows.java" "PictureHolds.chose(PictureHoldTable.black(hal, env.pro, env.threeD));   // the held value" "PictureHolds.chose(PictureHoldTable.dble(hal, env.pro));   // the held value"
mut d3_watch_off_not_handed "$P/X50ThreeD.java" "                    if (!again) host.later(() -> halThread.execute(() -> ended.accept(read(hal))), READBACK_DELAY_MS);
" ""
mut d3_watch_vendor_end_not_handed "$P/X50ThreeD.java" "            } else if (now != null) {
                ended.accept(now);
            }" "            }"
mut d3_hold_in_3d "$PT" "        return d != null ? PictureHolds.threeD().held(d) : dble(h, pro);" "        return dble(h, pro);"
mut d3_table_without_3d "$PT" "        PictureHold.Field b = black(h, pro, td);" "        PictureHold.Field b = dble(h, pro);"
mut d3_in3d_never "$PT" "() -> td.format3d() != ThreeDHal.FORMAT_OFF" "() -> false"
mut d3_glasses_any_3d "$PT" "PictureHolds.threeD().look(m.glasses(), d)" "PictureHolds.threeD().look(m.on(), d)"
mut d3_key_no_input "$PT" "td::currentInputSource, h::pictureMode," "h::pictureMode,"
mut d3_trigger_no_look "$PA/X50AiPq.java" "            if (PictureHolds.threeD().active()) PictureHoldTable.look(X50ThreeD.read(g), g, g, g);
" ""

# the option Turn off rainbow reduction in 3D (PictureHoldTable.lookRbe over org.lumen.aipq.ThreeDBlack.antiRbe,
# the engine of Turn off DBLE in 3D, off = stock); the engine's own mutants are in lumen-aipq/test/mutate.py. No mutant
# drops its 3D read (PictureHoldTable.rbe3d's in3d): ThreeDBlack reads in3d only in held(), for the hold of Same contrast
# and DBLE everywhere, and the rainbow engine has no hold (ThreeDBlack.antiRbe), so the mutant is equivalent.
# Full frame to black (beta): the row of every MT9681 model (Mt9681Features.BASE), its read and its write (X50BlackFrame)
mut bf_row_never "$PA/Mt9681Features.java" "            FeatureId.PICTURE_BLACK_FRAME,
" ""
mut bf_read_always_off "$PA/X50PictureRows.java" "        if (blackFrameRow()) b.on(FeatureId.PICTURE_BLACK_FRAME, X50BlackFrame.on());" "        if (blackFrameRow()) b.on(FeatureId.PICTURE_BLACK_FRAME, false);"
mut bf_write_refused "$PA/X50PictureRows.java" "                return check(X50BlackFrame.option(onOff(value)));" "                return Result.refused(R_UNAVAILABLE, readNow());"
mut bf_write_ignores_store "$PA/X50BlackFrame.java" "        boolean done = sOption.set(on);" "        boolean done = true; sOption.set(on);"
mut vss_buffer_plain_heap "$PA/VssBuffer.java" "    static final long USAGE = 0x2L | 0x100L | 0x800L;" "    static final long USAGE = 0x2L | 0x100L;"
mut vss_buffer_cached_heap "$PA/VssBuffer.java" "    static final long USAGE = 0x2L | 0x100L | 0x800L;" "    static final long USAGE = 0x3L | 0x100L | 0x800L;"
mut vss_plain_heap_tried "$PA/VssBuffer.java" "        for (String h : PLAIN_HEAPS) if (h.equals(heap)) return true;" ""
mut vss_heap_exporter_first "$PA/VssBuffer.java" "        return name != null && !name.isEmpty() ? name : exp != null && !exp.isEmpty() ? exp : null;" "        return exp != null && !exp.isEmpty() ? exp : name;"
# Lumen Core's frames for the Store modules: ONE capture thread (FrameHub), each frame once per module, one
# pass of stats and lit, the capture closed with its last client; DBLE held per module (DbleLease), an the maintainer's priority
mut mc_lease_never_ends "$PD/dble/DbleLease.java" "        holders.entrySet().removeIf(e -> now - e.getValue() > LEASE_MS);" ""
mut mc_back_of_a_non_holder "$PD/dble/DbleLease.java" "        if (holders.remove(client) == null) return;              // held nothing: another module's hold stays" "        holders.clear();"
mut mc_back_while_others_hold "$PD/dble/DbleLease.java" "        if (off && holders.isEmpty()) {" "        if (off) {"
mut mc_owner_ignored "$PD/dble/DbleLease.java" "        if (owner != null && !owner.equals(client)) {" "        if (false) {"
mut mc_owner_never_set "$PD/dble/DbleLease.java" "        if (asOwner && owner == null) {" "        if (false) {"
mut mc_owner_keeps_switchers "$PD/dble/DbleLease.java" "            holders.keySet().removeIf(c -> !c.equals(client));      // the switchers learn busy at their next call" ""
mut mc_renewal_sends_again "$PD/dble/DbleLease.java" "        if (!off) {
            off = true;" "        if (true) {
            off = true;"
mut mc_dble_untimed "$PD/dble/DbleLease.java" "        dbleMs = (int) Math.max(0, clock.getAsLong() - t);" ""
mut mc_gone_keeps_hold "$PA/X50ModuleCaps.java" "    void dbleGone(Object client) { dble.back(client); }" "    void dbleGone(Object client) { }"
mut mc_owner_arg_lost "$PA/X50ModuleCaps.java" "arg(args, \"owner\", 0) == 1" "arg(args, \"owner\", 0) == 2"
mut mc_level_luma "$PA/X50ModuleCaps.java" "                r.put(\"level\", f == null ? -1 : f.stats.peak);" "                r.put(\"level\", f == null ? -1 : f.stats.bright(5));"
mut mc_peak_luma "$PA/X50ModuleCaps.java" "                r.put(\"peak\", s.peak);" "                r.put(\"peak\", s.bright(5));"
mut mc_white_lost "$PA/X50ModuleCaps.java" "                r.put(\"white\", s.white);" ""
mut mc_info_no_strength "$PA/X50ModuleCaps.java" "                r.put(\"dble_level\", strength.get());" ""
mut mc_dble_no_strength "$PA/X50ModuleCaps.java" "        r.put(\"dble_level\", strength.get());" ""
mut mc_lit_no_renew "$PA/X50ModuleCaps.java" "                r.put(\"user_off\", userOff.getAsBoolean());
                if (f != null) {
                    frameKeys(r, f);
                    renew.accept(client);" "                r.put(\"user_off\", userOff.getAsBoolean());
                if (f != null) {
                    frameKeys(r, f);"
mut fh_frame_twice "$PD/frames/FrameHub.java" "        if (f.seq <= (after >= 0 ? after : c.seen.get())) return false;" "        if (after >= 0 && f.seq <= after) return false;"
mut fh_after_ignored "$PD/frames/FrameHub.java" "(after >= 0 ? after : c.seen.get())" "c.seen.get()"
mut fh_after_arg_lost "$PA/X50ModuleCaps.java" "        Object v = args == null ? null : args.get(\"after\");" "        Object v = null;"
mut fh_seen_not_kept "$PD/frames/FrameHub.java" "        c.seen.accumulateAndGet(f.seq, Math::max);" ""
mut fh_lit_level_ignored "$PD/frames/FrameHub.java" "f -> f.lit != FrameStats.NO_LIT && f.litAsk == ask" "f -> f.lit != FrameStats.NO_LIT"
mut fh_close_with_clients_left "$PD/frames/FrameHub.java" "            if (clients.isEmpty()) {
                running = false;" "            if (true) {
                running = false;"
mut fh_idle_client_kept "$PD/frames/FrameHub.java" "            clients.entrySet().removeIf(e -> now - e.getValue().at > LEASE_MS);" ""
mut fh_seq_not_counted "$PD/frames/FrameHub.java" "new Frame(++seq," "new Frame(seq,"
mut fh_capture_time_lost "$PD/frames/FrameHub.java" "(int) Math.max(0, t1 - t0)" "0"
mut fh_stats_never_dropped "$PD/frames/FrameHub.java" "        if (clients.values().stream().noneMatch(c -> c.stats)) bar = -1;" ""
mut fh_thread_started_twice "$PD/frames/FrameHub.java" "        if (!running) {
            running = true;" "        if (true) {
            running = true;"
mut ds_no_cache "$PD/dble/DbleStrength.java" "        if (at != Long.MIN_VALUE && now - at < CACHE_MS) return last;" ""
mut ds_row_any_high "$PD/dble/DbleStrength.java" "last = row.level() == LEVEL_HIGH ? HIGH : LOW;" "last = row.level() >= LEVEL_LOW ? HIGH : LOW;"
mut ds_type_ignored "$PD/dble/DbleStrength.java" "        if (value(ini, \"type\") != TYPE_LEVELS) return UNKNOWN;" ""
mut ds_comment_kept "$PD/dble/DbleStrength.java" "String l = (hash >= 0 ? line.substring(0, hash) : line).trim();" "String l = line.trim();"
mut ds_low_as_high "$PD/dble/DbleStrength.java" "return f == LEVEL_HIGH ? HIGH : f == LEVEL_LOW ? LOW : UNKNOWN;" "return f == LEVEL_HIGH ? HIGH : f == LEVEL_LOW ? HIGH : UNKNOWN;"
# the vendor's DBLE switch under the lease (DbleSwitch): the user's state marked once, back as it was; Dynamic laser's
# pause on DBLE: only a DBLE the USER turned on against a hold, kept while it stays on (no fight); a DBLE the vendor
# re-applied under a hold (signal or picture mode change) is no pause and goes off again (the beta34 latch)
mut sw_mark_overwritten "$PD/dble/DbleSwitch.java" "                if (m.get().isEmpty()) m.set(on ? \"1\" : \"0\");" "                m.set(on ? \"1\" : \"0\");"
mut sw_off_not_sent "$PD/dble/DbleSwitch.java" "                if (on) v.set(false);" ""
mut sw_back_not_sent "$PD/dble/DbleSwitch.java" "                if (\"1\".equals(m.get())) v.set(true);" ""
mut sw_mark_kept "$PD/dble/DbleSwitch.java" "                m.set(\"\");" ""
mut dl_pause_vendor_reapply "$PD/dble/DbleSwitch.java" "            return held ? Check.RESTORED : Check.FREE;" "            return held ? Check.PAUSE : Check.FREE;"
mut dl_pause_user_ignored "$PD/dble/DbleSwitch.java" "            userOn = held && on;" "            userOn = false;"
mut dl_pause_never_ends "$PD/dble/DbleSwitch.java" "                if (!held) userOn = false;" ""
mut dl_pause_kept_at_start "$PD/dble/DbleSwitch.java" "            mark = m;
            userOn = false;" "            mark = m;"
mut sw_user_choice_lost "$PD/dble/DbleSwitch.java" "            if (held) m.set(on ? \"1\" : \"0\");" ""
mut sw_retake_not_sent "$PD/dble/DbleSwitch.java" "                m.set(\"1\");
                v.set(false);" "                m.set(\"1\");"
mut sw_retake_mark_kept "$PD/dble/DbleSwitch.java" "                m.set(\"1\");
                v.set(false);" "                v.set(false);"
mut sw_retake_fights_user "$PD/dble/DbleSwitch.java" "if (m.get().isEmpty() || userOn || !v.on()) return;" "if (m.get().isEmpty() || !v.on()) return;"
mut bf_start_resets_user_choice "$PA/X50BlackFrame.java" "    static void use(PictureHold.Store store) { sOption = new BlackFrame.Option(store); }" "    static void use(PictureHold.Store store) { sOption = new BlackFrame.Option(store); sOption.set(false); }"
# Dynamic laser (beta): the row of every MT9681 model (Mt9681Features.BASE), its read and its write (X50DynamicLight)
mut dl_row_never "$PA/Mt9681Features.java" "            FeatureId.PICTURE_DYNAMIC_LIGHT};" "            };"
mut dl_read_always_off "$PA/X50PictureRows.java" "        if (dynamicLightRow()) b.put(FeatureId.PICTURE_DYNAMIC_LIGHT, X50DynamicLight.token());" "        if (dynamicLightRow()) b.put(FeatureId.PICTURE_DYNAMIC_LIGHT, X50DynamicLight.OFF);"
mut dl_write_refused "$PA/X50PictureRows.java" "                return check(X50DynamicLight.option(v));" "                return Result.refused(R_UNAVAILABLE, readNow());"
mut dl_unknown_is_off "$PA/X50PictureRows.java" "                if (v < 0) throw new IllegalArgumentException(\"dynamic laser \" + value);" "                if (v < 0) v = 0;"
mut dl_token_shifted "$PA/X50DynamicLight.java" "        for (int i = 0; i < sTuning.presets.size(); i++) if (sTuning.presets.get(i).name.equals(token)) return i + 1;" "        for (int i = 0; i < sTuning.presets.size(); i++) if (sTuning.presets.get(i).name.equals(token)) return i;"
mut dl_read_first_preset "$PA/X50DynamicLight.java" "        DynamicLight.Preset p = sTuning.preset(value());" "        DynamicLight.Preset p = sTuning.preset(value() == 0 ? 0 : 1);"
mut dl_write_ignores_store "$PA/X50DynamicLight.java" "        boolean done = sOption.set(v);" "        boolean done = true; sOption.set(v);"
# Dynamic laser as a Lumen Store module (org.lumen.module.dynamiclight): row, menu availability and rule only while Core
# reports the module (X50DynamicLight.served, TitanUxTest.dynamicLightModule)
mut dlm_row_without_module "$PA/X50PictureRows.java" "return features.contains(FeatureId.PICTURE_DYNAMIC_LIGHT) && X50DynamicLight.served(); }" "return features.contains(FeatureId.PICTURE_DYNAMIC_LIGHT); }"
mut dlm_available_always "$PA/Mt9681Features.java" "        return f != FeatureId.PICTURE_DYNAMIC_LIGHT || X50DynamicLight.served();" "        return true;"
mut dlm_available_never "$PA/Mt9681Features.java" "        return f != FeatureId.PICTURE_DYNAMIC_LIGHT || X50DynamicLight.served();" "        return f != FeatureId.PICTURE_DYNAMIC_LIGHT;"
mut dlm_runs_without_module "$PA/X50DynamicLight.java" "        return sServed && sTuning.preset(sOption.get()) != null;" "        return sTuning.preset(sOption.get()) != null;"
mut dlm_served_ignored "$PA/X50DynamicLight.java" "        sServed = on;" "        sServed = true;"
# Full frame to black as a Lumen Store module (org.lumen.module.blackframe): row, menu availability and session only
# while Core reports the module (X50BlackFrame.served, TitanUxTest.blackFrameModule)
mut bfm_row_without_module "$PA/X50PictureRows.java" "return features.contains(FeatureId.PICTURE_BLACK_FRAME) && X50BlackFrame.served(); }" "return features.contains(FeatureId.PICTURE_BLACK_FRAME); }"
mut bfm_available_always "$PA/Mt9681Features.java" "        if (f == FeatureId.PICTURE_BLACK_FRAME) return X50BlackFrame.served();" ""
mut bfm_available_never "$PA/Mt9681Features.java" "        if (f == FeatureId.PICTURE_BLACK_FRAME) return X50BlackFrame.served();" "        if (f == FeatureId.PICTURE_BLACK_FRAME) return false;"
mut bfm_runs_without_module "$PA/X50BlackFrame.java" "    static boolean runs() { return sServed && sOption.on(); }" "    static boolean runs() { return sOption.on(); }"
mut bfm_served_ignored "$PA/X50BlackFrame.java" "        sKnown = true;
        sServed = on;" "        sKnown = true;
        sServed = true;"
mut bfm_gone_keeps_running "$PA/X50BlackFrame.java" "        if (!on) r.stop(true);
        else if (sOption.on() && sAwake) r.start();" "        if (!on) { }
        else if (sOption.on() && sAwake) r.start();"
mut bfm_gone_no_relight "$PA/X50BlackFrame.java" "        if (!on) r.stop(true);
        else if (sOption.on() && sAwake) r.start();" "        if (!on) r.stop(false);
        else if (sOption.on() && sAwake) r.start();"
mut bfm_back_not_started "$PA/X50BlackFrame.java" "        else if (sOption.on() && sAwake) r.start();" "        else if (false) r.start();"
mut bfm_back_ignores_choice "$PA/X50BlackFrame.java" "        else if (sOption.on() && sAwake) r.start();" "        else if (sAwake) r.start();"
mut bfm_install_unserved "$PA/X50BlackFrame.java" "        if (runs() && sAwake) run.start();" "        if (sOption.on() && sAwake) run.start();"
mut bfm_wake_unserved "$PA/X50BlackFrame.java" "        if (runs()) r.start();" "        if (sOption.on()) r.start();"
mut bfm_option_unserved "$PA/X50BlackFrame.java" "            else if (sAwake && sServed) r.start();" "            else if (sAwake) r.start();"
mut r3_row_never "$PH" "            s.add(FeatureId.PICTURE_ANTI_RBE_OFF_3D);" ""
mut r3_row_without_rbe "$PH" "        if (rows.contains(FeatureId.PICTURE_3D) && rows.contains(FeatureId.PICTURE_ANTI_RBE)) {" "        if (rows.contains(FeatureId.PICTURE_3D)) {"
mut r3_use_no_engine "$PH" "        sRbe3d = ThreeDBlack.antiRbe(s);
" ""
mut r3_use_dble_engine "$PH" "    static ThreeDBlack rbe3d() { return sRbe3d; }" "    static ThreeDBlack rbe3d() { return s3d; }"
mut r3_no_look_on_read "$P3" "        int a = PictureHoldTable.lookRbe(m, hal, env.picture, env.pro, env.threeD);" "        int a = org.lumen.aipq.PictureHold.SKIPPED;"
mut r3_menu_not_reread "$P3" "        if (r == org.lumen.aipq.PictureHold.WRITTEN || a == org.lumen.aipq.PictureHold.WRITTEN
                || f == org.lumen.aipq.PictureHold.WRITTEN) host.menuChanged();" "        if (r == org.lumen.aipq.PictureHold.WRITTEN
                || f == org.lumen.aipq.PictureHold.WRITTEN) host.menuChanged();"
mut r3_option_row_read_off "$P3" "        if (rbeOff3dRow()) b.on(FeatureId.PICTURE_ANTI_RBE_OFF_3D, PictureHolds.rbe3d().on());" "        if (rbeOff3dRow()) b.on(FeatureId.PICTURE_ANTI_RBE_OFF_3D, false);"
mut r3_option_not_now "$P3" "                if (done && want) look3d(X50ThreeD.read(env.threeD));     // 3D on already: the rainbow reduction off now" ""
mut r3_option_any_model "$P3" "                if (!rbeOff3dRow() || !threeD()) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                boolean done = PictureHolds.rbe3d()" "                boolean want = onOff(value);
                boolean done = PictureHolds.rbe3d()"
mut r3_hold_not_triggered "$PA/PictureChecks.java" "PictureHolds.threeD().active() || PictureHolds.rbe3d().active()" "PictureHolds.threeD().active()"
mut r3_trigger_no_look "$PA/X50AiPq.java" "            if (PictureHolds.rbe3d().active()) logHold(\"rainbow reduction in 3d\", () -> PictureHoldTable.lookRbe(X50ThreeD.read(g), g, g, g, g));
" ""
mut r3_glasses_any_3d "$PT" "PictureHolds.rbe3d().look(m.glasses(), r)" "PictureHolds.rbe3d().look(m.on(), r)"
mut r3_mode_not_kept "$PT" "                : new PictureHold.Field(RBE, () -> true, sw, new PictureHold.Part(p::antiRbeMode, p::antiRbeModeSet,
                        PictureHal.RBE_STANDARD, PictureHal.RBE_ENHANCED));" "                : new PictureHold.Field(RBE, () -> true, sw);"
mut r3_black_not_kept "$PT" "        Keep.across(h::dynamicBlack, v -> Sequences.dynamicBlackSet(h, v == 1), rbe);" "        rbe.run();"
mut r3_black_any_mode "$PT" "        if (dble(h, pro) == null || !PictureHolds.video(pro.hdrType()) || !Sequences.dynamicBlackAllowed(h.pictureMode())) {" "        if (dble(h, pro) == null) {"
mut r3_temp_not_kept "$PT" "        Keep.Action rbe = () -> antiRbeWrite(h, p, pro, on);" "        Keep.Action rbe = () -> PictureSequences.antiRbeSet(p, on);"

# the option Turn off Original frame rate in 3D (org.lumen.aipq.ThreeDOriginalFrame over
# PictureSequences.frame3d, off = stock); the engine's own mutants are in vendors/xgimi/modules/lumen-aipq/test/mutate.py
mut of_row_never "$PA/Mt9681Features.java" "        s.add(FeatureId.PICTURE_NATIVE_FPS_OFF_3D);" ""
mut of_row_without_original "$PA/Mt9681Features.java" "        if (!ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(bootModel)) || !rows.contains(FeatureId.PICTURE_3D)" "        if (!rows.contains(FeatureId.PICTURE_3D)"
mut of_row_without_3d "$PA/Mt9681Features.java" "        if (!ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(bootModel)) || !rows.contains(FeatureId.PICTURE_3D)" "        if (!ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(bootModel))"
mut of_titan_not_original "$P/ModelMenu.java" "java.util.EnumSet.of(X50, TITAN, RS30)" "java.util.EnumSet.of(X50, RS30)"
mut of_use_no_engine "$PH" "        sFrame = new ThreeDOriginalFrame(s);
" ""
mut of_not_before_3d "$P3" "                boolean frame = m != ThreeDMode.OFF && frameOff3dRow() && PictureHolds.frame3d().on();" "                boolean frame = false;"
mut of_glasses_only "$P3" "                boolean frame = m != ThreeDMode.OFF && frameOff3dRow() && PictureHolds.frame3d().on();" "                boolean frame = m.glasses() && frameOff3dRow() && PictureHolds.frame3d().on();"
mut of_failed_off_sent "$P3" "                    return Result.failed(null);
                }
                boolean sent" "                }
                boolean sent"
mut of_unsent_kept "$P3" "                if (!sent && frame) look3d(X50ThreeD.read(env.threeD));   // no 3D: the original frame back at once
" ""
mut of_no_look_on_read "$P3" "        int f = PictureHoldTable.lookFrame(m, env.picture);" "        int f = org.lumen.aipq.PictureHold.SKIPPED;"
mut of_menu_not_reread "$P3" "        if (r == org.lumen.aipq.PictureHold.WRITTEN || a == org.lumen.aipq.PictureHold.WRITTEN
                || f == org.lumen.aipq.PictureHold.WRITTEN) host.menuChanged();" "        if (r == org.lumen.aipq.PictureHold.WRITTEN || a == org.lumen.aipq.PictureHold.WRITTEN) host.menuChanged();"
mut of_option_row_read_off "$P3" "        if (frameOff3dRow()) b.on(FeatureId.PICTURE_NATIVE_FPS_OFF_3D, PictureHolds.frame3d().on());" "        if (frameOff3dRow()) b.on(FeatureId.PICTURE_NATIVE_FPS_OFF_3D, false);"
mut of_option_not_stored "$P3" "                return check(PictureHolds.frame3d().option(onOff(value)));" "                return check(true);"
mut of_trigger_no_look "$PA/X50AiPq.java" "            if (PictureHolds.frame3d().owes()) logHold(\"original frame in 3d\", () -> PictureHoldTable.lookFrame(X50ThreeD.read(g), g));
" ""
mut of_owed_no_checks "$PA/PictureChecks.java" " || PictureHolds.frame3d().owes()" ""
mut of_off_to_original "$PA/PictureSequences.java" "        }, PictureHal.MEMC_OFF, MEMC_ORIGINAL, () -> highFrameRate(h));" "        }, PictureHal.MEMC_MAX, MEMC_ORIGINAL, () -> highFrameRate(h));"
mut of_back_by_memc "$PA/PictureSequences.java" "            if (v == MEMC_ORIGINAL) originalSet(h);" "            if (v == MEMC_ORIGINAL) memcSet(h, PictureHal.MEMC_MAX);"
mut of_back_over_120 "$PA/PictureSequences.java" "MEMC_ORIGINAL, () -> highFrameRate(h));" "MEMC_ORIGINAL, () -> false);"
# the original frame on every firmware where the model's stock row has it; the stock timing step
# setOutputTiming(6) after 160(0, 1) where the unit's feature real_cinema_mode is off (RealCinema.timingStep, TITAN v1.2.99)
mut of_memc_original_not_refused "$P3" "                if (!originalFrame()) return Result.refused(R_UNAVAILABLE, readNow());   // not offered on this unit" ""
mut oft_offered_by_feature "$P3" "    private boolean originalFrame() { return env.menu.originalFrame(); }" "    private boolean originalFrame() { return env.menu.originalFrame() && !RealCinema.timingStep(env.bootModel); }"
mut oft_row_by_feature "$PA/Mt9681Features.java" "        if (!ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(bootModel)) || !rows.contains(FeatureId.PICTURE_3D)" "        if (!ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(bootModel)) || RealCinema.timingStep(bootModel) || !rows.contains(FeatureId.PICTURE_3D)"
mut oft_game_rows_by_feature "$PA/X50GameFrame.java" "        return Mt9681Features.featuresOf(bootModel);" "        return RealCinema.on(bootModel) ? Mt9681Features.featuresOf(bootModel) : java.util.Collections.emptySet();"
mut oft_step_never "$PA/PictureSequences.java" "        if (!h.originalTimingStep()) return true;" "        if (true) return true;"
mut oft_step_always "$PA/PictureSequences.java" "        if (!h.originalTimingStep()) return true;" ""
mut oft_step_before_160 "$PA/PictureSequences.java" "        h.fdBoostOn();
        if (!h.originalTimingStep()) return true;
        try {
            return h.outputTimingDefault();" "        if (!h.originalTimingStep()) { h.fdBoostOn(); return true; }
        try {
            boolean t = h.outputTimingDefault();
            h.fdBoostOn();
            return t;"
mut oft_refusal_ignored "$PA/PictureSequences.java" "            return h.outputTimingDefault();" "            h.outputTimingDefault();
            return true;"
mut oft_failure_thrown "$PA/PictureSequences.java" "        } catch (Exception e) {
            return false;
        }
    }

    /** {@link #originalWrite}" "        }
    }

    /** {@link #originalWrite}"
mut oft_frame3d_no_step "$PA/PictureSequences.java" "            if (v == MEMC_ORIGINAL) originalSet(h);" "            if (v == MEMC_ORIGINAL) { h.fdBoostOn(); memcRead(h); }"
mut oft_timing_value "$PA/PictureSequences.java" "    static final int TIMING_DEFAULT = 6;" "    static final int TIMING_DEFAULT = 4;"
mut oft_imax_value "$PA/PictureSequences.java" "    static final int IMAX_NOTE = 0;" "    static final int IMAX_NOTE = 1;"
mut oft_imax_inverted "$PA/PictureSequences.java" "            return h.imaxType() == IMAX_NOTE;" "            return h.imaxType() != IMAX_NOTE;"
mut oft_toast_dropped "$P3" "        if (timed) return Result.done(readNow());" "        if (true) return Result.done(readNow());"
mut oft_toast_swapped "$P3" "PictureSequences.timingImaxNote(p) ? R_ORIGINAL_IMAX : R_ORIGINAL_VIDEO" "PictureSequences.timingImaxNote(p) ? R_ORIGINAL_VIDEO : R_ORIGINAL_IMAX"
mut oft_original_not_read_back "$P3" "        if (PictureSequences.memcRead(p) != PictureSequences.MEMC_ORIGINAL) return Result.failed(readNow());" ""
mut oft_capability_feature_only "$PA/RealCinema.java" "        return model != null && ModelMenu.of(model).originalFrame() && !on(model);" "        return model != null && !on(model);"
mut oft_capability_inverted "$PA/RealCinema.java" "        return model != null && ModelMenu.of(model).originalFrame() && !on(model);" "        return model != null && ModelMenu.of(model).originalFrame() && on(model);"
mut oft_gmpf_unguarded "$PA/Gmpf.java" "        if (!originalTimingStep()) throw new IllegalStateException(what + " "        if (false) throw new IllegalStateException(what + "
mut oft_gmpf_any_model "$PA/Gmpf.java" "timingStep = t = RealCinema.timingStep(App.bootModel());" "timingStep = t = true;"
mut oft_gmpf_other_value "$PA/Gmpf.java" "p -> p.writeInt(PictureSequences.TIMING_DEFAULT), Parcel::readBoolean)" "p -> p.writeInt(4), Parcel::readBoolean)"
mut oft_allow_any_timing "devices/g0111/research/allowed_lumenprojector.tsv" "setOutputTiming	boolean(int)	args:6	" "setOutputTiming	boolean(int)	args:0..11	"
mut of_feature_any_value "$PA/RealCinema.java" "            return \"1\".equals(line.substring(v + 7, e));" "            return true;"
mut of_feature_comment "$PA/RealCinema.java" "            if (i < 0 || line.trim().startsWith(\"<!--\")) continue;" "            if (i < 0) continue;"
mut of_feature_last_line "$PA/RealCinema.java" "            return \"1\".equals(line.substring(v + 7, e));" "            if (\"1\".equals(line.substring(v + 7, e))) return true;"
mut of_feature_other_model "$PA/RealCinema.java" "        return model != null && value(sXml.apply(model));" "        return model != null && value(sXml.apply(\"G0111\"));"
# Allow original frame rate in game mode (org.lumen.aipq.GameOriginalFrame, X50GameFrame; TitanUxTest.frameGame)
PG=$PA/X50GameFrame.java
PD=$PA/X50HdmiRows.java
mut ofg_row_never "$PA/Mt9681Features.java" "        s.add(FeatureId.GAME_NATIVE_FPS);" ""
mut ofg_row_without_original "$PA/Mt9681Features.java" "        if (!ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(bootModel)) || !rows.contains(FeatureId.GAME_MODE)" "        if (!rows.contains(FeatureId.GAME_MODE)"
mut ofg_row_without_game "$PA/Mt9681Features.java" "        if (!ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(bootModel)) || !rows.contains(FeatureId.GAME_MODE)" "        if (!ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(bootModel))"
# the motion row clause (two lines: the same line stands in withFrameOff3d)
mut ofg_row_without_memc "$PA/Mt9681Features.java" "!rows.contains(FeatureId.GAME_MODE)
                || !rows.contains(FeatureId.PICTURE_MEMC)) {" "!rows.contains(FeatureId.GAME_MODE)) {"
mut ofg_use_no_engine "$PH" "        sGame = new GameOriginalFrame(s);" ""
mut ofg_option_row_read_off "$PD" "        if (frameGameRow()) b.on(FeatureId.GAME_NATIVE_FPS, PictureHolds.frameGame().on());" "        if (frameGameRow()) b.on(FeatureId.GAME_NATIVE_FPS, false);"
mut ofg_option_not_stored "$PD" "                boolean done = PictureHolds.frameGame().option(onOff(value));" "                boolean done = true;"
mut ofg_option_no_look "$PD" "                if (done) X50GameFrame.look(hdmi, env.pro, env.picture, features);   // game mode on now: kept or given back" ""
mut ofg_option_without_row "$PD" "                if (!frameGameRow()) return Result.refused(R_UNAVAILABLE, readNow());" ""
mut ofg_no_look_before_game_row "$PD" "                if (frameGameRow()) X50GameFrame.look(hdmi, env.pro, env.picture, features);   // the user's value first" ""
mut ofg_look_without_row "$PG" " || !rows.contains(FeatureId.GAME_NATIVE_FPS)) return \"kept: no row\";" ") return \"kept: no row\";"
mut ofg_reads_while_off "$PG" "        if (!e.busy()) return \"kept: option off\";" ""
mut ofg_any_input "$PG" "        if (!AudioRules.isHdmi(src)) return null;" ""
mut ofg_one_hdr "$PG" "pro == null ? PictureHolds.SDR : pro.hdrType()" "PictureHolds.SDR"
mut ofg_never_in_game "$PG" "            boolean game = GamePicture.running(hdmi.gameProp());" "            boolean game = false;"
mut ofg_always_in_game "$PG" "            boolean game = GamePicture.running(hdmi.gameProp());" "            boolean game = true;"

# x50-1338-menu: the v1.3.38 rows (dynamic black page, subtitle masks, signal colour space) and their firmware gate
mut fw1338_guard_no_hash "$PA/Gmpf.java" "        if (!f.on(h)) throw new IllegalStateException(what + \" refused: gmpf hash \" + h + \" has no \" + f);" ""
mut fw1338_guard_level_dropped "$PA/Gmpf.java" "        firmwareGuard(FeatureId.PICTURE_DB_LEVEL, GmpfFirmware.DYNAMIC_BLACK_LEVEL, GmpfIface.DISPLAY, \"dynamicBlackLevelSet\");" ""
mut fw1338_guard_reset_dropped "$PA/Gmpf.java" "        firmwareGuard(FeatureId.PICTURE_DB_RESET, GmpfFirmware.SUBTITLE_MASK, GmpfIface.DISPLAY, \"subtitleMaskReset\");" ""
mut fw1338_guard_space_dropped "$PA/Gmpf.java" "        firmwareGuard(null, GmpfFirmware.HDMI_COLOR_SPACE, GmpfIface.TV, \"hdmiColorSpace\");    // a signal panel read" ""
# one more gmpf hash has the colour space line (stock xhplayer reads it there)
mut colorspace_line_hash_dropped "$H/GmpfFirmware.java" ", GmpfHash.V1_3A8AA5E6)," "),"
mut fw1338_rows_everywhere "$PA/X50FirmwareRows.java" "            return fw != null && (dynamicBlack(f) && !black || !fw.offered(rule, firmware));" "            return fw != null && dynamicBlack(f) && !black;"
mut fw1338_rows_without_black "$PA/X50FirmwareRows.java" "            return fw != null && (dynamicBlack(f) && !black || !fw.offered(rule, firmware));" "            return fw != null && !fw.offered(rule, firmware);"
mut fw1338_menu_no_firmware "$PA/Mt9681Features.java" "        this.features = unitIrisLight(featuresOf(bootModel, firmware), bootModel);" "        this.features = unitIrisLight(featuresOf(bootModel), bootModel);"
mut fw1338_level_swapped "$PA/X50DynamicBlackRows.java" "    static String levelToken(int v) { return v == Hal.DYNAMIC_BLACK_HIGH ? HIGH : LOW; }" "    static String levelToken(int v) { return v == Hal.DYNAMIC_BLACK_HIGH ? LOW : HIGH; }"
mut fw1338_level_no_readback "$PA/X50DynamicBlackRows.java" "                boolean done = levelValue(levelToken(hal.dynamicBlackLevel())) == v;" "                boolean done = true;"
mut fw1338_reset_while_off "$PA/X50DynamicBlackRows.java" "                if (!Sequences.dynamicBlackOn(hal.dynamicBlack())) return Result.refused(R_DB_OFF, readNow());" ""
mut fw1338_reset_answer_ignored "$PA/X50DynamicBlackRows.java" "                return check(hal.subtitleMaskReset() == 0);" "                hal.subtitleMaskReset(); return check(true);"

# x50-1338-menu2: the colour uniformity adjustment (ColorUniformity, ColorUniformityEditor, its firmware row and guard)
mut cu_guard_dropped "$PA/Gmpf.java" "        firmwareGuard(FeatureId.KEYSTONE_COLOR_UNIFORMITY, GmpfFirmware.COLOR_UNIFORMITY, GmpfIface.DISPLAY, what);" ""
mut cu_info_unguarded "$PA/Gmpf.java" "        uniformityGuard(\"uniformityInfo\");" ""
mut cu_firmware_none "$PA/X50FirmwareRows.java" "                return GmpfFirmware.COLOR_UNIFORMITY;" "                return null;"
mut cu_rows_need_black "$PA/X50FirmwareRows.java" "            return fw != null && (dynamicBlack(f) && !black || !fw.offered(rule, firmware));" "            return fw != null && (!black || !fw.offered(rule, firmware));"
mut cu_grid_stride "$P/ColorUniformity.java" "            int r = i / STRIDE, c = i % STRIDE;" "            int r = i / cols(mode), c = i % cols(mode);"
mut cu_unused_not_zero "$P/ColorUniformity.java" "values[r * cols(mode) + c] : new int[3];" "values[r * cols(mode) + c] : new int[]{1023, 1023, 1023};"
mut cu_no_clamp "$P/ColorUniformity.java" "        n[channel] = clamp(rgb[channel] + delta, range);" "        n[channel] = rgb[channel] + delta;"
mut cu_panel_never_top "$P/ColorUniformity.java" "        return l < 1332f && l + w > 588f && t < 1040f && t + h > 758f;" "        return false;"
mut cu_no_tail_skip "$P/ColorUniformity.java" "            while (read < mark + size) next();" ""
mut cu_mode_basic_only "$P/ColorUniformity.java" "        return hardwareMode == PROFESSIONAL ? PROFESSIONAL : BASIC;" "        return BASIC;"
mut cu_corners_full_size "$P/ColorUniformity.java" "        int w = width - 1, h = height - 1;" "        int w = width, h = height;"
mut cu_no_grid_fallback "$P/ColorUniformityEditor.java" "        if (!saved) {" "        if (false) {"
mut cu_switch_no_confirm "$P/ColorUniformityEditor.java" "        if (hasUserData) return CONFIRM;" ""
mut cu_reset_all_scope "$P/ColorUniformityEditor.java" "            r = hal.uniformityReset(mode, ColorUniformity.RESET_CURRENT);" "            r = hal.uniformityReset(mode, 1);"
mut cu_unsupported_opens "$P/ColorUniformityEditor.java" "            return i != null && i[0] == 0 && i[1] != 0 ? i : null;" "            return i;"
mut cu_keystone_result_ignored "$P/ColorUniformityEditor.java" "            if (a != null && a[0]) return a[1];" "            if (a != null) return a[1];"
mut cu_reset_failure_no_user "$P/ColorUniformityEditor.java" "            hasUserData = true;" "            hasUserData = false;"
mut fw1338_not_greyed "$PA/X50DynamicBlackRows.java" "            if (!on) for (FeatureId f : OFF_GREYED) if (features.contains(f)) x.disable(f);" ""
mut fw1338_switch_no_mode_rule "$PA/X50DynamicBlackRows.java" "                if (!Sequences.dynamicBlackAllowed(mode)) return Result.refused(Menu.dynamicBlackBlockedKey(mode), readNow());" ""
mut fw1338_mask_no_margin "$P/SubtitleMask.java" "            return new int[]{clamp(x1, MARGIN, x2 - MIN), y1, x2, clamp(y2, y1 + MIN, HALF)};" "            return new int[]{clamp(x1, 0, x2 - MIN), y1, x2, clamp(y2, y1 + MIN, HALF)};"
mut fw1338_mask_top_half "$P/SubtitleMask.java" "            return new int[]{clamp(x1, MARGIN, x2 - MIN), y1, x2, clamp(y2, y1 + MIN, HALF)};" "            return new int[]{clamp(x1, MARGIN, x2 - MIN), y1, x2, clamp(y2, y1 + MIN, HEIGHT)};"
mut fw1338_mask_bottom_edge "$P/SubtitleMask.java" "        return new int[]{x1, clamp(y1, HALF, y2 - MIN), clamp(x2, x1 + MIN, WIDTH - MARGIN), y2};" "        return new int[]{x1, clamp(y1, HALF, y2 - MIN), clamp(x2, x1 + MIN, WIDTH), y2};"
mut fw1338_mask_move_band "$P/SubtitleMask.java" "        return region == TOP ? new int[]{MARGIN, HALF} : new int[]{HALF, HEIGHT - MARGIN};" "        return new int[]{MARGIN, HEIGHT - MARGIN};"
mut fw1338_mask_words_unclamped "$P/SubtitleMask.java" "        return new int[]{region, POINTS, 1, POINT_BYTES, clamp(r[0], 0, WIDTH), clamp(r[1], 0, HEIGHT)," "        return new int[]{region, POINTS, 1, POINT_BYTES, r[0], clamp(r[1], 0, HEIGHT),"
mut fw1338_allow_no_fw "devices/g0111/research/allowed_lumenprojector.tsv" "args:0|1,2,1,12,0..1920,0..1080,1,12,0..1920,0..1080	fw:aidl_codes_v1338.tsv	" "args:0|1,2,1,12,0..1920,0..1080,1,12,0..1920,0..1080	"
mut fw1338_firmware_any "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfFirmware.java" "        return rule != null && on(rule.hashOn(fw));" "        return rule != null;"
mut fw1338_hashon_base "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HashRule.java" "        for (int i = 0; i < hash.length; i++) if (firmware[i].equals(f)) return hash[i];" ""
# x50-dble-mask-fix: one dynamic black switch on v1.3.38 (stock hides the picture settings row where the page shows) and
# the subtitle mask editor's keys (BACK leaves from every state, the keys it does not take go on)
mut dbm_old_row_kept "$PA/X50FirmwareRows.java" "        if (s.contains(FeatureId.PICTURE_DB_PAGE)) s.remove(FeatureId.PICTURE_DYNAMIC_BLACK);" ""
mut dbm_old_row_always_gone "$PA/X50FirmwareRows.java" "        if (s.contains(FeatureId.PICTURE_DB_PAGE)) s.remove(FeatureId.PICTURE_DYNAMIC_BLACK);" "        s.remove(FeatureId.PICTURE_DYNAMIC_BLACK);"
mut dbm_tuning_needs_old_row "$PA/X50PictureRows.java" "    boolean blackTuning() { return stockBlack() && stock(FeatureId.PICTURE_BLACK_TUNING); }" "    boolean blackTuning() { return dynamicBlack() && stock(FeatureId.PICTURE_BLACK_TUNING); }"
mut dbm_tuning_read_needs_old_row "$PA/X50PictureRows.java" "        if (dynamicBlack() || blackTuning()) {" "        if (dynamicBlack()) {"
mut dbm_gone_row_still_read "$PA/X50PictureRows.java" "                if (dynamicBlack()) x.on(FeatureId.PICTURE_DYNAMIC_BLACK, Sequences.dynamicBlackOn(type));" "                x.on(FeatureId.PICTURE_DYNAMIC_BLACK, Sequences.dynamicBlackOn(type));"
mut dbm_back_at_down "$P/SubtitleMask.java" "                return down ? SubtitleMaskKey.NONE : SubtitleMaskKey.EXIT;" "                return down ? SubtitleMaskKey.EXIT : SubtitleMaskKey.NONE;"
mut dbm_back_not_on_card "$P/SubtitleMask.java" "                return down ? SubtitleMaskKey.NONE : SubtitleMaskKey.EXIT;" "                return down || intro ? SubtitleMaskKey.NONE : SubtitleMaskKey.EXIT;"
mut dbm_back_needs_read "$P/SubtitleMask.java" "                return down ? SubtitleMaskKey.NONE : SubtitleMaskKey.EXIT;" "                return down || !ready ? SubtitleMaskKey.NONE : SubtitleMaskKey.EXIT;"
mut dbm_keys_swallowed "$P/SubtitleMask.java" "                return SubtitleMaskKey.PASS;" "                return SubtitleMaskKey.NONE;"
mut dbm_card_ok_toggles "$P/SubtitleMask.java" "                return intro ? SubtitleMaskKey.START : SubtitleMaskKey.TOGGLE;" "                return SubtitleMaskKey.TOGGLE;"
mut dbm_ok_repeats "$P/SubtitleMask.java" "                if (!down || repeat != 0 || !ready) return SubtitleMaskKey.NONE;" "                if (!down || !ready) return SubtitleMaskKey.NONE;"
mut dbm_arrows_on_card "$P/SubtitleMask.java" "                return down && ready && !intro ? SubtitleMaskKey.STEP : SubtitleMaskKey.NONE;" "                return down && ready ? SubtitleMaskKey.STEP : SubtitleMaskKey.NONE;"
mut dbm_editor_exit_unsaved "$P/SubtitleMaskActivity.java" "        if (ready && !intro) H.post(() -> send(last));" ""
mut dbm_editor_eats_keys "$P/SubtitleMaskActivity.java" "                return super.dispatchKeyEvent(e);" "                return true;"
mut dbm_editor_menu_seen "$P/SubtitleMaskActivity.java" "    @Override public boolean hidesMenu() { return true; }" "    @Override public boolean hidesMenu() { return false; }"
# dv-picmode: Dolby Vision Bright and Dark inside the picture mode list (stock image_mode_4_state, support DOLBY)
mut dv_kind_not_reported "$PA/Mt9681Features.java" "        b.hdr(format, imaxNow(format));" "        b.format(format);"
mut dv_mode_not_read "$PA/X50PictureRows.java" "dolbyPlays() ? ColorSequences.dvPictureToken(env.color.dvMode()) : env.menu.pictureToken(mode)" "env.menu.pictureToken(mode)"
mut dv_mode_always_read "$PA/X50PictureRows.java" "            return dolbyModes() && ColorSequences.dvShown(env.color.hdrType());" "            return dolbyModes();"
mut dv_mode_set_any_content "$PA/X50PictureRows.java" "        if (!dolbyPlays()) return Result.refused(R_UNAVAILABLE, readNow());" ""
mut dv_mode_set_not_sent "$PA/X50PictureRows.java" "                if (dv >= 0) return dolbyModeSet(dv);" ""
mut dv_normal_mode_in_dolby "$PA/X50PictureRows.java" "                if (dolbyPlays()) return Result.refused(R_UNAVAILABLE, readNow());   // stock: closed with Dolby Vision" ""
mut dv_no_model_data "$PA/X50PictureRows.java" "    private boolean dolbyModes() { return env.menu.dolbyModes && env.color != null; }" "    private boolean dolbyModes() { return false; }"
mut dv_rs30_no_modes "$P/ModelMenu.java" "            Sequences.RS30_PICTURE_MODES, true, Family.with(FeatureId.ZOOM_MOVE)," "            Sequences.RS30_PICTURE_MODES, false, Family.with(FeatureId.ZOOM_MOVE),"
mut dv_user_mode_claimed "$PA/X50CustomRows.java" "            if (!userMode(mode) || dolby) return;" "            if (!userMode(mode)) return;"
mut dv_custom_entry_shown "$PA/X50CustomRows.java" "            x.hideIf(FeatureId.PICTURE_CUSTOM_NEW, dolby);" ""
mut dv_custom_made "$PA/X50CustomRows.java" "            if (dolbyPlays()) return Result.refused(R_UNAVAILABLE, readNow());" ""
mut dv_tokens_swapped "$PA/ColorSequences.java" '    static final String[] DV_PICTURE_MODES = {"dv_bright", "dv_dark"};' '    static final String[] DV_PICTURE_MODES = {"dv_dark", "dv_bright"};'
mut dv_auto_switch_shown "$PA/ColorSequences.java" "        return !dvShown(hdrType) && (on || contains(AUTO_SWITCH_MODES, pictureMode));" "        return on || contains(AUTO_SWITCH_MODES, pictureMode);"
mut dv_guard_open "$PA/Gmpf.java" "        if (!ModelMenu.of(m).dolbyModes) throw new IllegalStateException(" "        if (false) throw new IllegalStateException("
# sharp-reset: a picture slider passes the adapter's gate by its picture.pq row (ProjectorFeatures.offers, FeatureId.row)
mut sr_slider_item_gate "$PA/Mt9681Features.java" "        if (!ProjectorFeatures.offers(features, feature)) return Result.refused(R_UNAVAILABLE, readNow());" "        if (!features.contains(feature)) return Result.refused(R_UNAVAILABLE, readNow());"
mut sr_shared_item_gate apps/core/lumen-menu/src/org/lumen/menu/ProjectorFeatures.java "implemented.contains(f.row());" "implemented.contains(f);"
mut sr_row_is_item apps/core/lumen-menu/src/org/lumen/menu/FeatureId.java "public FeatureId row() { return parent != null ? parent : this; }" "public FeatureId row() { return this; }"
# the game mode's HDR pick (core GameHdr) on the MT9681 family: the game menu item, the picture row, the
# check at a re-send moment and the TITAN keep of the switch
PP=vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/panel
mut game_hdr_menu_not_kept "$PP/X50GameIo.java" "            if (GmModel.HDR.equals(key)) seq.hdrPicked(" "            if (false) seq.hdrPicked("
mut game_hdr_menu_any_item "$PP/X50GameIo.java" "            if (GmModel.HDR.equals(key)) seq.hdrPicked(" "            if (true) seq.hdrPicked("
mut game_hdr_menu_no_readback "$PA/GameSequences.java" "        if (raw == NONE || !readInRange(HDR, raw) || plain(HDR, raw) != value || after == null" "        if (after == null"
mut game_hdr_menu_state_not_read "$PA/GameSequences.java" "        GameHdr.chose(after.running, after.hdrType, value);" "        GameHdr.chose(true, GameHdr.HDR10, value);"
mut game_hdr_keep_no_gate_read "$PA/GameSequences.java" "                    noteRead(HDR, m);
" ""
mut game_hdr_keep_no_hgig "$PA/GameSequences.java" "                @Override public boolean offers(int mode) { return true; }" "                @Override public boolean offers(int mode) { return mode != HDR_HGIG; }"
mut game_hdr_keep_no_readback "$PA/GameSequences.java" "                    return back != NONE && readInRange(HDR, back) && plain(HDR, back) == mode;" "                    return true;"
mut game_hdr_keep_not_stock_write "$PA/GameSequences.java" "                    int back = GameSequences.this.write(h, HDR, mode, port);" "                    h.hdrMappingSet(mode == HDR_MAPPING); int back = mode;"
mut game_hdr_row_not_kept "$PA/X50ProPictureRows.java" "                if (done) pickedInGame(type, want);" ""
mut game_hdr_row_any_state "$PA/X50ProPictureRows.java" "            GameHdr.chose(HdmiSequences.gameOn(hdmi.gameProp()), hdrType," "            GameHdr.chose(true, hdrType,"
mut game_hdr_row_inverted "$PA/X50ProPictureRows.java" "hdrType, on ? GameHdr.MAPPING : GameHdr.OFF);" "hdrType, on ? GameHdr.OFF : GameHdr.MAPPING);"
mut game_hdr_switch_keeps_over_pick "$PA/X50ProPictureRows.java" "        if (GameHdr.picked() || p == null" "        if (p == null"
mut game_hdr_switch_never_keeps "$PA/X50ProPictureRows.java" "        if (GameHdr.picked() || p == null" "        if (true || p == null"
# the auto keystone screen on the MT9681 app (X50AkHost, X50FocusEvents, Gmpf, Sequences, Setup bridge)
mut ak_events_skip_screen "$PA/X50FocusEvents.java" "                if (AkScreen.onFocusEvent(type, value)) return;" "                if (false) return;"
mut ak_not_installed "$PA/X50FocusEvents.java" "        AkScreen.install(c, new X50AkHost());" ""
mut ak_host_lattice "$PA/X50AkHost.java" "@Override public boolean boards() { return true; }" "@Override public boolean boards() { return false; }"
mut ak_ack_not_sent "$PA/X50AkHost.java" "            Sequences.akShown(g, type);" ""
mut ak_shown_noop "$PA/Sequences.java" "    static void akShown(Hal h, int type) throws Exception {
        h.uiAkDisplay(type);" "    static void akShown(Hal h, int type) throws Exception {"
mut ak_gmpf_byte "$PA/Gmpf.java" "call(GmpfCall.UI_AK_DISPLAY, p -> p.writeInt(type), p -> null);" "call(GmpfCall.UI_AK_DISPLAY, p -> p.writeByte((byte) type), p -> null);"
mut ak_spec_110 "$PA/GmpfCall.java" "\"uiAkDisplay\", \"106..109;113..116;118\")" "\"uiAkDisplay\", \"106..118\")"
mut ak_card_over_screen "$PA/X50AfCard.java" "@Override public boolean akActive() { return AkScreen.isActive(); }" "@Override public boolean akActive() { return false; }"
mut ak_setup_blind "$P/X50SetupBridge.java" "b.putBoolean(\"akOverlay\", AkScreen.isActive());" "b.putBoolean(\"akOverlay\", false);"
mut ak_allow_row_gone "devices/g0111/research/allowed_lumenprojector.tsv" "DisplayManager	68	uiAkDisplay	void(int)	args:106..109;113..116;118	" "DisplayManager	68	uiAkDisplay	void(int)	args:106..118	"
# the IMAX Enhanced answer (ImaxAnswer, Sequences.imaxEventAnswered and the IMAX read window, Gmpf 124)
mut imax_old_read_window "$PA/Sequences.java" "int tries = id == IMAX_MODE || cur == IMAX_MODE ? IMAX_READ_TRIES : PICTURE_READ_TRIES;" "int tries = PICTURE_READ_TRIES;"
mut imax_window_only_into "$PA/Sequences.java" "int tries = id == IMAX_MODE || cur == IMAX_MODE ? IMAX_READ_TRIES : PICTURE_READ_TRIES;" "int tries = id == IMAX_MODE ? IMAX_READ_TRIES : PICTURE_READ_TRIES;"
mut imax_window_always "$PA/Sequences.java" "int tries = id == IMAX_MODE || cur == IMAX_MODE ? IMAX_READ_TRIES : PICTURE_READ_TRIES;" "int tries = IMAX_READ_TRIES;"
mut imax_no_logo_off "$PA/Sequences.java" "(\"IMAX_LOGO_ON\".equals(msg) || \"IMAX_LOGO_OFF\".equals(msg))" "\"IMAX_LOGO_ON\".equals(msg)"
mut imax_answers_window "$PA/Sequences.java" "(\"IMAX_LOGO_ON\".equals(msg) || \"IMAX_LOGO_OFF\".equals(msg))" "(\"IMAX_LOGO_ON\".equals(msg) || \"IMAX_LOGO_OFF\".equals(msg) || \"IMAX_SWITCH_WINDOW\".equals(msg))"
mut imax_any_type "$PA/Sequences.java" "return type == TV_EVENT_IMAX && (" "return ("
mut imax_sink_unwired "$PA/X50AiPq.java" "            ImaxAnswer.onTvEvent(type, msg);" "            // ImaxAnswer"
mut imax_answer_false "$PA/Gmpf.java" "return call(GmpfCall.SWITCH_DISPLAY_IMAX, p -> p.writeBoolean(true), Parcel::readBoolean);" "return call(GmpfCall.SWITCH_DISPLAY_IMAX, p -> p.writeBoolean(false), Parcel::readBoolean);"
mut imax_answer_for_window "$PA/ImaxAnswer.java" "        if (!Sequences.imaxEventAnswered(type, msg)) {" "        if (false) {"
mut imax_allow_row_gone "devices/g0111/research/allowed_lumenprojector.tsv" "GmTvManager	124	switchDisplayImax	boolean(boolean)	args:1	" "GmTvManager	124	switchDisplayImax	boolean(boolean)	args:0..1	"
# the game menu's VRR rule from the unit's own stock feature.xml (one image, every stock version)
mut game_vrr_absent_means_on "$P/GameBridge.java" "SwitchBlank.featureOn(xml, VRR_TOP_SPEED, false);" "SwitchBlank.featureOn(xml, VRR_TOP_SPEED, true);"
mut game_vrr_unreadable_is_off "$P/GameBridge.java" "return xml == null ? null : SwitchBlank" "return xml == null ? Boolean.FALSE : SwitchBlank"
# rs232-keys: the serial key command's keys on the keypad layout, the family's base patch set, the patch's shape
mut serial_key_left_moved "vendors/xgimi/image/keylayout/Vendor_3697_Product_0002.kl" "key 272        DPAD_LEFT" "key 272        DPAD_RIGHT"
mut serial_key_mute_gone "vendors/xgimi/image/keylayout/Vendor_3697_Product_0002.kl" "key 281        VOLUME_MUTE" "# key 281      VOLUME_MUTE"
mut serial_key_base_without_set "lineage/bases/arm64/arm64.toml" "adb inputreader'" "adb'"
mut serial_key_patch_mice_too "lineage/patches/inputreader/0001-layout-mapped-button-range-keys.patch" "classes.test(InputDeviceClass::CURSOR) || " ""
mut serial_key_patch_unmapped_too "lineage/patches/inputreader/0001-layout-mapped-button-range-keys.patch" "keyCode != AKEYCODE_UNKNOWN;" "true;"
echo "mutate: $KILLED killed, $SURVIVED survived"
[ "$SURVIVED" = 0 ]
