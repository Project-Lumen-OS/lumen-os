#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the boot gate release/ota/image/lumen_ota.sh, of the watch over a start that never completes
# (lumen_escape.sh) and of the boot rescue of the Z9X (lumen_rescue.sh), with the gate data of every family that has them:
#   hb    devices/g0130/image/ota_gate.conf             the HIDL boot HAL through bootctl, last=fastbootd
#   x50   vendors/xgimi/platforms/mt9681/image/ota_gate.conf             X50, TITAN and RS30: the AIDL boot HAL, last=restart
#   rs20  vendors/xgimi/lines/rs20/image/ota_gate.conf  RS 20 and T10: the same with gmpf_main
#   z9x   devices/g0082/image/ota_gate.conf             the same, and the boot rescue runs before the gate
# The cases of the gate run for hb and z9x, one for each way to the boot HAL. Those of a first start run for all of them.
# POSIX sh, on macOS or Linux, no projector:
#   sh tools/devices/test/lumen_ota_test.sh             every case, the scripts under sh, dash and ksh (those present)
#   SH=dash sh tools/devices/test/lumen_ota_test.sh     only under that shell (ksh: ksh93, a relative of the
#                                                       device's mksh, builtin sleep dropped)
#   sh tools/devices/test/lumen_ota_test.sh first_      only the cases whose name starts with this
#   sh tools/devices/test/lumen_ota_test.sh x50:first_  the same for one family
# Each case gets a fresh temp dir: a fake root (LUMEN_OTA_ROOT: metadata/, data/system, system/bin/bootctl for the HB,
# system/etc/lumen/ota_gate.conf, proc/uptime, dev/block/by-name) and the stub state (Z9X_T: props, misc.img with the
# bootloader_control struct at 0x800, hal/ faults, logcat, setprop.log, hal.log). stubs/bootctl_twin is the boot HAL of
# both ways, as bootctl and as 'service call', on that one misc. The other stubs (release/ota/test/stubs: getprop, setprop,
# log, timeout, pidof, sync) are copied, read only; sleep is this file's own: it records the request, moves /proc/uptime of
# the fake root on (simulated time), sets sys.boot_completed=1 once uptime reaches $Z9X_T/complete_at, and ends a loop that
# never stops after 400 sleeps (or $Z9X_T/sleep_cap; a failure unless the case expects it). A start is simulated in init's
# order: the bootloader (bootctl_twin twin-boot: U-Boot ab_select_slot on misc, one try of an unsuccessful slot) ->
# on the Z9X lumen_rescue.sh count (on init) -> lumen_ota.sh count (post-fs-data) -> lumen_ota.sh decide (the rc trigger on
# sys.lumen.ota=pending) -> lumen_ota.sh verifier (zygote-start); a reboot request (sys.powerctl) ends it like init would.
# complete() = sys.boot_completed=1: on the Z9X lumen_rescue.sh ok, and lumen_ota.sh health while sys.lumen.ota=pending.
# Every case fails on any output of the scripts (stderr included), on a property value the real setprop would refuse
# (> 91 bytes), when count called the boot HAL, and when a run changed any file of the fake root outside the state folders
# of the scripts and /data/system (no partition path is ever written; the misc state the HAL keeps lives outside it).
# Exit status 0 only when every case passes. Never touches anything outside its temp dir.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../.." && pwd)
IMG=${LUMEN_OTA_IMG:-$G/release/ota/image}   # LUMEN_OTA_IMG: a scratch copy (lumen_ota_next_mutate.py)
ZSTUBS=$G/release/ota/test/stubs
TWIN=$HERE/stubs/bootctl_twin
ONLY=${1-}

if [ -z "${SH-}" ]; then   # every shell present, one run each
  rc=0
  for s in sh dash ksh; do
    command -v "$s" >/dev/null 2>&1 || { echo "($s not found, skipped)"; continue; }
    [ "$s" = sh ] && [ "$(readlink "$(command -v sh)")" = dash ] && { echo "(sh is dash here)"; continue; }
    SH=$s sh "$0" "$@" || rc=1
  done
  exit $rc
fi
# ksh93 (the ksh of macOS) has a builtin sleep the run drops; a ksh that is mksh (Debian's ksh, the device's own shell)
# has none and runs the scripts as they are
KSH93=; [ "${SH##*/}" = ksh ] && ksh -c 'builtin -d sleep' 2>/dev/null && KSH93=1

WORK=$(mktemp -d "${TMPDIR:-/tmp}/lumen_ota_test.XXXXXX") || exit 1
trap 'chmod -R u+w "$WORK" 2>/dev/null; rm -rf "$WORK"' EXIT
BIN=$WORK/bin
mkdir -p "$BIN"
for f in getprop setprop log timeout pidof sync; do
  cp "$ZSTUBS/$f" "$BIN/$f" && chmod 755 "$BIN/$f"
done
printf '%s\n' '#!/bin/sh' \
  '# lumen_ota_test.sh sleep stub: returns at once; simulated time on /proc/uptime of the fake root' \
  'echo "$*" >> "$Z9X_T/sleep.log"' \
  'u=; read -r u _ < "$LUMEN_OTA_ROOT/proc/uptime"; u=$(( ${u%%.*} + ${1%%.*} ))' \
  'echo "$u.00 1.00" > "$LUMEN_OTA_ROOT/proc/uptime"' \
  'c=; [ -f "$Z9X_T/complete_at" ] && read -r c < "$Z9X_T/complete_at"' \
  'if [ -n "$c" ] && [ "$u" -ge "$c" ]; then "$(dirname "$0")/setprop" sys.boot_completed 1; fi' \
  'm=400; [ -f "$Z9X_T/sleep_cap" ] && read -r m < "$Z9X_T/sleep_cap"' \
  'if [ "$(grep -c . "$Z9X_T/sleep.log")" -ge "$m" ]; then : > "$Z9X_T/capped"; "$(dirname "$0")/setprop" sys.boot_completed 1; fi' \
  'exit 0' > "$BIN/sleep"
chmod 755 "$BIN/sleep"
# the twin through the real interpreter (a version-manager shim costs ~0.3 s per call), as the fake root's bootctl
PY=$(python3 -c 'import sys; print(sys.executable)') || exit 1
printf '#!/bin/sh\nexec "%s" "%s" "$@"\n' "$PY" "$TWIN" > "$WORK/bootctl"
printf '#!/bin/sh\nexec "%s" "%s" service "$@"\n' "$PY" "$TWIN" > "$BIN/service"
chmod 755 "$WORK/bootctl" "$BIN/service"
PASS=0; FAIL=0; CASE=; CFAIL=0; T=; R=; EXPECT_CAP=

# ------------------------------------------------------------------ the families
family() {  # name -> FAM, its CONF and what the cases ask of it: HK (hal), LAMP, LAST; RESCUE=1: its image has lumen_rescue.sh
  FAM=$1; RESCUE=
  case "$1" in
    hb) CONF=$G/devices/g0130/image/ota_gate.conf ;;
    x50) CONF=$G/vendors/xgimi/platforms/mt9681/image/ota_gate.conf ;;
    rs20) CONF=$G/vendors/xgimi/lines/rs20/image/ota_gate.conf ;;
    z9x) CONF=$G/devices/g0082/image/ota_gate.conf; RESCUE=1 ;;
  esac
  HK=$(sed -n 's/^hal=//p' "$CONF"); LAMP=$(sed -n 's/^lamp=//p' "$CONF"); LAST=$(sed -n 's/^last=//p' "$CONF")
}

# ------------------------------------------------------------------ fixtures
begin() {  # case name: fresh root; slot a runs Lumen (marked), slot b holds the stock leftovers; a healthy system
  CASE=$FAM:$1; CFAIL=0; EXPECT_CAP=; EXPECT_NEXT=
  T=$WORK/$FAM/$1; R=$T/root
  mkdir -p "$T/hal" "$R/metadata/ota" "$R/metadata/lumen_ota" "$R/data/system" "$R/system/bin" \
    "$R/system/etc/lumen" "$R/proc" "$R/dev/block/by-name"
  echo "12.34 5.67" > "$R/proc/uptime"
  printf '%s\n' ro.boot.slot_suffix=_a ro.lumen.build_id=lumen-hb-1.0.8-202611040000 \
    init.svc.zygote=running init.svc.surfaceflinger=running "init.svc.$LAMP=running" \
    sys.system_server.start_count=1 sys.lumen.blobs=ok > "$T/props"
  echo org.lumen.projector > "$T/procs"
  cp "$CONF" "$R/system/etc/lumen/ota_gate.conf"
  cp "$IMG/lumen_ota.sh" "$R/system/etc/lumen/lumen_ota.sh"    # lumen_escape.sh runs 'lumen_ota.sh escape'
  [ "$HK" = aidl ] || with_bootctl
  # the HB misc as read on a tester's unit: a = 15/2/successful, b = 14/3
  twin twin-init a=15/2/1 b=14/3/0
  : > "$T/hal.log"; : > "$T/setprop.log"; : > "$T/logcat"; : > "$T/out"; : > "$T/uv.log"; : > "$T/sleep.log"
  printf '#!/bin/sh\necho "ran $*" >> "$Z9X_T/uv.log"\n' > "$R/system/bin/update_verifier"
  chmod 755 "$R/system/bin/update_verifier"
  for p in boot_a boot_b vbmeta_a vbmeta_b misc super; do echo "$p" > "$R/dev/block/by-name/$p"; done
}
with_bootctl() { cp "$WORK/bootctl" "$R/system/bin/bootctl" && chmod 755 "$R/system/bin/bootctl"; }
twin() { Z9X_T=$T "$PY" "$TWIN" "$@"; }
ota_to_b() {  # update_engine on slot a wrote slot b (unbootable while writing, then setActiveBootSlot(1)); reboot
  printf _a > "$R/metadata/ota/snapshot-boot"
  twin twin-set a=14/2/1 b=15/6/0 merge=2
}
conf_set() {  # key value: change one line of the fake root's ota_gate.conf
  awk -v k="$1" -v v="$2" 'index($0, k "=") == 1 { print k "=" v; next } { print }' \
    "$R/system/etc/lumen/ota_gate.conf" > "$T/conf.tmp" && mv "$T/conf.tmp" "$R/system/etc/lumen/ota_gate.conf"
}

# (the misc of the tostock cases is a symlink to the twin's misc.img, so its BCB is checked by the cases themselves)
snap() { (cd "$R" && find . \( -path ./metadata/lumen_ota -o -path ./metadata/lumen_ota_v1 -o -path ./metadata/z9x_ota -o -path ./metadata/lumen_rescue -o -path ./metadata/z9x_rescue -o -path ./metadata/lumen_live_next -o -path ./data/system -o -path ./proc \) -prune -o -type f -exec cksum {} + | LC_ALL=C sort); }
run() {
  s=$1; shift
  snap > "$T/snap.before"
  if [ -n "$KSH93" ]; then   # ksh93 (mksh's relative): drop its builtin sleep, the stub must answer
    env LUMEN_OTA_ROOT="$R" Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" ksh -c 'builtin -d sleep; f=$1; shift; . "$f"' ksh "$IMG/$s" "$@" >> "$T/out" 2>&1
  else env LUMEN_OTA_ROOT="$R" Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" $SH "$IMG/$s" "$@" >> "$T/out" 2>&1; fi
  snap > "$T/snap.after"
  cmp -s "$T/snap.before" "$T/snap.after" || fail "$s $*: changed a file outside the state folders and data/system: $(diff "$T/snap.before" "$T/snap.after" | grep '^[<>]' | head -3 | tr '\n' ' ')"
}
gate() { run lumen_ota.sh "$@"; }
escape() { run lumen_escape.sh; }
resc() { [ -z "$RESCUE" ] || run lumen_rescue.sh "$@"; }
prop() { Z9X_T=$T "$BIN/getprop" "$1"; }
setp() { awk -v k="$1" 'index($0, k "=") != 1' "$T/props" > "$T/props.tmp"; printf '%s=%s\n' "$1" "$2" >> "$T/props.tmp"; mv "$T/props.tmp" "$T/props"; }
rebooted() { [ -n "$(prop sys.powerctl)" ]; }
hal_calls() { grep -c . "$T/hal.log"; }

new_boot() {  # runtime properties of the last boot are gone; ro.* and init.svc.* stay; uptime starts again
  grep -v -e '^sys\.boot_completed=' -e '^sys\.lumen\.' -e '^sys\.powerctl=' "$T/props" > "$T/props.tmp"
  mv "$T/props.tmp" "$T/props"
  echo "12.34 5.67" > "$R/proc/uptime"
  : > "$T/uv.log"
}
bootloader() {  # the slot the bootloader starts (ro.boot.slot_suffix); 1 = no bootable slot
  BOOTED=$(twin twin-boot) || { BOOTED=none; return 1; }
  setp ro.boot.slot_suffix "$BOOTED"
}
count_only() {  # post-fs-data: lumen_ota.sh count, which must not call the boot HAL
  h0=$(hal_calls)
  gate count
  [ "$(hal_calls)" = "$h0" ] || fail "count called the boot HAL: $(tail -n +$((h0 + 1)) "$T/hal.log" | tr '\n' ';')"
}
boot() {  # one start, in init's order
  new_boot
  bootloader || return 0
  resc count; rebooted && return 0
  count_only; rebooted && return 0
  [ "$(prop sys.lumen.ota)" = pending ] && gate decide
  rebooted && return 0
  gate verifier
  return 0
}
die_early() {  # a start that dies before post-fs-data (kernel, first-stage mount, the PWM watchdog): one try gone
  new_boot; bootloader
}
complete() {  # sys.boot_completed=1 (lumen_ota.rc trigger)
  setp sys.boot_completed 1
  resc ok
  [ "$(prop sys.lumen.ota)" = pending ] && gate health
  return 0
}

# ------------------------------------------------------------------ assertions
fail() { echo "  FAIL [$CASE] $*"; CFAIL=1; }
eq() { [ "$2" = "$3" ] || fail "$1: got '$2', want '$3'"; }
expect_prop() { eq "$1" "$(prop "$1")" "$2"; }
expect_reboot() { eq "reboot request" "$(prop sys.powerctl)" "$1"; }     # '' = none
expect_file() { eq "$1" "$(cat "$R/metadata/$1" 2>/dev/null)" "$2"; }
expect_nofile() { [ ! -e "$R/metadata/$1" ] || fail "$1 exists: $(cat "$R/metadata/$1")"; }
expect_word1() { eq "first word of $1" "$(awk '{print $1; exit}' "$R/metadata/$1" 2>/dev/null)" "$2"; }
expect_hal() { grep -qx "hal $1" "$T/hal.log" || fail "no boot HAL call '$1' (calls: $(tr '\n' ';' < "$T/hal.log"))"; }
expect_no_hal() { if grep -q "^hal $1\$" "$T/hal.log" || grep -q "^hal $1 " "$T/hal.log"; then fail "boot HAL call $1 made"; fi; }
expect_no_hal_at_all() { [ ! -s "$T/hal.log" ] || fail "boot HAL called: $(tr '\n' ';' < "$T/hal.log")"; }
expect_slots() { eq "misc slots" "$(twin twin-show)" "$1"; }
expect_log() { grep -q "$1" "$R/metadata/lumen_ota/log.txt" 2>/dev/null || fail "lumen_ota/log.txt lacks '$1'"; }
expect_failed() {  # verb slot [rest]: the log line of a boot HAL call that failed, in the words of this family's way to the HAL
  case "$HK:$1" in
    bootctl:*) w="bootctl $1 $2" ;; aidl:is-slot-bootable) w="boot HAL call 6 $2" ;;
    aidl:is-slot-marked-successful) w="boot HAL call 7 $2" ;; *) w="?" ;;
  esac
  expect_log "$w failed${3-}"
}
expect_last() {  # first|marked|unknown [n]: the last step of this family for a slot that never completed a start (its nth
                 # restart in a row), that completed one before, or whose state the boot HAL does not tell
  case "$LAST:$1" in
    fastbootd:*) expect_reboot reboot,fastboot; expect_logcat "rebooting into fastbootd" ;;
    restart:first) expect_reboot reboot,lumen-ota-stuck; expect_file lumen_ota/restarts "${2:-1} $BOOTED" ;;
    restart:marked) expect_reboot ""; expect_log "completed a start before (marked successful): it stays as it is"; expect_nofile lumen_ota/restarts ;;
    restart:unknown) expect_reboot ""; expect_log "is marked (boot HAL): it stays as it is"; expect_nofile lumen_ota/restarts ;;
    *) fail "ota_gate.conf: last=$LAST" ;;
  esac
}
expect_logcat() { grep -q "$1" "$T/logcat" || fail "logcat lacks '$1'"; }
expect_uv() { if [ "$1" = ran ]; then [ -s "$T/uv.log" ] || fail "update_verifier not run"
              else [ ! -s "$T/uv.log" ] || fail "update_verifier ran"; fi; }
end() {
  [ ! -s "$T/out" ] || fail "script output: $(head -5 "$T/out" | tr '\n' ' ')"
  ! grep -q '^TOO_LONG' "$T/setprop.log" || fail "a property value longer than 91 bytes: $(grep '^TOO_LONG' "$T/setprop.log")"
  if [ -e "$T/capped" ] && [ -z "$EXPECT_CAP" ]; then fail "a loop ran into the test's sleep cap"; fi
  # Lumen OS Live's reinstall request (lumen_ota.sh next) is the one file outside metadata/lumen_ota a case may make
  if [ -e "$R/metadata/lumen_live_next" ] && [ -z "$EXPECT_NEXT" ]; then fail "metadata/lumen_live_next written"; fi
  # state files are written whole (a temp file, then one rename): no temp file may stay behind
  tl=$(find "$R/metadata" "$R/data" -name '*.tmp' 2>/dev/null | sed "s|^$R/||" | tr '\n' ' ')
  [ -z "$tl" ] || fail "temp files left: $tl"
  if [ "$CFAIL" = 0 ]; then PASS=$((PASS + 1)); echo "ok   $CASE"
  else
    FAIL=$((FAIL + 1)); echo "FAIL $CASE"
    for f in lumen_ota lumen_rescue; do [ -f "$R/metadata/$f/log.txt" ] && sed "s/^/     $f| /" "$R/metadata/$f/log.txt"; done
  fi
}

# ================================================================== the gate: hb and z9x
# ------------------------------------------------------------------ gate: normal boots
case_gate_normal_boot() {
  begin gate_normal_boot
  boot
  expect_prop sys.lumen.ota none; expect_prop sys.lumen.slot _a; expect_reboot ""
  expect_uv ran; expect_no_hal_at_all
  complete
  gate health; gate watch
  expect_prop sys.lumen.ota none; expect_reboot ""; expect_no_hal_at_all
  expect_file ../data/system/lumen_pkgcache.build_id lumen-hb-1.0.8-202611040000
  expect_slots "a=15/2/1 b=14/3/0 merge=0"
  end
}
case_gate_info_vbmeta() {
  begin gate_info_vbmeta
  { printf AVB0; dd if=/dev/zero bs=1 count=116 2>/dev/null; printf '\000\000\000\003'; } > "$R/dev/block/by-name/vbmeta_b"
  printf 'XXXX' > "$R/dev/block/by-name/vbmeta_a"
  gate info
  expect_prop sys.lumen.vbmeta_other.flags 3; expect_prop sys.lumen.vbmeta_cur.flags none; expect_no_hal_at_all
  end
}
case_gate_kill_switch() {
  begin gate_kill_switch
  ota_to_b; setp ro.lumen.ota.gate 0
  boot
  expect_prop sys.lumen.ota none; expect_uv ran; expect_no_hal_at_all; expect_nofile lumen_ota/attempts
  gate decide                                                   # a probe request: refused, no HAL call
  expect_prop sys.lumen.ota.hal "bad:gate off"; expect_no_hal_at_all
  end
}

# ------------------------------------------------------------------ gate: an update slot
case_gate_ota_vold_marks_first() {
  begin gate_ota_vold_marks_first
  ota_to_b
  boot
  eq booted "$BOOTED" _b
  expect_prop sys.lumen.ota pending; expect_prop sys.lumen.ota.attempt 1; expect_file lumen_ota/attempts "1 _b"
  expect_hal "is-slot-marked-successful 1"; expect_uv "not run"; expect_reboot ""
  expect_prop sys.lumen.ota.hal ok; expect_prop sys.lumen.ota.marked 0; expect_prop sys.lumen.ota.merge snapshotted
  twin twin-set b=15/1/1 merge=3                                 # vold commits the checkpoint, the merge starts
  complete
  expect_prop sys.lumen.ota merging; expect_reboot ""; expect_nofile lumen_ota/attempts
  expect_word1 lumen_ota/no_rollback _b; expect_no_hal mark-boot-successful; expect_no_hal set-active-boot-slot
  expect_log "marked successful (by vold at boot_completed)"; expect_log "health checks passed"
  grep -qx 90 "$T/sleep.log" || fail "no 90 s health delay"
  end
}
case_gate_ota_vold_marks_unhealthy() {
  begin gate_ota_vold_marks_unhealthy
  ota_to_b; boot
  twin twin-set b=15/1/1 merge=0; setp "init.svc.$LAMP" stopped
  complete
  expect_prop sys.lumen.ota unhealthy; expect_prop sys.lumen.ota.why "$LAMP (lamp/fans) not running"
  expect_reboot ""; expect_no_hal set-active-boot-slot
  end
}
case_gate_ota_unmarked_healthy_mark() {
  begin gate_ota_unmarked_healthy_mark
  ota_to_b; boot; complete
  expect_hal mark-boot-successful; expect_prop sys.lumen.ota marked; expect_prop sys.lumen.ota.why ""; expect_reboot ""
  expect_slots "a=14/2/1 b=15/1/1 merge=2"; expect_nofile lumen_ota/attempts
  end
}
case_gate_ota_unmarked_unhealthy_rollback() {
  begin gate_ota_unmarked_unhealthy_rollback
  ota_to_b; boot
  setp sys.system_server.start_count 3
  complete
  expect_reboot reboot,lumen-ota-rollback; expect_prop sys.lumen.ota rollback; expect_hal "set-active-boot-slot 0"
  expect_hal get-active-boot-slot; expect_slots "a=15/6/1 b=14/5/0 merge=2"
  grep -q ' _b health: system_server restarted (3)$' "$R/metadata/lumen_ota/rolledback" || fail "rolledback: $(cat "$R/metadata/lumen_ota/rolledback")"
  boot                                                           # the bootloader takes a; the indicator still says _a
  eq booted "$BOOTED" _a
  expect_prop sys.lumen.ota rolledback; expect_nofile lumen_ota/rolledback; expect_nofile lumen_ota/attempts
  end
}
case_gate_ota_4th_attempt_rollback() {
  begin gate_ota_4th_attempt_rollback
  ota_to_b
  for i in 1 2 3; do boot; expect_reboot ""; expect_prop sys.lumen.ota.attempt $i; done
  boot
  expect_reboot reboot,lumen-ota-rollback; expect_prop sys.lumen.ota rollback; expect_hal "set-active-boot-slot 0"
  expect_hal "is-slot-bootable 0"; expect_slots "a=15/6/1 b=14/2/0 merge=2"
  boot
  eq booted "$BOOTED" _a; expect_reboot ""; expect_prop sys.lumen.ota rolledback
  expect_log "booted _a after a failed update of _b: boot attempts"
  complete; expect_prop sys.lumen.ota rolledback
  end
}
case_gate_test_fail_drill() {
  begin gate_test_fail_drill
  ota_to_b; setp ro.lumen.ota.test_fail 1
  boot
  expect_reboot reboot,lumen-ota-rollback; expect_prop sys.lumen.ota.attempt 1
  end
}
case_gate_mark_request() {
  begin gate_mark_request
  ota_to_b; boot
  gate mark
  expect_prop sys.lumen.ota marked; expect_hal mark-boot-successful; [ ! -s "$T/sleep.log" ] || fail "mark request slept"
  end
}
case_gate_restart_during_merge() {
  begin gate_restart_during_merge
  ota_to_b; twin twin-set b=15/1/1 merge=3
  boot
  expect_prop sys.lumen.ota merging; expect_nofile lumen_ota/attempts; expect_word1 lumen_ota/no_rollback _b
  expect_prop sys.lumen.ota.attempt ""; expect_uv ran; expect_reboot ""
  end
}
case_gate_deadline_rollback() {
  begin gate_deadline_rollback
  ota_to_b; boot
  gate watch
  expect_reboot reboot,lumen-ota-rollback; expect_prop sys.lumen.ota rollback
  eq "watch sleeps" "$(grep -c . "$T/sleep.log")" 48
  end
}
case_gate_deadline_boot_completed() {
  begin gate_deadline_boot_completed
  ota_to_b; boot; setp sys.boot_completed 1
  gate watch
  expect_reboot ""; expect_prop sys.lumen.ota pending
  end
}

# ------------------------------------------------------------------ gate: boot HAL failures
case_gate_hal_down_no_rollback() {
  begin gate_hal_down_no_rollback
  ota_to_b; touch "$T/hal/down"
  for i in 1 2 3 4; do boot; expect_reboot ""; done
  expect_prop sys.lumen.ota pending; expect_prop sys.lumen.ota.attempt 4; expect_uv "not run"
  expect_word1 lumen_ota/no_rollback _b; expect_prop sys.lumen.ota.hal "bad:current slot unknown"
  expect_prop sys.lumen.ota.why "no rollback: cannot read whether slot _b is marked (boot HAL)"
  if [ "$HK" = bootctl ]; then expect_failed is-slot-marked-successful 1 " (rc 70): Failed to get bootctl module."
  else expect_failed is-slot-marked-successful 1 " (rc 10): service: Service android.hardware.boot.IBootControl/default does not exist"; fi
  setp sys.system_server.start_count 8                           # crash loop on the 4th start: the gate gave up
  escape
  expect_last unknown
  if [ -n "$RESCUE" ]; then                                      # the 5th start: nobody waits for the gate any more
    boot; expect_reboot reboot,fastboot; expect_file lumen_rescue/count "0 _b"
    grep -q "RESCUE: 4 starts of _b in a row" "$R/metadata/lumen_rescue/log.txt" || fail "no RESCUE line"
  fi
  end
}
hal_fault_case() {  # name fault-file: is-slot-marked-successful answers badly -> unknown, never a rollback
  begin "$1"
  ota_to_b; touch "$T/hal/$2"
  printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_reboot ""; expect_prop sys.lumen.ota pending; expect_no_hal set-active-boot-slot
  expect_failed is-slot-marked-successful 1; expect_word1 lumen_ota/no_rollback _b
  expect_prop sys.lumen.ota.hal "bad:marked unknown"
  end
}
case_gate_hal_exception() { hal_fault_case gate_hal_exception err_is-slot-marked-successful; }
case_gate_hal_multiline() { hal_fault_case gate_hal_multiline multi_is-slot-marked-successful; }
case_gate_hal_garbled() { hal_fault_case gate_hal_garbled garble_is-slot-marked-successful; }
case_gate_hal_hang() {
  begin gate_hal_hang
  ota_to_b; touch "$T/hal/hang"; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_reboot ""; expect_prop sys.lumen.ota pending; expect_word1 lumen_ota/no_rollback _b
  expect_failed is-slot-marked-successful 1 " (rc 124)"; expect_prop sys.lumen.ota.hal "bad:current slot unknown"
  end
}
case_gate_setactive_fails() {
  begin gate_setactive_fails
  ota_to_b; touch "$T/hal/err_set-active-boot-slot"; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_reboot ""; expect_prop sys.lumen.ota pending; expect_hal "set-active-boot-slot 0"
  expect_prop sys.lumen.ota.why "no rollback: setActiveBootSlot(0) failed"
  end
}
case_gate_setactive_ignored() {
  begin gate_setactive_ignored
  ota_to_b; touch "$T/hal/ignore_set-active-boot-slot"; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_reboot ""; expect_hal get-active-boot-slot; expect_log "active slot reads 1 after set"
  end
}
case_gate_setactive_odd_reply() {   # the switch happened, the reply shape is not the expected one
  begin gate_setactive_odd_reply
  ota_to_b; touch "$T/hal/odd_set-active-boot-slot"; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_reboot reboot,lumen-ota-rollback; expect_slots "a=15/6/1 b=14/5/0 merge=2"
  expect_log "reply not understood, but the active slot reads 0"
  end
}
case_gate_other_not_bootable() {
  begin gate_other_not_bootable
  ota_to_b; twin twin-set a=14/0/0; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_reboot ""; expect_no_hal set-active-boot-slot; expect_prop sys.lumen.ota.why "no rollback: slot _a is not bootable"
  end
}
case_gate_cancelled_no_rollback() {   # 'lumen-install rescue' cancelled the update and re-flashed system
  begin gate_cancelled_no_rollback
  ota_to_b; twin twin-set merge=4; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_reboot ""; expect_no_hal set-active-boot-slot; expect_prop sys.lumen.ota pending
  expect_prop sys.lumen.ota.why "no rollback: the update was cancelled (system written again)"
  expect_word1 lumen_ota/no_rollback _b
  end
}
case_gate_stale_no_rollback() {   # left by an earlier update of this slot
  begin gate_stale_no_rollback
  ota_to_b; echo "_b setActiveBootSlot(0) failed" > "$R/metadata/lumen_ota/no_rollback"
  boot
  expect_nofile lumen_ota/no_rollback; expect_log "no_rollback of an earlier update of _b removed"
  for i in 2 3; do boot; expect_reboot ""; done
  boot
  expect_reboot reboot,lumen-ota-rollback; expect_prop sys.lumen.ota.attempt 4
  end
}
case_gate_mark_fails_no_reboot() {   # 1.0.0 on the Z9X, 2026-10-08: the mark failed -> needless "rollback"
  begin gate_mark_fails_no_reboot
  ota_to_b; touch "$T/hal/err_mark-boot-successful"
  boot; complete
  expect_reboot ""; expect_no_hal set-active-boot-slot; expect_prop sys.lumen.ota unhealthy
  expect_prop sys.lumen.ota.why "healthy, but markBootSuccessful failed (boot HAL)"
  end
}
case_gate_deadline_hal_down_stuck() {
  begin gate_deadline_hal_down_stuck
  ota_to_b; boot; touch "$T/hal/down"
  gate watch
  expect_reboot reboot,lumen-ota-stuck; expect_word1 lumen_ota/no_rollback _b
  end
}
case_gate_bootctl_errors() {
  begin gate_bootctl_errors
  ota_to_b; touch "$T/hal/bootctl_fail"; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_reboot ""; expect_prop sys.lumen.ota pending
  expect_failed is-slot-marked-successful 1
  end
}
case_aidl_bootctl_fallback() {   # hal=aidl: bootctl answers where the service does not, when the image has one
  begin aidl_bootctl_fallback
  with_bootctl; ota_to_b; touch "$T/hal/service_down"
  boot
  expect_prop sys.lumen.ota pending; expect_failed is-slot-marked-successful 1; expect_hal "is-slot-marked-successful 1"
  complete
  expect_prop sys.lumen.ota marked; expect_slots "a=14/2/1 b=15/1/1 merge=2"
  end
  begin aidl_bootctl_fallback_rollback
  with_bootctl; ota_to_b; touch "$T/hal/service_down"; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_reboot reboot,lumen-ota-rollback; expect_slots "a=15/6/1 b=14/5/0 merge=2"
  end
}
older_state() { cat "$R/metadata/$1/$2" 2>/dev/null; }
case_aidl_older_image() {   # an update from an image with the first gate of the Z9X: that gate reads its own folder afterwards
  for old in lumen_ota_v1 z9x_ota; do   # lumen-compat(3.0)
    begin "aidl_older_image_$old"
    mkdir -p "$R/metadata/$old"
    # what an update to b left before that failed: the older image told its updater and cleaned its own folder alone
    printf '4 _b\n' > "$R/metadata/lumen_ota/attempts"; echo "20261224-101010 _b boot attempts" > "$R/metadata/lumen_ota/rolledback"
    ota_to_b
    for i in 1 2 3; do boot; expect_reboot ""; expect_prop sys.lumen.ota.attempt $i; done
    eq "attempts of the older gate" "$(older_state $old attempts)" "3 _b"
    boot
    expect_reboot reboot,lumen-ota-rollback
    case "$(older_state $old rolledback)" in *" _b boot attempts") ;; *) fail "rolledback of the older gate: $(older_state $old rolledback)" ;; esac
    end
    begin "aidl_older_image_gone_$old"
    mkdir -p "$R/metadata/$old"; ota_to_b; boot; twin twin-set b=15/1/1 merge=3; complete
    eq "no_rollback of the older gate" "$(older_state $old no_rollback)" "_b marked successful"; expect_nofile "$old/attempts"
    rm -f "$R/metadata/ota/snapshot-boot"; twin twin-set merge=0   # the merge is done
    boot; expect_prop sys.lumen.ota none; expect_nofile "$old"
    end
  done
}

# ------------------------------------------------------------------ gate: what the updater is told after a restart
case_gate_rolledback_only_when_real() {
  begin gate_rolledback_only_when_real
  echo "20261008-215339 _a mark failed" > "$R/metadata/lumen_ota/rolledback"   # left by an update of this slot
  echo "1" > "$R/metadata/lumen_ota/attempts"                                  # no slot named
  boot                                                       # slot _a, merge done, no indicator
  expect_prop sys.lumen.ota none; expect_nofile lumen_ota/rolledback; expect_nofile lumen_ota/attempts
  expect_log "nothing was rolled back"; expect_no_hal_at_all
  end
}
case_gate_bootloader_fallback() {   # the slot dies before post-fs-data until the bootloader's tries run out
  begin gate_bootloader_fallback
  ota_to_b
  boot; boot; expect_prop sys.lumen.ota.attempt 2; expect_reboot ""
  for i in 1 2 3 4; do die_early; eq "start $i" "$BOOTED" _b; done
  boot
  eq booted "$BOOTED" _a; expect_prop sys.lumen.ota rolledback; expect_log "bootloader fallback after 2 attempt(s)"
  expect_slots "a=14/2/1 b=15/0/0 merge=2"
  end
}
case_gate_legacy_attempts() {
  begin gate_legacy_attempts
  echo 2 > "$R/metadata/lumen_ota/attempts"
  boot
  expect_prop sys.lumen.ota none; expect_nofile lumen_ota/attempts
  end
}
case_gate_rollback_did_not_take() {
  begin gate_rollback_did_not_take
  ota_to_b; printf '4 _b\n' > "$R/metadata/lumen_ota/attempts"
  echo "20261009-101010 _b boot attempts" > "$R/metadata/lumen_ota/rolledback"
  boot
  expect_reboot ""; expect_no_hal set-active-boot-slot; expect_prop sys.lumen.ota pending; expect_prop sys.lumen.ota.attempt 5
  expect_file lumen_ota/no_rollback "_b rollback to _a did not take effect"; expect_nofile lumen_ota/rolledback
  expect_log "lumen_escape and the bootloader's tries decide"
  end
}

# ------------------------------------------------------------------ lumen_escape and the gate
escape_after() {  # n: system_server starts, the escape runs on this boot
  setp sys.system_server.start_count "$1"; escape
}
case_escape_8_starts() {   # slot a completed a start before
  begin escape_8_starts
  boot; escape_after 8
  expect_last marked; expect_logcat "lumen_escape: start not completed (system_server starts=8"
  grep -qx 15 "$T/sleep.log" || fail "no 15 s wait before the last step"
  end
}
case_escape_exits_on_completed() {
  begin escape_exits_on_completed
  boot; complete; escape_after 9
  expect_reboot ""; [ ! -s "$T/sleep.log" ] || fail "escape slept after boot_completed"
  end
}
case_escape_normal_boots_never() {
  begin escape_normal_boots_never
  echo 60 > "$T/complete_at"
  i=0
  while [ $i -lt 10 ]; do boot; expect_reboot ""; escape; expect_reboot ""; complete; i=$((i + 1)); done
  expect_prop sys.lumen.ota none; expect_no_hal_at_all
  end
}
case_escape_after_rollback() {   # after a rollback (sys.lumen.ota=rolledback) the escape acts as before
  begin escape_after_rollback
  ota_to_b; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot; expect_reboot reboot,lumen-ota-rollback
  boot; expect_prop sys.lumen.ota rolledback
  escape_after 8; expect_last marked
  end
}
case_escape_quiet_while_pending() {   # the gate can still act: quiet past 8 starts, but never past 15 min of uptime
  begin escape_quiet_while_pending
  ota_to_b; boot; setp sys.system_server.start_count 9
  escape                                                        # lumen_ota_watch never ran: the 900 s limit ends it
  expect_last first; expect_logcat "the OTA gate acts first"
  eq "quiet log lines" "$(grep -c 'acts first' "$T/logcat")" 1
  expect_logcat "start not completed (system_server starts=9, 900 s)"
  eq "escape sleeps" "$(grep -c . "$T/sleep.log")" 181           # 180 x 5 s, then the 15 s wait
  end
}
case_escape_when_marked() {   # the update slot is marked (merge running) and fails: no waiting
  begin escape_when_marked
  ota_to_b; twin twin-set b=15/1/1 merge=3
  boot; expect_prop sys.lumen.ota merging
  escape_after 8; expect_last marked
  end
}
case_escape_after_no_rollback() {   # no_rollback names this slot: the gate cannot act any more
  begin escape_after_no_rollback
  ota_to_b; twin twin-set a=14/0/0; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot; expect_prop sys.lumen.ota pending; expect_word1 lumen_ota/no_rollback _b
  escape_after 8; expect_last first
  end
}
case_escape_quiet_other_slot_record() {   # a record of the other slot does not end the wait
  begin escape_quiet_other_slot_record
  ota_to_b; boot; echo "_a marked successful" > "$R/metadata/lumen_ota/no_rollback"
  EXPECT_CAP=1; echo 170 > "$T/sleep_cap"                      # 170 x 5 s: still below 15 min of uptime
  escape_after 8
  expect_reboot ""; [ -e "$T/capped" ] || fail "the escape did not wait"
  end
}
case_escape_gate_off() {
  begin escape_gate_off
  ota_to_b; setp ro.lumen.ota.gate 0
  boot; expect_prop sys.lumen.ota none
  expect_no_hal_at_all
  escape_after 8; expect_last first
  end
}
case_gate_unwritable_metadata() {
  begin gate_unwritable_metadata
  ota_to_b; chmod 555 "$R/metadata/lumen_ota"
  if [ -w "$R/metadata/lumen_ota" ]; then echo "     (skipped: running as root)"
  else
    boot
    expect_prop sys.lumen.ota pending; expect_prop sys.lumen.ota.attempt 1; expect_reboot ""
    grep -q 'cannot be written' "$T/logcat" || fail "no 'cannot be written' line"
  fi
  chmod 755 "$R/metadata/lumen_ota"
  end
}
case_gate_corrupt_attempts() {
  begin gate_corrupt_attempts
  ota_to_b; printf 'x\001y _b\n' > "$R/metadata/lumen_ota/attempts"
  boot; expect_prop sys.lumen.ota.attempt 1; expect_file lumen_ota/attempts "1 _b"
  printf '08 _b\n' > "$R/metadata/lumen_ota/attempts"           # a leading zero is not a number here
  boot; expect_prop sys.lumen.ota.attempt 1; expect_reboot ""
  end
  begin gate_missing_state_dir
  ota_to_b; rm -rf "$R/metadata/lumen_ota"
  boot
  expect_prop sys.lumen.ota pending; expect_file lumen_ota/attempts "1 _b"
  end
}
case_gate_log_rotation() {
  begin gate_log_rotation
  dd if=/dev/zero bs=1024 count=70 2>/dev/null | tr '\0' 'x' > "$R/metadata/lumen_ota/log.txt"
  echo lumen-hb-1.0.8-202611040000 > "$R/data/system/lumen_pkgcache.build_id"
  ota_to_b; new_boot; bootloader; count_only
  [ -f "$R/metadata/lumen_ota/log.old" ] || fail "log.txt not rotated"
  eq "new log lines" "$(grep -c . "$R/metadata/lumen_ota/log.txt")" 1
  end
}

# ------------------------------------------------------------------ both together
case_e2e_ota_rollback_then_normal() {
  begin e2e_ota_rollback_then_normal
  ota_to_b
  for i in 1 2 3 4; do boot; done                             # 4th: the gate rolls back
  expect_reboot reboot,lumen-ota-rollback
  boot; eq booted "$BOOTED" _a; expect_reboot ""; expect_prop sys.lumen.ota rolledback
  complete
  boot; expect_prop sys.lumen.ota none; expect_reboot ""      # the indicator still names _a: not an update slot
  end
}
case_e2e_source_slot_also_broken() {   # rollback worked, but the old slot loops as well
  begin e2e_source_slot_also_broken
  ota_to_b
  for i in 1 2 3 4; do boot; done
  boot; eq booted "$BOOTED" _a
  escape_after 8; expect_last marked
  if [ -n "$RESCUE" ]; then
    for i in 2 3; do boot; expect_reboot ""; done
    boot; expect_reboot reboot,fastboot
  fi
  end
}

# ------------------------------------------------------------------ the boot rescue of the Z9X, before the gate
rescue_log() { grep -q "$1" "$R/metadata/lumen_rescue/log.txt" 2>/dev/null || fail "lumen_rescue/log.txt lacks '$1'"; }
case_rescue_123_fastboot() {
  begin rescue_123_fastboot
  for i in 1 2 3; do boot; expect_reboot ""; expect_file lumen_rescue/count "$i _a"; done
  boot
  expect_reboot reboot,fastboot; expect_file lumen_rescue/count "0 _a"
  rescue_log "RESCUE: 3 starts of _a in a row did not complete boot"
  grep -q '^lumen_rescue: RESCUE' "$T/logcat" || fail "no logcat line"
  boot                                                        # fastbootd left by itself
  expect_reboot ""; expect_file lumen_rescue/count "1 _a"
  end
}
case_rescue_reset_on_completed() {
  begin rescue_reset_on_completed
  boot; boot; complete
  expect_file lumen_rescue/count "0 _a"; rescue_log "boot completed on _a (start 2)"
  for i in 1 2 3; do boot; expect_reboot ""; done
  complete; boot; expect_reboot ""
  end
}
case_rescue_slot_change() {
  begin rescue_slot_change
  mkdir -p "$R/metadata/lumen_rescue"; echo "3 _b" > "$R/metadata/lumen_rescue/count"
  boot
  expect_reboot ""; expect_file lumen_rescue/count "1 _a"; rescue_log "slot _b -> _a: count starts over (was 3)"
  end
}
case_rescue_waits_for_the_gate() {
  begin rescue_waits_for_the_gate   # the gate takes the update back at its 4th attempt, which is the rescue's too
  ota_to_b
  for i in 1 2 3 4; do boot; done
  rescue_log "update slot, lumen_ota.sh rolls back first"
  expect_reboot reboot,lumen-ota-rollback; expect_file lumen_rescue/count "4 _b"
  boot; expect_file lumen_rescue/count "1 _a"
  end
  begin rescue_ota_grace_bound      # an update slot that dies before post-fs-data: the gate never runs
  ota_to_b; setp ro.boot.slot_suffix _b
  for i in 1 2 3 4 5 6; do new_boot; resc count; expect_reboot ""; done
  expect_file lumen_rescue/count "6 _b"
  new_boot; resc count
  expect_reboot reboot,fastboot; expect_file lumen_rescue/count "0 _b"
  end
  begin rescue_ota_marked_acts      # the update slot is marked (merge running) and fails: no waiting
  ota_to_b; twin twin-set b=15/1/1 merge=3
  for i in 1 2 3; do boot; expect_reboot ""; done
  expect_prop sys.lumen.ota merging
  boot
  expect_reboot reboot,fastboot
  end
  begin rescue_gate_off_no_wait
  ota_to_b; setp ro.lumen.ota.gate 0
  for i in 1 2 3; do boot; expect_reboot ""; done
  boot; expect_reboot reboot,fastboot; expect_no_hal_at_all
  end
}
case_rescue_kill_switch() {
  begin rescue_kill_switch_prop
  setp ro.lumen.rescue 0
  for i in 1 2 3 4 5; do boot; expect_reboot ""; done
  expect_file lumen_rescue/count "5 _a"; rescue_log "rescue is off"
  end
  begin rescue_kill_switch_file
  mkdir -p "$R/metadata/lumen_rescue"; : > "$R/metadata/lumen_rescue/off"
  for i in 1 2 3 4; do boot; expect_reboot ""; done
  end
  begin rescue_kill_switch_of_an_older_image      # lumen-compat(3.0)
  mkdir -p "$R/metadata/z9x_rescue"; : > "$R/metadata/z9x_rescue/off"; echo "3 _a" > "$R/metadata/z9x_rescue/count"
  boot
  expect_reboot ""; expect_file lumen_rescue/count "4 _a"
  [ -e "$R/metadata/lumen_rescue/off" ] && [ ! -e "$R/metadata/z9x_rescue" ] || fail "the switch of the older image did not move"
  end
}
case_rescue_counter() {
  begin rescue_unwritable
  mkdir -p "$R/metadata/lumen_rescue"; echo "3 _a" > "$R/metadata/lumen_rescue/count"
  chmod 444 "$R/metadata/lumen_rescue/count"; chmod 555 "$R/metadata/lumen_rescue"
  if [ -w "$R/metadata/lumen_rescue" ]; then echo "     (skipped: running as root)"
  else
    new_boot; resc count
    expect_reboot ""; expect_logcat 'cannot be reset: no reboot'
  fi
  chmod 755 "$R/metadata/lumen_rescue"; chmod 644 "$R/metadata/lumen_rescue/count"
  end
  begin rescue_corrupt_counter
  mkdir -p "$R/metadata/lumen_rescue"; printf 'x\001y\n' > "$R/metadata/lumen_rescue/count"
  boot
  expect_reboot ""; expect_file lumen_rescue/count "1 _a"
  end
  begin rescue_missing_counter_ok
  resc ok
  expect_file lumen_rescue/count "0 _a"
  end
  begin rescue_log_rotation
  mkdir -p "$R/metadata/lumen_rescue"
  dd if=/dev/zero bs=1024 count=70 2>/dev/null | tr '\0' 'x' > "$R/metadata/lumen_rescue/log.txt"
  boot
  [ -f "$R/metadata/lumen_rescue/log.old" ] || fail "log.txt not rotated"
  eq "new log lines" "$(grep -c . "$R/metadata/lumen_rescue/log.txt")" 1
  end
}

# ------------------------------------------------------------------ what a run on this computer does not show
# The shell of the projector is another one, and init alone reads the .rc files: without one of these lines a bad update is never taken back, or
# the projector hangs in its boot.
case_syntax() {
  begin syntax
  for s in lumen_ota.sh lumen_escape.sh lumen_rescue.sh; do
    sh -n "$IMG/$s" || fail "sh -n $s"
    if command -v dash >/dev/null 2>&1; then dash -n "$IMG/$s" || fail "dash -n $s"; fi
    # the device shell is mksh, a ksh: ksh93 is stricter about patterns ('(' in ${var#...} opens a group)
    if command -v ksh >/dev/null 2>&1; then ksh -n "$IMG/$s" || fail "ksh -n $s"; fi
    if grep -nE "<<-?[[:space:]]*['\"]?[A-Za-z_]" "$IMG/$s" | grep -v '^[0-9]*:#' | grep -q .; then fail "$s uses a here-document (mksh needs a writable TMPDIR)"; fi
  done
  rc=$IMG/lumen_ota.rc
  grep -q '^    exec u:r:su:s0 root root -- /system/bin/sh /system/etc/lumen/lumen_ota.sh count$' "$rc" || fail "lumen_ota.rc: exec line"
  for m in info decide watch health mark; do
    grep -q "^service lumen_ota_$m /system/bin/sh /system/etc/lumen/lumen_ota.sh $m\$" "$rc" || fail "lumen_ota.rc: service lumen_ota_$m"
  done
  awk '/^on property:sys.lumen.ota=pending$/ { p = 1; next } p && /^    start lumen_ota_decide$/ { d = 1 } /^$/ { p = 0 } END { exit !d }' "$rc" || fail "lumen_ota.rc: pending does not start lumen_ota_decide"
  # no way back on a user's request (2026-11-13: the XGIMI recovery USB stick): no trigger, no service for it
  if grep -n 'tostock\|lumen_ota.sh escape' "$rc" | grep -v ':#' | grep -q .; then fail "lumen_ota.rc: a trigger or service for the way back"; fi
  grep -q '^service lumen_escape /system/bin/sh /system/etc/lumen/lumen_escape.sh$' "$IMG/lumen_escape.rc" || fail "lumen_escape.rc: service line"
  awk '/^on post-fs-data$/ { p = 1; next } p && /^    start lumen_escape$/ { d = 1 } /^$/ { p = 0 } END { exit !d }' "$IMG/lumen_escape.rc" || fail "lumen_escape.rc: not started at post-fs-data"
  grep -q '^    exec u:r:su:s0 root root -- /system/bin/sh /system/etc/lumen/lumen_rescue.sh count$' "$IMG/lumen_rescue.rc" || fail "lumen_rescue.rc: exec line"
  grep -q '^on init$' "$IMG/lumen_rescue.rc" || fail "lumen_rescue.rc: on init"
  grep -q '^service update_verifier /system/bin/sh /system/etc/lumen/lumen_ota.sh verifier$' "$IMG/lumen_update_verifier.rc" || fail "lumen_update_verifier.rc: service line"
  end
}

# ------------------------------------------------------------------ gate: the boot HAL, the data, the state
case_gate_count_zero_hal() {   # count alone, every kind of boot: not one boot HAL call
  begin gate_count_zero_hal
  new_boot; bootloader; count_only; expect_prop sys.lumen.ota none
  ota_to_b; new_boot; bootloader; count_only; expect_prop sys.lumen.ota pending
  twin twin-set b=15/1/1 merge=3; new_boot; bootloader; count_only; expect_prop sys.lumen.ota pending
  printf '9 _b\n' > "$R/metadata/lumen_ota/attempts"; new_boot; bootloader; count_only
  expect_prop sys.lumen.ota pending; expect_reboot ""
  rm -f "$R/system/etc/lumen/ota_gate.conf"; new_boot; bootloader; count_only; expect_prop sys.lumen.ota pending
  expect_no_hal_at_all
  end
}
case_gate_normal_boot_zero_hal() {
  begin gate_normal_boot_zero_hal
  for i in 1 2 3; do boot; complete; gate health; gate watch; gate info; gate verifier; done
  expect_no_hal_at_all; expect_prop sys.lumen.ota.hal ""
  end
}
case_gate_probe_request() {   # sys.lumen.ota.request=probe on a normal boot: facts only, nothing changes
  begin gate_probe_request
  boot; complete
  gate decide
  expect_prop sys.lumen.ota.hal ok; expect_prop sys.lumen.ota.marked 1; expect_prop sys.lumen.ota.merge none
  expect_prop sys.lumen.ota.active _a; expect_prop sys.lumen.ota none; expect_reboot ""
  expect_hal get-current-slot; expect_no_hal set-active-boot-slot; expect_no_hal mark-boot-successful
  expect_nofile lumen_ota/no_rollback; expect_nofile lumen_ota/attempts; expect_slots "a=15/2/1 b=14/3/0 merge=0"
  gate decide; expect_prop sys.lumen.ota.hal ok                   # a second request
  end
}
case_hb_probe_bad() {
  begin hb_probe_bad
  boot; rm -f "$R/system/bin/bootctl"; gate decide
  expect_prop sys.lumen.ota.hal "bad:no bootctl"; expect_prop sys.lumen.ota.marked ""; expect_no_hal_at_all
  end
  begin hb_probe_wrong_current
  boot; setp ro.boot.slot_suffix _b; echo 0 > "$T/hal/current_slot"; gate decide   # the HAL says a, the kernel b
  expect_prop sys.lumen.ota.hal "bad:current slot 0, slot suffix _b"
  end
  begin hb_probe_extra_line
  boot; touch "$T/hal/multi_get-snapshot-merge-status"; gate decide
  expect_prop sys.lumen.ota.hal "bad:merge status unknown"; expect_prop sys.lumen.ota.merge ""
  end
  begin hb_probe_bad_misc
  boot; printf 'XXXX' | dd of="$T/misc.img" bs=1 seek=2076 conv=notrunc 2>/dev/null   # break the CRC
  gate decide
  expect_prop sys.lumen.ota.hal "bad:current slot unknown"; expect_log "Error: bootloader_control in misc is invalid"
  end
}
case_gate_marked_high_attempts() {   # marked with any attempt count: marked or merging, never a rollback
  begin gate_marked_high_attempts
  ota_to_b; twin twin-set b=15/1/1 merge=3; printf '7 _b\n' > "$R/metadata/lumen_ota/attempts"
  setp ro.lumen.ota.test_fail 1
  boot
  expect_prop sys.lumen.ota merging; expect_reboot ""; expect_no_hal set-active-boot-slot; expect_nofile lumen_ota/attempts
  end
  begin gate_marked_no_merge
  ota_to_b; twin twin-set b=15/1/1 merge=0; printf '5 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_prop sys.lumen.ota marked; expect_reboot ""; expect_no_hal set-active-boot-slot
  end
}
case_gate_conf_missing() {
  begin gate_conf_missing
  ota_to_b; rm -f "$R/system/etc/lumen/ota_gate.conf"; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_prop sys.lumen.ota pending; expect_prop sys.lumen.ota.hal bad:conf; expect_reboot ""; expect_no_hal_at_all
  expect_file lumen_ota/no_rollback "_b gate conf missing or invalid"
  expect_prop sys.lumen.ota.why "no rollback: gate conf missing or invalid"
  gate watch; expect_reboot ""
  complete
  expect_prop sys.lumen.ota unhealthy; expect_prop sys.lumen.ota.why "gate conf missing or invalid: not checked, not marked"
  new_boot; bootloader; count_only; gate decide; escape_after 8
  expect_reboot ""; expect_log "names no last step: slot _b stays as it is"
  # one broken line beside a good last=: the HB still ends in fastbootd, the others cannot ask whether the slot is marked
  cp "$CONF" "$R/system/etc/lumen/ota_gate.conf"; conf_set deadline 0
  new_boot; bootloader; count_only; gate decide; escape_after 8
  if [ "$LAST" = fastbootd ]; then expect_reboot reboot,fastboot; else expect_reboot ""; expect_log "gate conf: line .*: deadline: bad value"; fi
  end
}
bad_conf() {  # line... -> the conf with these lines must be refused
  printf '%s\n' "$@" > "$R/system/etc/lumen/ota_gate.conf"
  rm -f "$R/metadata/lumen_ota/no_rollback"; setp sys.lumen.ota pending; setp sys.lumen.ota.hal ""
  gate decide
  [ "$(prop sys.lumen.ota.hal)" = bad:conf ] || fail "conf accepted: $*"
  [ "$(awk '{print $1; exit}' "$R/metadata/lumen_ota/no_rollback" 2>/dev/null)" = _b ] || fail "no no_rollback for: $*"
}
case_gate_conf_invalid() {
  begin gate_conf_invalid
  ota_to_b; boot
  G1="hal=$HK"; G2="health=zygote surfaceflinger $LAMP"; G3="lamp=$LAMP"; G4='ns=ro.lumen'
  G5='max_attempts=3'; G6='deadline=480'; G7='health_delay=90'; G8='start_count_max=4'; G9="last=$LAST"
  bad_conf "$G2" "$G3" "$G4" "$G5" "$G6" "$G7" "$G8" "$G9"                   # hal missing
  bad_conf "$G1" "$G2" "$G3" "$G4" "$G5" "$G6" "$G7" "$G8"                   # last missing
  bad_conf "$G1" "$G2" "$G3" "$G4" "$G5" "$G6" "$G7" "$G8" last=recovery
  bad_conf hal=hidl "$G2" "$G3" "$G4" "$G5" "$G6" "$G7" "$G8" "$G9"
  bad_conf "$G1" "$G1" "$G2" "$G3" "$G4" "$G5" "$G6" "$G7" "$G8" "$G9"       # twice
  bad_conf "$G1" "$G2" "$G3" "$G4" "$G5" "$G6" "$G7" "$G8" "$G9" "extra=1"   # unknown key
  bad_conf "$G1" "$G2" "$G3" "$G4" "$G5" deadline=0480 "$G7" "$G8" "$G9"     # leading zero
  bad_conf "$G1" "$G2" "$G3" "$G4" "$G5" deadline=99999 "$G7" "$G8" "$G9"
  bad_conf "$G1" "$G2" "$G3" "$G4" max_attempts=x "$G6" "$G7" "$G8" "$G9"
  bad_conf "$G1" "$G2" "$G3" "$G4" max_attempts=0 "$G6" "$G7" "$G8" "$G9"
  bad_conf "$G1" "$G2" "$G3" "$G4" "$G5" "$G6" "$G7" start_count_max=1 "$G9"
  bad_conf "$G1" health= "$G4" "$G5" "$G6" "$G7" "$G8" "$G9"
  bad_conf "$G1" 'health=zygote  surfaceflinger' "$G4" "$G5" "$G6" "$G7" "$G8" "$G9"
  bad_conf "$G1" 'health=Zygote' "$G4" "$G5" "$G6" "$G7" "$G8" "$G9"
  bad_conf "$G1" "$G2" lamp=other_main "$G4" "$G5" "$G6" "$G7" "$G8" "$G9"   # not in health
  bad_conf "$G1" "$G2" "$G3" ns=ro.other "$G5" "$G6" "$G7" "$G8" "$G9"
  bad_conf "$G1" "$G2" "$G3" "$G4" "$G5" "$(printf 'deadline=480\r')" "$G7" "$G8" "$G9"
  bad_conf "$G1" "$G2" "$G3" "$G4" "$G5" "$G6" "$G7" "$G8" "$G9" "max_attempts 3"
  bad_conf "$G1" "$G2" "$G3" "$G4" "$G5" "$G6" " $G7" "$G8" "$G9"
  printf '%s\n' "# a comment" "" "$G1" "$G2" "$G3" "$G4" "$G5" "$G6" "$G7" "$G8" "$G9" > "$R/system/etc/lumen/ota_gate.conf"
  setp sys.lumen.ota.hal ""; gate decide; expect_prop sys.lumen.ota.hal ok
  printf '%s\n' "$G1" "$G2" "$G4" "$G5" "$G6" "$G7" "$G9" > "$R/system/etc/lumen/ota_gate.conf"
  printf '%s' "$G8" >> "$R/system/etc/lumen/ota_gate.conf"                  # no lamp, no final newline
  setp sys.lumen.ota.hal ""; gate decide; expect_prop sys.lumen.ota.hal ok
  expect_no_hal set-active-boot-slot; expect_reboot ""
  end
}
case_gate_start_count_rollback() {   # a crash loop: system_server started 4 times while pending
  begin gate_start_count_below
  ota_to_b; boot
  setp sys.system_server.start_count 3; echo 60 > "$T/complete_at"
  gate watch                                                    # 3 starts: no rollback; the boot completes
  expect_reboot ""; expect_prop sys.lumen.ota pending
  end
  begin gate_start_count_rollback
  ota_to_b; boot
  setp sys.system_server.start_count 4
  gate watch
  expect_reboot reboot,lumen-ota-rollback; [ ! -s "$T/sleep.log" ] || fail "watch slept before the rollback"
  grep -q ' _b system_server restarted (4 starts)$' "$R/metadata/lumen_ota/rolledback" || fail "rolledback: $(cat "$R/metadata/lumen_ota/rolledback" 2>/dev/null)"
  boot; eq booted "$BOOTED" _a; expect_prop sys.lumen.ota rolledback
  end
  begin gate_start_count_no_rollback
  ota_to_b; twin twin-set a=14/0/0; boot
  setp sys.system_server.start_count 5
  gate watch                                                    # rollback impossible: the deadline, then stuck
  expect_reboot reboot,lumen-ota-stuck; expect_word1 lumen_ota/no_rollback _b
  eq "set-active calls" "$(grep -c '^hal set-active-boot-slot' "$T/hal.log")" 0
  end
}
case_gate_lamp_service_missing() {
  begin gate_lamp_service_missing
  ota_to_b; boot; setp "init.svc.$LAMP" restarting
  complete
  expect_reboot reboot,lumen-ota-rollback
  grep -q " _b health: $LAMP (lamp/fans) not running\$" "$R/metadata/lumen_ota/rolledback" || fail "rolledback: $(cat "$R/metadata/lumen_ota/rolledback" 2>/dev/null)"
  end
  begin gate_soft_checks_only_logged
  ota_to_b; boot; : > "$T/procs"; setp sys.lumen.blobs none
  complete
  expect_prop sys.lumen.ota marked; expect_log "soft: org.lumen.projector not running"; expect_log "soft: sys.lumen.blobs=none"
  end
}
case_gate_build_id_cache() {   # count only renames the cache (init waits for it); info deletes it in the background
  begin gate_build_id_cache
  DS=$R/data/system
  mkdir -p "$DS/package_cache/x"; : > "$DS/package_cache/x/f"
  boot
  [ ! -d "$DS/package_cache" ] || fail "package_cache kept on a new build"
  [ -f "$DS/package_cache.lumen_old/x/f" ] || fail "package_cache not set aside"
  expect_file ../data/system/lumen_pkgcache.build_id lumen-hb-1.0.8-202611040000; expect_log "package parse cache set aside"
  gate info
  [ ! -e "$DS/package_cache.lumen_old" ] || fail "info did not delete the old cache"; expect_log "old package parse cache deleted"
  mkdir -p "$DS/package_cache"; boot; gate info
  [ -d "$DS/package_cache" ] || fail "package_cache cleared again for the same build"
  setp ro.lumen.build_id lumen-hb-1.0.9-202611050000; boot
  [ ! -d "$DS/package_cache" ] || fail "package_cache kept after an update"
  expect_file ../data/system/lumen_pkgcache.build_id lumen-hb-1.0.9-202611050000
  setp ro.lumen.build_id ""; mkdir -p "$DS/package_cache"; boot
  [ -d "$DS/package_cache" ] || fail "package_cache cleared without a build id"
  end
  begin gate_build_id_cache_unfinished   # the last delete never finished (power cut): the rename moves into it
  DS=$R/data/system
  mkdir -p "$DS/package_cache.lumen_old/y" "$DS/package_cache/x"
  boot
  [ ! -e "$DS/package_cache" ] && [ -d "$DS/package_cache.lumen_old/package_cache/x" ] || fail "not set aside into the old one"
  expect_file ../data/system/lumen_pkgcache.build_id lumen-hb-1.0.8-202611040000
  gate info; [ ! -e "$DS/package_cache.lumen_old" ] || fail "info did not delete the old cache"
  end
  begin gate_build_id_cache_rename_fails   # the rename is refused: a bounded delete instead, then the build is recorded
  DS=$R/data/system
  mkdir -p "$DS/package_cache.lumen_old/package_cache/z" "$DS/package_cache/x"; : > "$DS/package_cache/x/f"
  boot
  [ ! -e "$DS/package_cache" ] || fail "package_cache kept although the delete could run"
  [ -d "$DS/package_cache.lumen_old/package_cache/z" ] || fail "the old aside was touched by count"
  expect_file ../data/system/lumen_pkgcache.build_id lumen-hb-1.0.8-202611040000
  end
  begin gate_build_id_cache_stuck   # neither the rename nor the delete works: the build is not recorded, next boot again
  DS=$R/data/system
  mkdir -p "$DS/package_cache/x"; chmod 555 "$DS"
  if [ -w "$DS" ]; then echo "     (skipped: running as root)"
  else
    boot
    expect_prop sys.lumen.ota none; expect_reboot ""; expect_log "neither renamed nor deleted within 2 s"
    [ ! -e "$DS/lumen_pkgcache.build_id" ] || fail "build recorded with the old cache in place"
  fi
  chmod 755 "$DS"
  end
}
reply_case() {  # name fault why [reply]: a bad bootctl reply on the 4th attempt -> no rollback, for this reason
  begin "$1"
  ota_to_b; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"; printf '%b' "${4-}" > "$T/hal/$2"
  boot
  expect_reboot ""; expect_prop sys.lumen.ota pending; expect_no_hal set-active-boot-slot
  expect_prop sys.lumen.ota.why "no rollback: $3"; expect_word1 lumen_ota/no_rollback _b
  end
}
case_hb_bootctl_replies() {
  reply_case hb_reply_merge_garbled garble_get-snapshot-merge-status "the snapshot merge status is unknown (boot HAL)"
  reply_case hb_reply_merge_extra_line multi_get-snapshot-merge-status "the snapshot merge status is unknown (boot HAL)"
  reply_case hb_reply_bootable_garbled garble_is-slot-bootable "cannot read whether slot _a is bootable (boot HAL)"
  reply_case hb_reply_bootable_extra_line multi_is-slot-bootable "cannot read whether slot _a is bootable (boot HAL)"
  reply_case hb_reply_bootable_error err_is-slot-bootable "cannot read whether slot _a is bootable (boot HAL)"
  reply_case hb_reply_timeout hang "cannot read whether slot _b is marked (boot HAL)"
  # the real bootctl prints "0" for no; nothing on stdout with exit 70 is an error, never a "no"
  reply_case hb_reply_bootable_silent_70 reply_is-slot-bootable "cannot read whether slot _a is bootable (boot HAL)" '70\n'
  reply_case hb_reply_marked_silent_70 reply_is-slot-marked-successful "cannot read whether slot _b is marked (boot HAL)" '70\n'
  reply_case hb_reply_marked_transport transport_is-slot-marked-successful "cannot read whether slot _b is marked (boot HAL)"
  begin hb_reply_readback_extra_line   # set-active accepted, the read-back has an extra line: reboot (it was accepted)
  ota_to_b; touch "$T/hal/multi_get-active-boot-slot"; printf '3 _b\n' > "$R/metadata/lumen_ota/attempts"
  boot
  expect_reboot reboot,lumen-ota-rollback; expect_log "accepted, the active slot cannot be read back"
  expect_slots "a=15/6/1 b=14/5/0 merge=2"
  end
  begin hb_reply_mark_odd             # mark-boot-successful prints a line: not accepted -> unhealthy, no reboot
  ota_to_b; touch "$T/hal/odd_mark-boot-successful"; boot; complete
  expect_reboot ""; expect_prop sys.lumen.ota unhealthy; expect_prop sys.lumen.ota.why "healthy, but markBootSuccessful failed (boot HAL)"
  end
  begin hb_reply_mark_ignored         # accepted, but the slot reads back unmarked
  ota_to_b; touch "$T/hal/ignore_mark-boot-successful"; boot; complete
  expect_reboot ""; expect_prop sys.lumen.ota unhealthy
  expect_prop sys.lumen.ota.why "healthy, but markBootSuccessful failed (no read-back) (boot HAL)"
  end
}
shape() {  # verb 'rc\nline...' want: one probe on a normal boot with this bootctl reply for both slots
  printf '%b' "$2" > "$T/hal/reply_$1"; setp sys.lumen.ota.hal ""
  gate decide
  case "$1:$3" in
    is-slot-marked-successful:yes) want="ok 1 a=1 b=1" ;;
    is-slot-marked-successful:no) want="ok 0 a=0 b=0" ;;
    is-slot-marked-successful:*) want="bad:marked unknown  a=? b=?" ;;
    is-slot-bootable:yes) want="ok 1 a=1 b=1" ;;
    is-slot-bootable:no) want="ok 1 a=0 b=0" ;;
    *) want="bad:bootable unknown 1 a=? b=?" ;;
  esac
  case "$1" in is-slot-bootable) w=bootable ;; *) w=marked ;; esac
  got="$(prop sys.lumen.ota.hal) $(prop sys.lumen.ota.marked) $(tail -n 1 "$R/metadata/lumen_ota/log.txt" | sed "s/.* $w \(a=. b=.\).*/\1/")"
  eq "$1 reply '$(printf '%b' "$2" | tr '\n' '|')'" "$got" "$want"
}
case_hb_bootctl_shapes() {   # bootctl.cpp: yes = exit 0 + "1", no = exit 70 + "0", all else unknown
  for v in is-slot-marked-successful is-slot-bootable; do
    begin "hb_shapes_$v"
    boot; complete
    shape $v '0\n1' yes; shape $v '70\n0' no
    shape $v '70' unknown                                       # no output, exit 70: an error, not a "no"
    shape $v '0' unknown                                        # no output, exit 0: not a "yes"
    shape $v '70\n1' unknown; shape $v '0\n0' unknown; shape $v '1\n1' unknown; shape $v '64\n0' unknown
    shape $v '0\nyes' unknown; shape $v '0\n1\n1' unknown; shape $v '0\n 1' unknown; shape $v '0\n01' unknown
    shape $v '70\nError calling isSlotBootable()' unknown
    rm -f "$T/hal/reply_$v"
    expect_reboot ""; expect_no_hal set-active-boot-slot; expect_no_hal mark-boot-successful; expect_prop sys.lumen.ota none
    end
  done
}
case_gate_mark_readback() {   # an accepted mark counts only when the slot reads back as marked
  begin gate_mark_readback_unknown
  ota_to_b; boot; touch "$T/hal/err_is-slot-marked-successful"
  complete
  expect_hal mark-boot-successful; expect_reboot ""; expect_prop sys.lumen.ota unhealthy
  expect_prop sys.lumen.ota.why "healthy, but markBootSuccessful failed (no read-back) (boot HAL)"
  expect_file lumen_ota/attempts "1 _b"; expect_nofile lumen_ota/no_rollback; expect_log "cannot be read back"
  rm -f "$T/hal/err_is-slot-marked-successful"
  boot                                                           # the mark had taken: confirmed, never rolled back
  expect_prop sys.lumen.ota merging; expect_nofile lumen_ota/attempts; expect_word1 lumen_ota/no_rollback _b
  expect_no_hal set-active-boot-slot
  end
  begin gate_mark_readback_no_counts_on   # the mark never takes: the attempts go on and the rollback still comes
  ota_to_b; touch "$T/hal/ignore_mark-boot-successful"
  for i in 1 2 3; do
    boot; complete
    expect_reboot ""; expect_prop sys.lumen.ota unhealthy; expect_file lumen_ota/attempts "$i _b"
    expect_nofile lumen_ota/no_rollback
  done
  boot
  expect_reboot reboot,lumen-ota-rollback; expect_prop sys.lumen.ota.attempt 4; expect_slots "a=15/6/1 b=14/2/0 merge=2"
  end
}
case_gate_state_files_whole() {   # a power cut before the rename leaves a temp file: count deletes it, the old file stays
  begin gate_state_files_whole
  ota_to_b; printf '2 _b\n' > "$R/metadata/lumen_ota/attempts"; : > "$R/metadata/lumen_ota/attempts.4242.tmp"
  printf '_b x' > "$R/metadata/lumen_ota/no_rollback.4242.tmp"; : > "$R/metadata/lumen_ota/attempts.tmp"
  boot
  expect_prop sys.lumen.ota.attempt 3; expect_file lumen_ota/attempts "3 _b"; expect_nofile lumen_ota/no_rollback
  expect_nofile lumen_ota/no_rollback.4242.tmp; expect_nofile lumen_ota/attempts.tmp
  boot                                                           # attempt 4: rolled back, rolledback written whole
  expect_reboot reboot,lumen-ota-rollback
  grep -qx '[0-9]\{8\}-[0-9]\{6\} _b boot attempts' "$R/metadata/lumen_ota/rolledback" || fail "rolledback: $(cat "$R/metadata/lumen_ota/rolledback" 2>/dev/null)"
  end
}
case_gate_verifier_before_decide() {   # init may run zygote-start before lumen_ota_decide finished
  begin gate_verifier_before_decide
  ota_to_b; twin twin-set b=15/1/1 merge=3
  new_boot; bootloader; count_only; gate verifier; gate decide
  expect_uv "not run"; expect_prop sys.lumen.ota merging; expect_reboot ""
  end
}
case_gate_partitions_untouched() {   # every run checks the fake root; here also the misc writes are the HAL's only
  begin gate_partitions_untouched
  ota_to_b; for i in 1 2 3 4; do boot; done; boot; complete; gate info
  expect_prop sys.lumen.ota rolledback
  eq "HAL writes" "$(grep -c -E '^hal (set-active-boot-slot|mark-boot-successful|set-slot-as-unbootable|set-snapshot-merge-status)' "$T/hal.log")" 1
  end
}
# ------------------------------------------------------------------ 1.0.10-beta1: a DSU try on the stock system
case_gate_dsu_gate_off() {   # ro.gsid.image_running=1: stock slots and /metadata, never a gate action, not even pending
  begin gate_dsu_gate_off
  setp ro.gsid.image_running 1
  printf _b > "$R/metadata/ota/snapshot-boot"   # what would make slot a an update slot on a normal boot
  rm -rf "$R/metadata/lumen_ota"
  boot
  expect_prop sys.lumen.ota none; expect_reboot ""; expect_uv ran; expect_no_hal_at_all
  for m in decide watch health mark info; do gate "$m"; done
  complete
  expect_prop sys.lumen.ota none; expect_reboot ""; expect_no_hal_at_all
  [ ! -e "$R/metadata/lumen_ota" ] || fail "the gate wrote the stock /metadata: $(ls "$R/metadata/lumen_ota")"
  expect_logcat "DSU try: the OTA gate is off for this boot"
  expect_slots "a=15/2/1 b=14/3/0 merge=0"
  end
}
case_gate_dsu_escape_reboot() {   # a DSU try that never completes: a plain reboot (the next boot is stock), never fastbootd
  begin gate_dsu_escape_reboot
  setp ro.gsid.image_running 1
  boot; escape_after 8
  expect_reboot reboot; expect_logcat "lumen_escape: DSU try: rebooting into the stock system"
  grep -qx 15 "$T/sleep.log" || fail "no 15 s wait before the reboot"
  end
}
case_gate_dsu_escape_uptime() {
  begin gate_dsu_escape_uptime
  setp ro.gsid.image_running 1
  boot; escape
  expect_reboot reboot; expect_no_hal_at_all; [ ! -e "$R/metadata/lumen_ota/restarts" ] || fail "a restart counted in a DSU try"
  end
}

# ------------------------------------------------------------------ Lumen OS Live asks to be reinstalled
# The updater's "Restart and reinstall with VERSION" in a DSU try: lumen_ota.sh next leaves the request for the stock
# system in /metadata/lumen_live_next (lumen_installer.sh next of the Lumen OS Live app reads and removes it there).
next_mode() { ls -l "$R/metadata/lumen_live_next" 2>/dev/null | cut -c1-10; }
case_live_next() {   # the request: the version asked for and the image's models, 0600, written whole, nothing else
  begin live_next; EXPECT_NEXT=1
  # init: the next mode runs as root in the su domain, once. That the updater's request starts it is asked by GateRequestsTest
  rc=$IMG/lumen_ota.rc
  awk '/^service lumen_ota_next /,/^$/' "$rc" > "$T/svc"
  grep -q '^service lumen_ota_next /system/bin/sh /system/etc/lumen/lumen_ota.sh next$' "$T/svc" && grep -q '^    seclabel u:r:su:s0$' "$T/svc" \
    && grep -q '^    oneshot$' "$T/svc" && grep -q '^    disabled$' "$T/svc" && grep -q '^    user root$' "$T/svc" || fail "lumen_ota.rc: service lumen_ota_next"
  # an image of three models, and what its build.prop says of them
  models=$(sed -n 's/^ro.lumen.models=//p' "$G/devices/g0130/image/hb_prop.txt")
  setp ro.gsid.image_running 1; setp ro.lumen.models "$models"
  rm -rf "$R/metadata/lumen_ota"
  boot; complete
  setp sys.lumen.ota.next_version 1.0.10-beta2
  gate next
  expect_prop sys.lumen.ota.next ok
  expect_file lumen_live_next "$(printf 'version=1.0.10-beta2\nmodels=G0130,G0148,G0118')"
  eq "request mode" "$(next_mode)" "-rw-------"
  # a second request replaces the first whole
  setp sys.lumen.ota.next_version 1.0.11; setp sys.lumen.ota.next ""
  gate next
  expect_prop sys.lumen.ota.next ok
  expect_file lumen_live_next "$(printf 'version=1.0.11\nmodels=G0130,G0148,G0118')"
  expect_reboot ""; expect_no_hal_at_all
  [ ! -e "$R/metadata/lumen_ota" ] || fail "the gate wrote the stock /metadata: $(ls "$R/metadata/lumen_ota")"
  expect_logcat "next: Lumen OS Live asks for 1.0.11 (models G0130,G0148,G0118) after the restart"
  end
}
case_live_next_refused() {   # no version of ours, no models: refused with the reason, nothing written
  begin live_next_refused
  setp ro.gsid.image_running 1; setp ro.lumen.models G0130
  boot
  for v in '' 1.0 1.0.10. .1.0.10 x.1.0 1.0.x 1..0.10 1.0.10-Beta2 '1.0.10;reboot' '1.0.10 x' '1.0.10$(id)' \
      ../1.0.10 1.0.10/x -1.0.10 version=1.0.10 1.0.10-beta2-0123456789012345678901234567890123; do
    setp sys.lumen.ota.next_version "$v"; setp sys.lumen.ota.next ""
    gate next
    case "$(prop sys.lumen.ota.next)" in bad:version*) ;; *) fail "version '$v': '$(prop sys.lumen.ota.next)'" ;; esac
    expect_nofile lumen_live_next
  done
  setp sys.lumen.ota.next_version 1.0.10
  for m in '' 'G0130;reboot' g0130 'G0130 g0148'; do
    setp ro.lumen.models "$m"; setp sys.lumen.ota.next ""
    gate next
    case "$(prop sys.lumen.ota.next)" in bad:models*) ;; *) fail "models '$m': '$(prop sys.lumen.ota.next)'" ;; esac
    expect_nofile lumen_live_next
  done
  expect_reboot ""; expect_no_hal_at_all
  end
}
case_live_next_not_live() {   # an installed Lumen OS (no DSU try): the request is refused, nothing written
  begin live_next_not_live
  setp ro.lumen.models G0130; setp sys.lumen.ota.next_version 1.0.10
  boot; complete
  h0=$(hal_calls)
  gate next
  expect_prop sys.lumen.ota.next bad:not_live
  expect_nofile lumen_live_next
  eq "boot HAL calls of next" "$(hal_calls)" "$h0"
  expect_reboot ""
  end
}

# ================================================================== the first start after an install: every family
# The unit after the install from a DSU try: Lumen OS in slot b,
# vbmeta_b with flags 3, the stock system in slot a (vbmeta_a flags 0, marked successful), /metadata wiped by the
# recovery; misc = the twin's misc.img, so the BCB (bytes 0..2047) and the A/B block (0x800) live in one file.
# There is no way back on a user's request (2026-11-13): only lumen_escape.sh runs 'lumen_ota.sh escape'.
avb_img() {  # partition flags: an AVB vbmeta header with these header flags
  { printf AVB0; dd if=/dev/zero bs=1 count=116 2>/dev/null; printf "\\000\\000\\000\\$(printf '%03o' "$2")"; dd if=/dev/zero bs=1 count=128 2>/dev/null; } > "$R/dev/block/by-name/$1"
}
dsu_installed() {  # [b state]: right after the install's slot switch (b 15/6/0); each simulated start takes one try
  rm -f "$R/dev/block/by-name/misc"; ln -s "$T/misc.img" "$R/dev/block/by-name/misc"
  twin twin-init a=14/2/1 "b=${1:-15/6/0}"
  avb_img vbmeta_a 0; avb_img vbmeta_b 3
  rm -rf "$R/metadata/lumen_ota" "$R/metadata/lumen_rescue" "$R/metadata/ota"; mkdir -p "$R/metadata/ota"
  cp "$T/misc.img" "$T/misc.before"
}
bcb() { dd if="$T/misc.img" bs=2048 count=1 2>/dev/null | tr -d '\000'; }
expect_bcb() {  # reason | '' (untouched: the bytes as before)
  if [ -z "$1" ]; then
    [ "$(dd if="$T/misc.img" bs=2048 count=1 2>/dev/null | cksum)" = "$(dd if="$T/misc.before" bs=2048 count=1 2>/dev/null | cksum)" ] || fail "BCB changed: $(bcb | tr '\n' '|')"
    return
  fi
  eq "BCB" "$(bcb | tr '\n' '|')" "boot-recoveryrecovery|--wipe_data|--reason=$1|"
  eq "BCB command at 0" "$(dd if="$T/misc.img" bs=1 count=13 2>/dev/null)" "boot-recovery"
  eq "BCB arguments at 64" "$(dd if="$T/misc.img" bs=1 skip=64 count=8 2>/dev/null)" "recovery"
  # beyond the BCB only the boot HAL's A/B block (0x800, 32 bytes) may differ
  eq "misc after the A/B block" "$(dd if="$T/misc.img" bs=2080 skip=1 2>/dev/null | cksum)" "$(dd if="$T/misc.before" bs=2080 skip=1 2>/dev/null | cksum)"
}
hal_writes() { grep -c -E '^hal (set-active-boot-slot|mark-boot-successful|set-slot-as-unbootable|set-snapshot-merge-status)' "$T/hal.log"; }
first_start() {  # [b state]: the installed slot b starts for the first time (not marked); the case then breaks the layout
  dsu_installed "$@"
  boot; eq booted "$BOOTED" _b
  cp "$T/misc.img" "$T/misc.before"; : > "$T/hal.log"
}
expect_stock() {  # the way back to the stock slot a: its recovery wipes the data first
  expect_reboot reboot,recovery; expect_bcb lumen-firstboot
  expect_slots "a=15/6/1 b=14/5/0 merge=0"; eq "HAL writes" "$(hal_writes)" 1; expect_hal "set-active-boot-slot 0"
  expect_log "slot _a active, wipe request set"; expect_nofile lumen_ota/restarts
  bootloader; eq "next start" "$BOOTED" _a
}
expect_untouched() { expect_bcb ""; eq "HAL writes" "$(hal_writes)" 0; }   # neither the misc nor a slot
escape_no_stock() {  # why-substring: the first start hangs, the way back is not proven: the last step, nothing written
  escape_after 8
  expect_last first; expect_untouched
  expect_log "$1"
}

case_first_hang() {   # F4: the first start of slot b hangs without one restart -> stock slot a on wiped data
  begin first_hang
  first_start; expect_prop sys.lumen.ota none
  escape
  expect_stock; expect_logcat "start not completed (system_server starts=1, 900 s)"
  eq "escape sleeps" "$(grep -c . "$T/sleep.log")" 181
  end
}
case_first_crash_loop() {
  begin first_crash_loop
  first_start; escape_after 8
  expect_stock; eq "escape sleeps" "$(tr '\n' ' ' < "$T/sleep.log")" "15 "
  end
}
case_first_slow_but_good() {   # never cut a start that completes, however late
  begin first_slow_but_good   # 7 starts of system_server and 890 s
  first_start; setp sys.system_server.start_count 7; echo 902 > "$T/complete_at"
  escape
  expect_reboot ""; expect_untouched; expect_no_hal_at_all
  end
  begin first_good_in_the_last_wait   # after the limit, while the escape waits for the boot logger
  first_start; echo 920 > "$T/complete_at"
  escape
  expect_reboot ""; expect_untouched; expect_no_hal_at_all; expect_logcat "completed after all"
  end
  begin first_good_while_asked   # and while the gate asks the boot HAL whether there is a way back
  first_start; setp sys.boot_completed 1
  gate escape
  expect_reboot ""; expect_untouched; expect_log "completed its start after all"
  avb_img vbmeta_a 3; gate escape
  expect_reboot ""; expect_untouched; expect_nofile lumen_ota/restarts
  end
  begin first_standby   # the projector slept in the middle of the start: /proc/uptime ran on
  first_start; echo "40000.00 1.00" > "$R/proc/uptime"; echo 40300 > "$T/complete_at"
  escape
  expect_reboot ""; expect_untouched; expect_no_hal_at_all
  end
}
case_first_marked() {   # a slot that completed a start before is never taken away
  begin first_marked
  first_start 15/1/1
  escape_after 8
  expect_last marked; expect_untouched; expect_log "slot _b is marked successful: not a first start"
  end
}
case_first_no_stock() {   # the way back is not proven
  begin first_pc_installed   # both vbmeta with verification off (computer install)
  first_start; avb_img vbmeta_a 3
  escape_no_stock "vbmeta_a flags 3, no lumen_blobs_b: no stock system in slot _a"
  end
  for st in "unmarked:a=14/2/0" "no_tries:a=14/0/1"; do
    begin "first_stock_${st%%:*}"
    first_start; twin twin-set "${st#*:}"; cp "$T/misc.img" "$T/misc.before"
    escape_no_stock "slot _a is not marked successful (or has no tries left)"
    end
  done
  begin first_update_pending
  first_start; printf _a > "$R/metadata/ota/snapshot-boot"
  escape_no_stock "an update is pending"
  end
  begin first_merging
  first_start; twin twin-set merge=3
  escape_no_stock "snapshot merge status merging"
  end
  begin first_current_slot   # the HAL's current slot is not the running one: no guess
  first_start; echo 0 > "$T/hal/current_slot"
  escape_no_stock "current slot 0, slot suffix _b"
  end
  begin first_kill_switch
  first_start; setp ro.lumen.tostock 0
  escape_no_stock "the way back to stock is turned off"
  end
  begin first_misc_readonly   # the wipe request cannot be written: never a slot switch
  first_start; chmod 444 "$T/misc.img"
  if [ -w "$T/misc.img" ]; then echo "     (skipped: running as root)"
  else escape_no_stock "the wipe request could not be written"; fi
  chmod 644 "$T/misc.img"
  end
}
case_first_hal_down() {
  begin first_hal_down
  first_start; touch "$T/hal/down"
  escape_after 8
  expect_last unknown; expect_bcb ""; expect_log "current slot unknown (boot HAL)"
  end
}
case_first_setactive_fails() {   # the wipe request stays; the bootloader's tries end on slot a
  begin first_setactive_fails
  first_start; touch "$T/hal/err_set-active-boot-slot"
  escape_after 8
  expect_reboot reboot,recovery; expect_bcb lumen-firstboot; expect_slots "a=14/2/1 b=15/5/0 merge=0"
  expect_log "the bootloader's tries end on slot _a"
  end
}
case_first_restarts_end() {   # last=restart: three restarts in a row, then the projector stays as it is
  [ "$LAST" = restart ] || return 0
  begin first_restarts_end
  first_start; avb_img vbmeta_a 3
  escape_after 8; expect_last first 1
  for i in 2 3; do boot; expect_reboot ""; escape_after 8; expect_last first $i; done
  if [ -n "$RESCUE" ]; then boot; expect_reboot reboot,fastboot; fi   # its boot rescue saw three failed starts
  boot; escape_after 8
  expect_reboot ""; expect_log "slot _b restarted 3 times and never completed a start"; expect_file lumen_ota/restarts "3 _b"
  expect_bcb ""; eq "HAL writes" "$(hal_writes)" 0
  boot; echo 60 > "$T/complete_at"; setp sys.system_server.start_count 1
  escape; expect_reboot ""; expect_nofile lumen_ota/restarts      # a start that completes ends the row
  end
  begin first_restarts_other_slot   # the count of the other slot does not hold for this one
  first_start; avb_img vbmeta_a 3; mkdir -p "$R/metadata/lumen_ota"; echo "3 _a" > "$R/metadata/lumen_ota/restarts"
  escape_after 8; expect_last first 1
  end
  begin first_restarts_not_counted   # without the count nothing would end them: no restart
  first_start; avb_img vbmeta_a 3; chmod 555 "$R/metadata/lumen_ota"
  if [ -w "$R/metadata/lumen_ota" ]; then echo "     (skipped: running as root)"
  else escape_after 8; expect_reboot ""; expect_logcat "restarts cannot be written: no restart"; fi
  chmod 755 "$R/metadata/lumen_ota"
  end
  begin first_restarts_stay   # the count cannot be removed: a completed start is a good one all the same
  first_start; echo "2 _b" > "$R/metadata/lumen_ota/restarts"; chmod 555 "$R/metadata/lumen_ota"; setp sys.boot_completed 1
  escape; expect_reboot ""; expect_untouched; [ ! -s "$T/sleep.log" ] || fail "the escape went on after boot_completed"
  chmod 755 "$R/metadata/lumen_ota"
  end
}
case_first_live() {   # a DSU try: plain reboot, misc untouched, and the gate's part refuses to act
  begin first_live
  dsu_installed; setp ro.gsid.image_running 1; boot; cp "$T/misc.img" "$T/misc.before"
  escape_after 8
  expect_reboot reboot; expect_bcb ""; gate escape; expect_reboot reboot; expect_bcb ""; expect_no_hal_at_all
  end
}
case_first_no_user_request() {   # no way back on request: nothing is read or written
  begin first_no_user_request
  first_start 15/1/1
  for m in auto check go; do
    setp sys.lumen.tostock.request "$m"
    run lumen_ota.sh tostock "$m"
    grep -q '^usage: lumen_ota.sh verifier|' "$T/out" || fail "tostock $m: no usage line"
    : > "$T/out"
  done
  expect_reboot ""; expect_untouched; expect_no_hal_at_all; expect_prop sys.lumen.tostock.state ""
  end
}
# ------------------------------------------------------------------ 1.0.10-beta6: stock slot with vbmeta flags 3
# The in-DSU installer now also gives vbmeta_a flags 3 after the switch (the first update goes to slot a and boots)
# and records the stock system of slot a in the MANIFEST of lumen_blobs_b: stock_slot=_a,
# stock_system=<first sector of system_a in super>:<sha256 of the 4096 bytes there> and
# stock_table=<byte offset of slot a's primary LP metadata>:<sha256 of its first 80 bytes>. As on the projector,
# the running slot b maps no system_a (its LP table names only _b partitions): the gate reads super
# (/dev/block/by-name/super, a plain file here: slot a's table header at 12288, system_a at sector 128).
stock_sys_a() {  # [system content] [table content]: super with slot a's LP header and the start of the stock system_a
  mkdir -p "$R/dev/block/by-name"
  sp=$R/dev/block/by-name/super
  [ -f "$sp" ] || dd if=/dev/zero of="$sp" bs=1024 count=80 2>/dev/null
  { printf '0PLA'; printf '%-76s' "${2:-stock-lp-table-of-slot-a}"; } | dd of="$sp" bs=16 seek=768 conv=notrunc 2>/dev/null
  { printf '%s' "${1:-stock-system-a-erofs-superblock}"; dd if=/dev/zero bs=1024 count=4 2>/dev/null; } |
    dd of="$sp" bs=512 seek=128 count=8 conv=notrunc 2>/dev/null
}
blobs_record() {  # slot [record|-]: lumen_blobs_b with a MANIFEST naming slot $1 and super as it is now ('-': no record)
  mkdir -p "$R/dev/block/mapper" "$T/bl"
  sp=$R/dev/block/by-name/super
  hd=$(dd if="$sp" bs=512 skip=128 count=8 2>/dev/null | sha256sum | cut -d' ' -f1)
  th=$(dd if="$sp" bs=16 skip=768 count=5 2>/dev/null | sha256sum | cut -d' ' -f1)
  { echo "set=hb-g0130-61624"; echo "vendor/lib/libx.so 00 1"
    [ "${2:-}" = - ] || { echo "stock_slot=$1"; echo "${2:-stock_system=128:$hd}"; echo "stock_table=12288:$th"; }; } > "$T/bl/MANIFEST"
  (cd "$T/bl" && tar -cf "$R/dev/block/mapper/lumen_blobs_b" MANIFEST)
}
first_start_flags3() {  # the first start of slot b; slot a: stock with vbmeta flags 3 and the installer's record
  first_start; avb_img vbmeta_a 3; stock_sys_a; blobs_record _a
  [ ! -e "$R/dev/block/mapper/system_a" ] || fail "system_a mapped: the running slot b never maps it"
}
case_first_record() {   # a first start that hangs: back to the stock slot with flags 3 too
  begin first_record
  first_start_flags3
  escape_after 8
  expect_stock
  end
}
case_first_record_refused() {   # the record does not prove a stock system in slot a
  begin first_record_after_ota   # an update rewrote system_a (the record went along with lumen_blobs)
  first_start_flags3; stock_sys_a "lumen-1.0.11-system"
  escape_no_stock "no longer the stock system"
  end
  begin first_record_table_changed   # slot a's LP table rewritten (an update to slot a writes it first)
  first_start_flags3; stock_sys_a "" "lp-table-of-an-update-to-a"
  escape_no_stock "the partition table of slot _a changed"
  end
  begin first_record_other_slot   # the record names slot b (Lumen OS runs from a after updates)
  first_start_flags3; blobs_record _b
  escape_no_stock "names slot _b"
  end
  begin first_record_missing   # flags 3 without a record (computer install)
  first_start_flags3; blobs_record _a -
  escape_no_stock "vbmeta_a flags 3"
  end
  begin first_record_bad
  first_start_flags3; blobs_record _a "stock_system=12:short"
  escape_no_stock "no record of a stock system"
  end
  begin first_record_no_super
  first_start_flags3; rm -f "$R/dev/block/by-name/super"
  escape_no_stock "no super"
  end
  begin first_record_flags_2   # only flags 0 and 3 are known layouts
  first_start_flags3; avb_img vbmeta_a 2
  escape_no_stock "vbmeta_a flags 2"
  end
}
case_first_engine() {   # the in-DSU engine's own install (vendors/xgimi/apps/live-installer/test/readers.sh)
  if [ -z "${LF_ENGINE_FIXTURE:-}" ]; then
    echo "skip $FAM:first_engine (no LF_ENGINE_FIXTURE: vendors/xgimi/apps/live-installer/test/readers.sh runs it)"; return 0
  fi
  for c in plain table; do
    if [ $c = plain ]; then begin first_engine; else begin first_engine_table; fi
    first_start; mkdir -p "$R/dev/block/by-name" "$R/dev/block/mapper"
    cp "$LF_ENGINE_FIXTURE/super.img" "$R/dev/block/by-name/super"
    cp "$LF_ENGINE_FIXTURE/lumen_blobs_b.img" "$R/dev/block/mapper/lumen_blobs_b"
    cp "$LF_ENGINE_FIXTURE/vbmeta_a.img" "$R/dev/block/by-name/vbmeta_a"
    # one byte of slot a's table header (its header checksum) as an update to slot a would rewrite it
    [ $c = plain ] || printf 'X' | dd of="$R/dev/block/by-name/super" bs=1 seek=12300 conv=notrunc 2>/dev/null
    gate info
    expect_prop sys.lumen.vbmeta_other.flags 3; expect_no_hal_at_all
    if [ $c = plain ]; then
      escape_after 8
      expect_reboot reboot,recovery; expect_bcb lumen-firstboot; expect_hal "set-active-boot-slot 0"
    else
      escape_no_stock "partition table of slot _a changed"
    fi
    end
  done
}

GATE="syntax gate_normal_boot gate_info_vbmeta gate_kill_switch gate_ota_vold_marks_first
gate_ota_vold_marks_unhealthy gate_ota_unmarked_healthy_mark gate_ota_unmarked_unhealthy_rollback
gate_ota_4th_attempt_rollback gate_test_fail_drill gate_mark_request gate_restart_during_merge
gate_deadline_rollback gate_deadline_boot_completed gate_hal_down_no_rollback gate_hal_exception
gate_hal_multiline gate_hal_garbled gate_hal_hang gate_setactive_fails gate_setactive_ignored
gate_setactive_odd_reply gate_other_not_bootable gate_cancelled_no_rollback gate_stale_no_rollback
gate_mark_fails_no_reboot gate_deadline_hal_down_stuck gate_bootctl_errors gate_rolledback_only_when_real
gate_bootloader_fallback gate_legacy_attempts gate_rollback_did_not_take gate_unwritable_metadata
gate_corrupt_attempts gate_log_rotation gate_count_zero_hal gate_normal_boot_zero_hal gate_probe_request
gate_marked_high_attempts gate_conf_missing gate_conf_invalid gate_start_count_rollback gate_lamp_service_missing
gate_build_id_cache gate_mark_readback gate_state_files_whole gate_verifier_before_decide gate_partitions_untouched
gate_dsu_gate_off gate_dsu_escape_reboot gate_dsu_escape_uptime live_next live_next_refused live_next_not_live
escape_8_starts escape_exits_on_completed escape_normal_boots_never escape_after_rollback escape_quiet_while_pending
escape_when_marked escape_after_no_rollback escape_quiet_other_slot_record escape_gate_off
e2e_ota_rollback_then_normal e2e_source_slot_also_broken"
FIRST="first_hang first_crash_loop first_slow_but_good first_marked first_no_stock first_hal_down first_setactive_fails
first_restarts_end first_live first_no_user_request first_record first_record_refused"
cases() {  # family case...: those that the command line asks for
  family "$1"; shift
  P1=$PASS; F1=$FAIL
  for c in "$@"; do
    case "$c" in "$ONLY"*) "case_$c"; continue ;; esac
    case "$FAM:$c" in "$ONLY"*) "case_$c" ;; esac
  done
  echo "$FAM: passed $((PASS - P1)), failed $((FAIL - F1))"
}

echo "lumen_ota boot tests (scripts under: $SH)"
cases hb $GATE hb_probe_bad hb_bootctl_replies hb_bootctl_shapes $FIRST first_engine
cases z9x $GATE aidl_bootctl_fallback aidl_older_image rescue_123_fastboot rescue_reset_on_completed rescue_slot_change \
  rescue_waits_for_the_gate rescue_kill_switch rescue_counter $FIRST
cases x50 $FIRST
cases rs20 $FIRST
echo "passed $PASS, failed $FAIL"
[ "$FAIL" = 0 ] && [ "$PASS" != 0 ]
