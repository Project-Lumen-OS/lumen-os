#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# ClipGuard module mutation check: every rule of apps/modules/clipguard/test/run.sh is broken one at a time in a scratch
# copy of the module; the host test must go red for each (killed). A mutant whose text is gone counts as survived.
#   sh apps/modules/clipguard/test/mutate.sh            (MUT_ONLY=<regex>: only the mutants whose name matches)
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
export JAVA_HOME
W=$(mktemp -d "${TMPDIR:-/tmp}/clipguard_mut.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
KILLED=0
SURVIVED=0
copy() { rm -rf "$W/m" && cp -R "$HERE" "$W/m"; }
mut() {
  if [ -n "${MUT_ONLY:-}" ] && ! printf '%s\n' "$1" | grep -Eq "$MUT_ONLY"; then return; fi
  copy
  python3 - "$W/m/$2" "$3" "$4" <<'PY' || { echo "BROKEN mutant $1 (text not found)"; SURVIVED=$((SURVIVED + 1)); return; }
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if old not in s:
    sys.exit(1)
open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
PY
  if sh "$W/m/test/run.sh" > "$W/log" 2>&1; then
    echo "SURVIVED $1"; SURVIVED=$((SURVIVED + 1))
  else
    echo "killed   $1   $(grep -m1 '^FAIL' "$W/log" | cut -c1-110)"; KILLED=$((KILLED + 1))
  fi
}
copy
if sh "$W/m/test/run.sh" > "$W/log" 2>&1; then echo "ok       unmutated"; else echo "FAIL unmutated"; tail -5 "$W/log"; exit 1; fi
S=src/org/lumen/module/clipguard
# the tiny near-white light (FenceMan's ClipGuard.h 2.49.0): 0.02 % of near-white pixels lift DBLE's level to 0.94 / 1.0
mut white_never_lifts "$S/DbleModel.java" "        if (area > 0 && white >= WHITE_AREA * area) p =" "        if (false) p ="
mut white_area_tenfold "$S/DbleModel.java" "WHITE_AREA = 0.0002f" "WHITE_AREA = 0.002f"
mut white_high_level "$S/DbleModel.java" "WHITE_P_HIGH = 0.94f" "WHITE_P_HIGH = 0.9f"
mut white_low_as_high "$S/DbleModel.java" "p = Math.max(p, low ? WHITE_P_LOW : WHITE_P_HIGH);" "p = Math.max(p, WHITE_P_HIGH);"
mut white_without_area "$S/DbleModel.java" "        if (area > 0 && white >= WHITE_AREA * area)" "        if (white >= WHITE_AREA * area)"
mut white_lowers_peak "$S/DbleModel.java" "p = Math.max(p, low ? WHITE_P_LOW : WHITE_P_HIGH);" "p = low ? WHITE_P_LOW : WHITE_P_HIGH;"
# the projector's DBLE strength from Core (dble_level): Low gives FenceMan's Low model, anything else High
mut strength_ignored "$S/Guard.java" "    void strength(String level) { model.low(\"low\".equals(level)); }" "    void strength(String level) { }"
mut strength_unknown_low "$S/Guard.java" "model.low(\"low\".equals(level));" "model.low(!\"high\".equals(level));"
mut strength_low_unused "$S/DbleModel.java" "    void low(boolean l) { low = l; }" "    void low(boolean l) { }"
# the cut window in frames of the signal Core reads (24p film: 32 frames = 1.33 s)
mut signal_ignored "$S/Guard.java" "    void signal(float hz) { scene.frameMs = SceneRules.frameMs(hz); }" "    void signal(float hz) { }"
mut signal_unknown_60 "$S/SceneRules.java" "return hz >= 23f ? 1000f / hz : 1000f / 24f;" "return hz >= 23f ? 1000f / hz : 1000f / 60f;"
mut signal_window_60 "$S/Guard.java" "    float backS() { return backFrames * scene.frameMs / 1000f; }" "    float backS() { return backFrames * (1000f / 60f) / 1000f; }"
# the per-frame loop: each of Core's frames once, after the last one seen, at the frame's own time
mut frame_counted_twice "$S/Guard.java" "        fresh = f != null && f.seq != seq;" "        fresh = f != null;"
mut frame_not_after_last "$S/Guard.java" "        Frame f = core.frame(seq);" "        Frame f = core.frame(-1);"
mut frame_time_lost "$S/Guard.java" "        long at = now - f.ageMs;" "        long at = now;"
mut frame_step_fixed "$S/Guard.java" "                model.dt(Math.max(DT_MIN, Math.min(DT_MAX, (at - frameAt) / 1000f)));" "                model.dt(1f / 12f);"
# busy (Dynamic laser owns DBLE): not off, asked again after a second, not every frame
mut busy_asked_every_frame "$S/Guard.java" "busyUntil = off ? Long.MIN_VALUE : now + RENEW_MS;" "busyUntil = Long.MIN_VALUE;"
# the Android side (read from the sources by run.sh)
mut service_signal_once "$S/GuardService.java" "g.signal(core.refreshHz());" "/* signal */"
mut service_strength_once "$S/GuardService.java" "g.strength(core.dbleLevel());" "/* strength */"
mut service_polls "$S/GuardService.java" "if (!g.fresh()) Thread.sleep(FRAME_TICK_MS);" "Thread.sleep(FRAME_TICK_MS);"
mut settings_no_scroll "$S/SettingsActivity.java" "setContentView(scroll);" "setContentView(col);"
mut help_promises_picture "res/values/strings.xml" "does not change the picture" "fixes the picture"
# 1.4: one switch to start, Advanced settings hidden, the switch off stops everything
mut switch_off_runs "$S/Guard.java" "            if (!on) return OFF;" ""
mut switch_dark_lost "$S/Guard.java" "            return rule == DARK ? DARK : CUT;" "            return CUT;"
mut settings_advanced_shown "$S/SettingsActivity.java" "        adv.setVisibility(View.GONE);" ""
mut switch_off_keeps_scene "$S/GuardService.java" "        if (!on) e.putBoolean(GATE, false).putBoolean(HOLD, false);" ""
mut needs_unsaid "res/values/strings.xml" "It needs DBLE on" "It works"
echo "clipguard mutate: $KILLED killed, $SURVIVED survived"
[ "$SURVIVED" = 0 ]
