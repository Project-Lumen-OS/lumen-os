#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of LumenEyeGuard: every edit below breaks one rule of the boot handshake, the armed check (also the
# retried read of 33, the model's detector service: hd_server2 on the X50, none on the RS30, one restart of it vs a
# loop, and the user's eye-protection switch), the cover (blank), its
# removal after the blank, or the call table (a Call of 61 / 66 / 101 / 126, with or without its tsv row, must be
# refused: eye-protection setters belong to the projector menu's rows, 66 / 101 drive the vendor cover); test/run.sh (host tests +
# check_aidl_hal on the sources) must turn red on each, and pass unmutated.
# The app is two folders of one package (vendors/xgimi/platforms/mt9681/app/LumenEyeGuard.layers): the generic half
# apps/eyeguard and this XGIMI half vendors/xgimi/apps/eyeguard; the scratch tree holds both.
#   sh vendors/xgimi/apps/eyeguard/test/mutate.sh
set -u
VEN=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$VEN/../../../.." && pwd)
W=$(mktemp -d) || exit 1
trap 'rm -rf "$W"' EXIT
PASS=0
FAIL=0
# the shared modules as the app's recipe takes them (tools/apps/app modules): a module the app starts to use reaches
# the copy without an edit here
MODS=$(sh "$G/tools/apps/app" --root "$G" modules g0111 LumenEyeGuard) \
  && [ -n "$MODS" ] || { echo "FAIL no module list from the LumenEyeGuard recipe"; exit 1; }
setup() {
  rm -rf "$W/t"; mkdir -p "$W/t/apps" "$W/t/devices/g0111" "$W/t/devices/g0130/research"
  mkdir -p "$W/t/vendors/xgimi/apps"
  cp -R "$G/apps/eyeguard" "$W/t/apps/eyeguard"; rm -rf "$W/t/apps/eyeguard/build"
  cp -R "$VEN" "$W/t/vendors/xgimi/apps/eyeguard"; rm -rf "$W/t/vendors/xgimi/apps/eyeguard/build"
  cp -R "$G/devices/g0111/research" "$W/t/devices/g0111/research"
  mkdir -p "$W/t/devices/g0155" && cp -R "$G/devices/g0155/research" "$W/t/devices/g0155/research"
  cp "$G/devices/g0130/research/banned.tsv" "$W/t/devices/g0130/research/"
  # every code table test/run.sh hands check_aidl_hal (--codes "$G/..."): a table it starts to name reaches the copy
  for c in $(grep -o -- '--codes "\$G/[^"]*"' "$VEN/test/run.sh" | sed 's/^--codes "\$G\///; s/"$//'); do
    mkdir -p "$W/t/${c%/*}" && cp "$G/$c" "$W/t/$c"
  done
  ln -s "$G/tools" "$W/t/tools"
  mkdir -p "$W/t/apps/core" "$W/t/devices/g0111/app" && for m in $MODS apps/core/lumen-testkit; do mkdir -p "$W/t/${m%/*}" && cp -R "$G/$m" "$W/t/$m"; done
  # the android.os stubs the lumen-hal transport tests run on
  mkdir -p "$W/t/vendors/xgimi/modules/lumen-gmpf/test/wire" && cp -R "$G/vendors/xgimi/modules/lumen-gmpf/test/wire/stubs" "$W/t/vendors/xgimi/modules/lumen-gmpf/test/wire/"
  mkdir -p "$W/t/vendors/xgimi/platforms/mt9681/app" && cp "$G/vendors/xgimi/platforms/mt9681/app/LumenEyeGuard.layers" "$W/t/vendors/xgimi/platforms/mt9681/app/"
}
# name file old new [file old new ...]
mut() {
  setup
  name=$1
  shift
  if ! python3 -B - "$W/t" "$@" <<'PY'
import sys
root, args = sys.argv[1], sys.argv[2:]
for i in range(0, len(args), 3):
    p, old, new = root + "/" + args[i], args[i + 1], args[i + 2]
    s = open(p, encoding="utf-8").read()
    if s.count(old) != 1:
        sys.exit("edit: %r found %d times" % (old, s.count(old)))
    open(p, "w", encoding="utf-8").write(s.replace(old, new))
PY
  then FAIL=$((FAIL + 1)); echo "FAIL $name (edit not applied)"; return; fi
  if sh "$W/t/vendors/xgimi/apps/eyeguard/test/run.sh" > "$W/out" 2>&1; then
    FAIL=$((FAIL + 1)); echo "FAIL $name survived"
  else
    PASS=$((PASS + 1)); echo "ok   $name ($(grep -m1 -E 'FAIL|ERROR|rule|error' "$W/out" | cut -c1-90))"
  fi
}
SG=apps/eyeguard/src/org/lumen/x50/eyeguard
SV=vendors/xgimi/apps/eyeguard/src/org/lumen/x50/eyeguard
U=apps/core/lumen-ui/src/org/lumen/ui
setup
if sh "$W/t/vendors/xgimi/apps/eyeguard/test/run.sh" > "$W/out" 2>&1; then PASS=$((PASS + 1)); echo "ok   unmutated passes"
else FAIL=$((FAIL + 1)); echo "FAIL unmutated copy is red"; tail -5 "$W/out"; fi

# an X50 family image on another model: the cover, never idle (t2 review P2-2)
mut card_no_stub $SV/NuiState.java 'return new NuiState("ready".equals(stub) ? NuiKind.CARD : classify(n, s, bootCompleted), n, s);' 'return new NuiState(classify(n, s, bootCompleted), n, s);'
mut card_unsafe $SV/NuiState.java ' && kind != NuiKind.CARD;' ';'
mut card_not_ready $SV/NuiState.java 'return kind == NuiKind.OK || kind == NuiKind.CARD;' 'return kind == NuiKind.OK;'
mut card_guard_ok_only $SG/Guard.java 'd.armed() && s.ready() ?' 'd.armed() && s.kind == NuiKind.OK ?'
mut card_any_model $SV/PersonCard.java 's != null && s.kind == NuiKind.CARD && ' 's != null && '
mut card_stays_when_off $SV/PersonCard.java 'boolean want = !off && ' 'boolean want = '
mut card_over_blank $SV/PersonCard.java '        if (blanked) {' '        if (false) {'
mut card_never_down $SV/PersonCard.java '(shown != null && shown == want)' '(shown != null && (shown == want || !want))'
mut card_unwired $SV/Watch.java '            if (card != null) showCard(card);' '            if (card == null) showCard(true);'
mut foreign_idle $SV/Device.java 'return GmpfModel.isFamilyImage(lumenDevice) ? Fit.FOREIGN : Fit.NONE;' 'return Fit.NONE;'
mut foreign_watch $SV/App.java '                ForeignBlank.start(c);' '                Watch.start(c);'
mut foreign_no_ensure $SG/ForeignBlank.java '                cover.ensure();' '                cover.shown();'
mut foreign_no_text $SG/ForeignBlank.java 'CoverActivity.say(text)' 'CoverActivity.say(null)'
mut boot_watch_any $SG/BootReceiver.java '        App.start(c, f);' '        Watch.start(c);'
mut armed_no_window $SV/Armed.java 'if (stoppedAt > deadline) {' 'if (false) {'
mut armed_no_pid $SV/Armed.java 'if (p.isEmpty() || !p.equals(' 'if (false && !p.equals('
mut armed_state_any $SV/Armed.java 'if (state != Handshake.BOOT_ANIM_STOPPED) {' 'if (state < 0) {'
mut armed_ignores_gaveup $SV/Armed.java 'if (gaveUp) return' 'if (false) return'
mut armed_pending_forever $SV/Armed.java 'if (now <= deadline) return new Armed(ArmState.PENDING' 'if (true) return new Armed(ArmState.PENDING'
mut armed_window_300 $SV/Armed.java 'WINDOW_MS = 270_000L' 'WINDOW_MS = 300_000L'
mut hs_refused_waits $SV/Handshake.java '            if (env.refused()) {' '            if (false) {'
mut hs_no_bootanim_wait $SV/Handshake.java 'while (env.bootanimRunning() && env.now() - w0' 'while (false && env.now() - w0'
mut hs_no_unlock_wait $SV/Handshake.java 'while (!env.userUnlocked() && env.now() - u0' 'while (false && env.now() - u0'
mut hs_replays_late $SV/Handshake.java 'if (boot != null && rec.length == 3 && boot.equals(rec[0])) {' 'if (false) {'
mut hs_one_try $SV/Handshake.java 'for (int i = 1; i <= MAX_TRIES; i++) {' 'for (int i = 1; i <= 1; i++) {'
mut hs_a_always $SV/Handshake.java 'if (s != BOOT_ANIM_STOPPED) deliver' 'if (true) deliver'
mut hs_stopped_value $SV/Handshake.java 'BOOT_ANIM_RUNNING = 1, BOOT_ANIM_STOPPED = 2' 'BOOT_ANIM_RUNNING = 1, BOOT_ANIM_STOPPED = 3'
mut hs_d_time_on_failure $SV/Handshake.java 'if (d) {
                st.pidAtStop = pid;' 'if (true) {
                st.pidAtStop = pid;'
mut enforce_no_blank $SG/Enforce.java 'if (!blank) return mode(hal);' 'if (true) return mode(hal);'
mut enforce_light_unchecked $SG/Enforce.java 'ok && !after ? EnforceResult.SWITCHED' 'ok ? EnforceResult.SWITCHED'
mut guard_ignores_armed $SG/Guard.java 'boolean needBlank = d != null && d.notArmed();' 'boolean needBlank = false;'
mut guard_old_check_counts $SG/Guard.java 'if (blank && !inFlightBlank) {' 'if (false) {'
mut guard_blank_ends $SG/Guard.java 'if (!off && (s.unsafe() || needBlank) || blank) {' 'if (!off && (s.unsafe() || needBlank)) {'
mut watch_no_blank $SV/Watch.java 'Enforce.run(screen, st.blank)' 'Enforce.run(screen)'
mut gmpf_32_wrong $SV/Gmpf.java 'p -> p.writeInt(Handshake.BOOT_ANIM_STOPPED)' 'p -> p.writeInt(Handshake.BOOT_ANIM_RUNNING)'
mut gmpf_extra_call $SV/GmpfCall.java 'GO_TO_BOOT_COMPLETED(GmpfIface.POWER, HalCodes.PM_GO_TO_BOOT_COMPLETED, "goToBootCompleted");' 'GO_TO_BOOT_COMPLETED(GmpfIface.POWER, HalCodes.PM_GO_TO_BOOT_COMPLETED, "goToBootCompleted"),
    GET_SYSTEM_UI_STATE(GmpfIface.SYSTEM, 37, "getSystemUIState");'
mut armed_unreadable_not_armed $SV/Armed.java 'if (state < 0) {' 'if (state < 0) { if (true) return new Armed(ArmState.NOT_ARMED, "x");'
mut armed_no_read_budget $SV/Armed.java 'if (unreadable >= Handshake.READ_TRIES) {' 'if (false) {'
mut armed_unread_no_window $SV/Armed.java 'if (!seen && now > deadline) {' 'if (false) {'
mut armed_status_drops_counter $SV/Armed.java 'state, s.unreadable, s.seen, s.gaveUp)' 'state, 0, s.seen, s.gaveUp)'
mut hs_no_read_retry $SV/Handshake.java 'if (n >= READ_TRIES) {' 'if (true) {'
mut hs_counter_not_reset $SV/Handshake.java 'st.unreadable = 0;' ''
mut hs_negative_is_real $SV/Handshake.java 'if (v >= 0) {' 'if (true) {'
mut hs_retry_budget_20 $SV/Handshake.java 'READ_TRIES = 5;' 'READ_TRIES = 20;'
mut guard_no_restore $SG/Guard.java '} else if (blank && armedStreak >= RESTORE_AFTER && now >= restoreNotBefore) {' '} else if (false) {'
mut guard_restore_after_one $SG/Guard.java 'RESTORE_AFTER = 2;' 'RESTORE_AFTER = 1;'
mut guard_restore_on_pending $SG/Guard.java 'off || d != null && d.armed() && s.ready()' 'off || d != null && !d.notArmed() && s.ready()'
mut guard_restore_any_drawer $SG/Guard.java '&& s.ready() ? armedStreak + 1' '? armedStreak + 1'
mut guard_blank_stays_after_restore $SG/Guard.java 'blank = false;' ''
mut guard_reblank_not_told $SG/Guard.java 'blankTold = false;' ''
mut guard_restore_ignores_lost $SG/Guard.java 'if (ok && blank && armedStreak >= RESTORE_AFTER) {' 'if (ok && blank) {'
mut guard_restore_retry_at_once $SG/Guard.java 'if (!ok) restoreNotBefore = now + RECHECK_MS;' ''
mut guard_light_value_overwritten $SG/Guard.java 'if (inFlightBlank && lightBefore == null && o.lightBefore != null)' 'if (inFlightBlank && o.lightBefore != null)'
mut enforce_restore_unchecked $SG/Enforce.java 'ok && after ? EnforceResult.SWITCHED' 'ok ? EnforceResult.SWITCHED'
mut enforce_blank_forgets_light $SG/Enforce.java 'modeLog(hal), l.lightBefore);' 'modeLog(hal), null);'
mut watch_restore_blanks $SV/Watch.java 'Enforce.restore(screen)' 'Enforce.run(screen, true)'
mut watch_no_dismiss $SV/Watch.java 'main.post(Notice::dismissBlanked);' ''
mut tsv_row_missing devices/g0111/research/allowed_x50eyeguard.tsv 'SystemManager	36	setSystemUIState' '# SystemManager	36	setSystemUIState'
mut det_ignored $SV/Armed.java 'if (h.notArmed()) return h;' 'if (true) return h;'
mut det_never_started_ok $SV/Armed.java 'if (det == null || !det.started) {' 'if (det == null) {'
mut det_no_start_window $SV/Armed.java 'if (now <= from + Detector.START_MS) return' 'if (true) return'
mut det_no_stability $SV/Armed.java 'if (stable < Detector.STABLE_MS) {' 'if (stable < 0) {'
mut det_unstable_pending_forever $SV/Armed.java 'if (now <= start + WINDOW_MS || now <= from + Detector.START_MS + Detector.STABLE_MS) return' 'if (true) return'
mut det_lifts_pending $SV/Armed.java 'if (!h.armed()) return h;' ''
mut det_pid_change_kept $SV/Detector.java '} else if (since < 0 || !p.equals(pid)) {' '} else if (since < 0) {'
mut det_stop_kept $SV/Detector.java 'if (!running) {
                pid = "";
                since = -1;' 'if (!running) {
                pid = "";'
mut det_no_pid_ok $SV/Detector.java '&& p.matches("[1-9][0-9]*")' ''
mut det_stable_5s $SV/Detector.java 'STABLE_MS = 12_000L' 'STABLE_MS = 5_000L'
mut det_start_300s $SV/Detector.java 'START_MS = 30_000L' 'START_MS = 300_000L'
mut watch_no_detector_track $SV/Watch.java '                    detector), prop, swNow,' '                    null), prop, swNow,'
mut watch_no_observe $SV/Watch.java 'detector.observe(now, ' 'if (false) detector.observe(now, '
# RS30 beta1 live: the detector service is model data (GmpfModel.detector), none on the RS30 (detection in xgimi_middle)
M=vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfModel.java
mut rs30_needs_server $M 'RS30_ULTRA_MAX("g0155", "G0155", GmpfHash.RS30_RULE, "")' 'RS30_ULTRA_MAX("g0155", "G0155", GmpfHash.RS30_RULE, "hd_server2")'
mut x50_no_server $M 'X50_ULTRA("g0111", "G0111", GmpfHash.X50_RULE, "hd_server2")' 'X50_ULTRA("g0111", "G0111", GmpfHash.X50_RULE, "")'
mut x50max_no_server $M 'X50_ULTRA_MAX("g0100", "G0100", GmpfHash.X50_RULE, "hd_server2")' 'X50_ULTRA_MAX("g0100", "G0100", GmpfHash.X50_RULE, "")'
mut titan_no_server $M 'TITAN_NOIR_PRO("h0062", "H0062", GmpfHash.TITAN_RULE, "hd_server2")' 'TITAN_NOIR_PRO("h0062", "H0062", GmpfHash.TITAN_RULE, "")'
mut titan_x50_image $M 'TITAN_NOIR_PRO("h0062", "H0062"' 'TITAN_NOIR_PRO("g0111", "H0062"'
mut titan_max_no_server $M 'TITAN_NOIR_MAX("h0063", "H0063", GmpfHash.TITAN_RULE, "hd_server2")' 'TITAN_NOIR_MAX("h0063", "H0063", GmpfHash.TITAN_RULE, "")'
mut titan_max_pro_image $M 'TITAN_NOIR_MAX("h0063", "H0063"' 'TITAN_NOIR_MAX("h0062", "H0063"'
mut unknown_no_server $SV/Detector.java 'm.detector == null ? SERVICE : m.detector' 'm.detector == null ? "" : m.detector'
mut track_default_none $SV/Detector.java '            this(SERVICE);' '            this("");'
mut track_null_none $SV/Detector.java 'service == null ? SERVICE : service.trim()' 'service == null ? "" : service.trim()'
mut invendor_every_model $SV/Armed.java 'if (det != null && det.inVendor()) return' 'if (det == null || det.inVendor()) return'
mut invendor_lifts_pending $SV/Armed.java 'return h.armed() ? new Armed(ArmState.ARMED, h.why + ", " + Detector.IN_VENDOR) : h;' 'return new Armed(ArmState.ARMED, h.why + ", " + Detector.IN_VENDOR);'
mut invendor_ignored $SV/Armed.java 'if (det != null && det.inVendor()) return' 'if (false) return'
mut watch_fixed_service $SV/Watch.java 'new Detector.Track(Detector.serviceOf(App.model()))' 'new Detector.Track()'
mut app_model_fixed $SV/App.java 'return GmpfModel.of(SystemProperties.get("ro.lumen.device", ""), bootModel(),' 'return GmpfModel.of(SystemProperties.get("ro.lumen.device", ""), "G0155",'
# RS30 beta2: the BLANKED card names the reason of the latest NOT_ARMED check (BlankCause), not always the start-up text
mut cause_no_signal $SV/Armed.java 'WINDOW_MS / 1000 + " s after the vendor start", BlankCause.LATE);' 'WINDOW_MS / 1000 + " s after the vendor start", BlankCause.NO_ANSWER);'
mut cause_signal_late $SV/Armed.java '(stoppedAt - start) / 1000 + " s after the vendor start", BlankCause.LATE);' '(stoppedAt - start) / 1000 + " s after the vendor start", BlankCause.NOT_CONFIRMED);'
mut cause_gave_up $SV/Armed.java '"the boot signal could not be delivered", BlankCause.NO_ANSWER);' '"the boot signal could not be delivered", BlankCause.LATE);'
mut cause_pid $SV/Armed.java '" -> " + pidNow, BlankCause.RESTARTED);' '" -> " + pidNow, BlankCause.NO_ANSWER);'
mut cause_33_value $SV/Armed.java '"33 getBootAnimState -> " + state, BlankCause.NOT_CONFIRMED);' '"33 getBootAnimState -> " + state, BlankCause.NO_ANSWER);'
mut cause_33_unreadable $SV/Armed.java '" times in a row", BlankCause.NO_ANSWER);
            }
            if (!seen' '" times in a row", BlankCause.NOT_CONFIRMED);
            }
            if (!seen'
mut cause_detector_never $SV/Armed.java ' s after the vendor start)"), BlankCause.DETECTOR_MISSING);' ' s after the vendor start)"), BlankCause.DETECTOR_UNSTEADY);'
mut cause_detector_unsteady $SV/Detector.java '? BlankCause.DETECTOR_RESTARTED : BlankCause.DETECTOR_UNSTEADY;' '? BlankCause.DETECTOR_RESTARTED : BlankCause.DETECTOR_MISSING;'
# a user report: one detector restart gets the calm card (the picture comes back by itself), a loop the restart card
mut restart_always_loop $SV/Armed.java 'BlankCause c = det.notSteady(now, from);' 'BlankCause c = BlankCause.DETECTOR_UNSTEADY;'
mut restart_always_calm $SV/Armed.java 'BlankCause c = det.notSteady(now, from);' 'BlankCause c = BlankCause.DETECTOR_RESTARTED;'
mut restart_boot_exits_counted $SV/Detector.java 'if (steadySeen && since >= 0' 'if (since >= 0'
mut restart_steady_never_seen $SV/Detector.java '            if (running && now - since >= STABLE_MS) steadySeen = true;
' ''
mut restart_no_repeat_limit $SV/Detector.java 'stopsSince(Math.max(from, now - REPEAT_WINDOW_MS)) < REPEAT_STOPS' 'stopsSince(Math.max(from, now - REPEAT_WINDOW_MS)) < 99'
mut restart_window_ignored $SV/Detector.java 'stopsSince(Math.max(from, now - REPEAT_WINDOW_MS)) < REPEAT_STOPS' 'stopsSince(from) < REPEAT_STOPS'
mut restart_back_unbounded $SV/Detector.java 'boolean back = last >= from && now - last <= BACK_MS;' 'boolean back = last >= from;'
mut restart_before_switch_on $SV/Detector.java 'boolean back = last >= from && now - last <= BACK_MS;' 'boolean back = last >= 0 && now - last <= BACK_MS;'
mut restart_ring_keeps_oldest $SV/Detector.java '                System.arraycopy(stops, 1, stops, 0, stops.length - 1);
                nStops--;' '                return;'
mut restart_switch_from_ignored $SV/Detector.java 'for (int i = 0; i < nStops; i++) if (stops[i] >= from) n++;' 'for (int i = 0; i < nStops; i++) n++;'
mut retell_never $SG/Guard.java '                && cause != toldCause) {' '                && false) {'
mut retell_any_change $SG/Guard.java 'pending == null && toldCause == BlankCause.DETECTOR_RESTARTED
                && cause != toldCause' 'pending == null
                && cause != toldCause'
mut told_cause_never_set $SG/Guard.java '        if (n == GuardNotice.BLANKED) toldCause = cause;
' ''
mut notice_restart_card_old $SG/Notice.java 'return cause == BlankCause.DETECTOR_RESTARTED ? c.getString(R.string.eye_blanked_restart)' 'return false ? c.getString(R.string.eye_blanked_restart)'
mut string_restart_asks_restart apps/eyeguard/res/values/strings.xml 'It comes back by itself in a few seconds.</string>' 'It comes back by itself in a few seconds. Restart the projector.</string>'
mut string_restart_ru_asks apps/eyeguard/res/values-ru/strings.xml 'Оно вернётся само через несколько секунд.</string>' 'Перезапустите проектор.</string>'
mut string_restart_de_missing apps/eyeguard/res/values-de/strings.xml '    <string name="eye_blanked_restart">' '    <string name="eye_blanked_restart_x">'
mut cause_switch_unreadable $SV/Armed.java '"62 getHumanDetectOnOff unreadable " + unreadable + " times in a row", BlankCause.NO_ANSWER);' '"62 getHumanDetectOnOff unreadable " + unreadable + " times in a row", BlankCause.LATE);'
mut guard_cause_never_kept $SG/Guard.java '        if (needBlank) cause = d.cause;' ''
mut guard_cause_any_tick $SG/Guard.java 'if (needBlank) cause = d.cause;' 'if (d != null) cause = d.cause;'
mut guard_cause_first_only $SG/Guard.java 'if (needBlank) cause = d.cause;' 'if (needBlank && cause == BlankCause.NONE) cause = d.cause;'
mut guard_cause_every_notice $SG/Guard.java 'n == GuardNotice.BLANKED ? cause : BlankCause.NONE' 'cause'
mut notice_fixed_reason $SG/Notice.java 'c.getString(causeRes(cause))' 'c.getString(R.string.eye_reason_detector)'
mut notice_case_dropped $SG/Notice.java '            case LATE: return R.string.eye_reason_late;
' ''
mut notice_case_swapped $SG/Notice.java 'case RESTARTED: return R.string.eye_reason_restarted;' 'case RESTARTED: return R.string.eye_reason_late;'
mut watch_cause_dropped $SV/Watch.java 'Notice.show(app, n, why, cause)' 'Notice.show(app, n, why, BlankCause.NONE)'
mut dialog_cause_dropped $SG/NoticeActivity.java 'Notice.text(this, n, k, c)' 'Notice.text(this, n, k, BlankCause.NONE)'
mut string_reason_missing apps/eyeguard/res/values-de/strings.xml '    <string name="eye_reason_late">der Projektor hat zu lange zum Starten gebraucht</string>
' ''
# no eye-protection setter in the guard: the projector menu's rows own them (stock analysis)
mut gmpf_calls_66 $SV/GmpfCall.java 'GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),' 'GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),
    SET_HUMAN_DETECT_SCREEN_ON_OFF(GmpfIface.DISPLAY, 66, "setHumanDetectScreenOnOff"),'
mut gmpf_calls_66_with_row $SV/GmpfCall.java 'GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),' 'GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),
    SET_HUMAN_DETECT_SCREEN_ON_OFF(GmpfIface.DISPLAY, 66, "setHumanDetectScreenOnOff"),' devices/g0111/research/allowed_x50eyeguard.tsv 'DisplayManager	62	getHumanDetectOnOff' 'DisplayManager	66	setHumanDetectScreenOnOff	boolean(boolean)	x
DisplayManager	62	getHumanDetectOnOff'
mut gmpf_calls_126_with_row $SV/GmpfCall.java 'GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),' 'GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),
    SET_HUMAN_DETECT_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_HUMAN_DETECT_MODE, "setHumanDetectMode"),' devices/g0111/research/allowed_x50eyeguard.tsv 'DisplayManager	62	getHumanDetectOnOff' 'DisplayManager	126	setHumanDetectMode	boolean(int)	x
DisplayManager	62	getHumanDetectOnOff'
mut gmpf_calls_61_with_row $SV/GmpfCall.java 'GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),' 'GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),
    SET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_SET_HUMAN_DETECT_ON_OFF, "setHumanDetectOnOff"),' devices/g0111/research/allowed_x50eyeguard.tsv 'DisplayManager	62	getHumanDetectOnOff' 'DisplayManager	61	setHumanDetectOnOff	boolean(boolean)	x
DisplayManager	62	getHumanDetectOnOff'
mut gmpf_calls_101_with_row $SV/GmpfCall.java 'GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),' 'GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),
    SET_HUMAN_DETECT_ON_OFF_EX(GmpfIface.DISPLAY, 101, "setHumanDetectOnOffEx"),' devices/g0111/research/allowed_x50eyeguard.tsv 'DisplayManager	62	getHumanDetectOnOff' 'DisplayManager	101	setHumanDetectOnOffEx	boolean(boolean, boolean)	x
DisplayManager	62	getHumanDetectOnOff'
mut enforce_mode_unknown_safe $SG/Enforce.java 'if (m == SAFE_MODE) return' 'if (m != EYE_FOLLOW_MODE) return'
mut guard_eye_follow_no_blank $SG/Guard.java 'startBlank(GuardNotice.BLANKED_MASK, now);' 'failures = 0;'
# 2026-11-15 stock parity: eye protection switched off by the user = nothing to guard, the picture stays on
mut guard_off_blanks $SG/Guard.java 'boolean off = d != null && d.off();' 'boolean off = false;'
mut guard_off_needs_drawer $SG/Guard.java 'if (!off && (s.unsafe() || needBlank) || blank) {' 'if (s.unsafe() || !off && needBlank || blank) {'
mut guard_off_keeps_blank $SG/Guard.java 'armedStreak = off || d != null' 'armedStreak = d != null'
mut guard_off_episode_kept $SG/Guard.java '} else if ((off || s.ready()) && episode) {' '} else if (s.ready() && episode) {'
mut guard_off_late_mask $SG/Guard.java '} else if (!offNow) {' '} else {'
mut guard_off_not_kept $SG/Guard.java '        offNow = off;' ''
mut armed_off_is_not_armed $SV/Armed.java 'if (sw == 0) return new Armed(ArmState.OFF,' 'if (sw == 0) return new Armed(ArmState.NOT_ARMED,'
mut armed_off_is_armed $SV/Armed.java 'if (sw == 0) return new Armed(ArmState.OFF,' 'if (sw == 0) return new Armed(ArmState.ARMED,'
mut armed_off_pred $SV/Armed.java 'return kind == ArmState.OFF;' 'return kind != ArmState.ARMED && kind != ArmState.PENDING;'
mut armed_onat_ignored $SV/Armed.java 'boolean switchedOn = onAt > start;' 'boolean switchedOn = false;'
mut armed_onat_any $SV/Armed.java 'boolean switchedOn = onAt > start;' 'boolean switchedOn = onAt >= 0;'
mut armed_onat_no_stable $SV/Armed.java ' || now <= from + Detector.START_MS + Detector.STABLE_MS) return' ' || now <= from + Detector.START_MS) return'
mut armed_onat_forever $SV/Armed.java ' || now <= from + Detector.START_MS + Detector.STABLE_MS) return' ' || onAt > 0) return'
mut armed_onat_dropped $SV/Armed.java 'return withDetector(h, now, vendorStart, -1L, det);' 'return withDetector(h, now, vendorStart, now, det);'
mut watch_no_edge $SV/Watch.java 'now, vendorStart, swEdge.onAt,' 'now, vendorStart, -1L,'
mut watch_edge_not_fed $SV/Watch.java '            swEdge.observe(swNow, now);' ''
mut edge_first_on $SV/StockSwitch.java 'if (value == 1 && last == 0) onAt = now;' 'if (value == 1 && last != 1) onAt = now;'
mut edge_every_on $SV/StockSwitch.java 'if (value == 1 && last == 0) onAt = now;' 'if (value == 1) onAt = now;'
mut edge_unreadable_resets $SV/StockSwitch.java 'if (value == 0 || value == 1) last = value;' 'last = value;'
mut guard_cover_wanted_unconfirmed $SG/Guard.java 'return blank && confirmedSafe &&' 'return blank &&'
mut armed_switch_ignored $SV/Armed.java 'if (sw == 0) return new Armed' 'if (false) return new Armed'
mut armed_prop_decides $SV/Armed.java 'if (sw == 0) return new Armed' 'if (sw == 0 || "false".equals(prop)) return new Armed'
mut armed_stale_not_armed $SV/Armed.java 'return new Armed(ArmState.ARMED, h.why + ", 62 on (' 'return new Armed(ArmState.NOT_ARMED, h.why + ", 62 on ('
mut armed_switch_unknown_ok $SV/Armed.java 'if (sw == 1) return stale(h, prop);' 'if (sw != 0) return stale(h, prop);'
mut armed_switch_no_window $SV/Armed.java 'if (start <= 0 || now > start + WINDOW_MS) {' 'if (start <= 0) {'
mut armed_switch_after_other $SV/Armed.java 'if (sw == 0) return new Armed' 'if (h.notArmed()) return h; if (sw == 0) return new Armed'
mut watch_no_switch $SV/Watch.java 'prop, swNow, sw.unreadable' 'prop, 1, 0'
mut watch_no_prop_poke $SV/Watch.java 'if (StockSwitch.propChanged(lastProp, prop)) switchNow(' 'if (false) switchNow('
mut sw_never_fast $SV/StockSwitch.java 'return now < fastUntil ? FAST_MS : Handshake.RECHECK_MS;' 'return Handshake.RECHECK_MS;'
mut sw_prop_change_ignored $SV/StockSwitch.java 'return before != null && !before.equals(' 'return false && !before.equals('
mut notice_dialog_over_cover $SG/Notice.java '            if (persistentSystem) return;' '            if (false) return;'
mut tvfocus_light_idle $U/TvFocus.java 'bg.addState(new int[0], pill(IDLE, r, 0));' 'bg.addState(new int[0], pill(0xFFE0F7FA, r, 0));'
mut tvfocus_old_accent $U/theme/Theme.java 'LUMEN_BLUE = 0xFF3B78E7;' 'LUMEN_BLUE = 0xFF2F6BFF;'
mut cover_button_plain $SG/NoticeActivity.java 'TvFocus.coverButton(' 'TvFocus.button('
mut cover_button_no_touch_focus $U/TvFocus.java '        b.setFocusableInTouchMode(true);' ''
mut recipe_no_module vendors/xgimi/platforms/mt9681/app/LumenEyeGuard.layers 'module    lumen-ui' '# module dropped'
mut manifest_eye_permission_back apps/eyeguard/AndroidManifest.xml '    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
' '    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
    <uses-permission android:name="org.lumen.x50.projector.permission.EYE_PROTECTION_ON" />
'
mut string_switch_off_back apps/eyeguard/res/values/strings.xml '    <string name="eye_ok">OK</string>' '    <string name="eye_switch_off">Off. The picture stays dark while it is off.</string>
    <string name="eye_ok">OK</string>'
mut watch_no_ensure $SV/Watch.java 'if (guard.coverWanted()) cover.ensure();' ''
mut watch_log_every_tick $SV/Watch.java 'if (logPace.should(LogPace.key(d.kind, d.why), now)) {' 'if (true || logPace.should(LogPace.key(d.kind, d.why), now)) {'
mut logpace_uptime_kept $SG/LogPace.java 'why.replaceAll(" up [0-9]+ s", "")' 'why'
mut logpace_no_heartbeat_gap $SG/LogPace.java 'now - lastAt >= HEARTBEAT_MS' 'now - lastAt >= 0'
mut sw_no_retry $SV/StockSwitch.java 'if (n >= Handshake.READ_TRIES) return;' 'if (true) return;'
mut manifest_no_cover apps/eyeguard/AndroidManifest.xml 'android:name=".CoverActivity"' 'android:name=".CoverActivityX"'
mut manifest_not_direct_boot apps/eyeguard/AndroidManifest.xml 'android:directBootAware="true"' 'android:directBootAware="false"'
mut log_no_result vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java 'logCall(c, args, show(v));' 'String.valueOf(v);'
mut log_no_error vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java 'logCall(c, args, "unimplemented");' 'String.valueOf(args);'
# 2026-11-10 lumen-hal: the shared transport keeps the guard, checkService only and the plain result text of this app
mut hal_guard_off vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java 'if (v != (own == null ? version : own.version) || !(own == null ? rule : own.rule).accepted(h, fw)) {' 'if (false) {'
mut hal_get_service vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java 'b = ServiceManager.checkService(instance);' 'b = ServiceManager.getService(instance);'
mut hal_eye_own_show $SV/Gmpf.java '    boolean connect() {' '    @Override protected String show(Object v) { return "x"; }

    boolean connect() {'
mut hal_eye_other_tag $SV/Gmpf.java 'super(TAG, GmpfModel.VERSION,' 'super("LumenProj", GmpfModel.VERSION,'
mut hal_main_thread vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java 'if (Looper.getMainLooper().isCurrentThread()) throw new RemoteException("vendor call' 'if (false) throw new RemoteException("vendor call'
mut halog_no_pace vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HalLog.java 'now - t < HEARTBEAT_MS' 'now - t < 0'
mut t15_unclip_dropped $U/TvFocus.java '        scale(b, b.isFocused());
        unclip(b);' '        scale(b, b.isFocused());'
mut t15_unclip_padding $U/TvFocus.java '                g.setClipToPadding(false);' ''
# beta2 (stock analysis): the v1.2.54 hash only on v1.2.54, through the shared rule
mut rule_v1254_dropped vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java 'X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254, X50_V1338_FIRMWARE, X50_V1338);' 'X50_RULE = new HashRule(X50, X50_V1338_FIRMWARE, X50_V1338);'
# stock v1.3.38 (stock analysis): its hash only on v1.3.38, through the same rule
mut rule_v1338_dropped vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java 'X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254, X50_V1338_FIRMWARE, X50_V1338);' 'X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254);'
mut rule_v1338_other_fw vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java 'X50_V1338_FIRMWARE = "v1.3.38";' 'X50_V1338_FIRMWARE = "v1.2.64";'
mut rule_v1254_other_fw vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java 'X50_V1254_FIRMWARE = "v1.2.54";' 'X50_V1254_FIRMWARE = "v1.2.64";'
mut rule_none_accepts vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HashRule.java '        base = null;' '        base = GmpfHash.X50;'
mut rule_any_firmware vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HashRule.java 'if (h.equals(hash[i]) && f.equals(firmware[i])) return true;' 'if (h.equals(hash[i])) return true;'
mut rule_prefix vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HashRule.java 'if (h.equals(hash[i]) && f.equals(firmware[i])) return true;' 'if (h.equals(hash[i]) && firmware[i].startsWith(f) && !f.isEmpty()) return true;'
mut rule_fixed_fw vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java 'if (v != (own == null ? version : own.version) || !(own == null ? rule : own.rule).accepted(h, fw)) {' 'if (v != (own == null ? version : own.version) || !(own == null ? rule : own.rule).accepted(h, "v1.2.54")) {'
mut rule_pair_check_off vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HashRule.java '|| !wellFormed(h) || h.equals(base))' ')'
mut rule_codes54_dropped vendors/xgimi/apps/eyeguard/test/run.sh ' --codes "$G/devices/g0111/research/aidl_codes_v1254.tsv"' ''
mut rule_codes1338_dropped vendors/xgimi/apps/eyeguard/test/run.sh ' --codes "$G/devices/g0111/research/aidl_codes_v1338.tsv"' ''
echo "mutate: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
