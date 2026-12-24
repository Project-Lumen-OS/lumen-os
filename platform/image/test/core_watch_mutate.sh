#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of the Lumen Core watchdog (platform/image/lumen_core_watch.sh): each edit below takes one of its rules
# away (which Core is watched, the health deadline, the crash loop, the boot loop, the confirmation, the rollback by one
# named package, the refused list, the record); its host test (platform/image/test/core_watch_test.sh) must turn red on
# each and pass unmutated. Edits are made on a copy; the tree is never changed.   sh platform/image/test/core_watch_mutate.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/core_watch_mutate.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
S=$G/platform/image/lumen_core_watch.sh
PASS=0
FAIL=0
suite() { CORE_WATCH_SCRIPT=$W/lumen_core_watch.sh sh "$G/platform/image/test/core_watch_test.sh" > "$W/out" 2>&1; }
# name old new: one exact text of the script replaced (it must be there exactly once)
mut() {
  name=$1; old=$2; new=$3
  if ! python3 -B - "$S" "$W/lumen_core_watch.sh" "$old" "$new" <<'PY'
import sys
src, dst, old, new = sys.argv[1:5]
s = open(src, encoding="utf-8").read()
if s.count(old) != 1:
    sys.exit("edit: %r found %d times" % (old, s.count(old)))
open(dst, "w", encoding="utf-8").write(s.replace(old, new))
PY
  then FAIL=$((FAIL + 1)); echo "BROKEN $name (edit not applied)"; return; fi
  if suite; then FAIL=$((FAIL + 1)); echo "FAIL $name (test still green)"; else PASS=$((PASS + 1)); echo "ok   $name"; fi
}
cp "$S" "$W/lumen_core_watch.sh"
if ! suite; then echo "FAIL unmutated test is red"; tail -20 "$W/out"; exit 1; fi

# which Core is watched
mut only_one_core_name 's/^package:\(org\.lumen\.\([a-z0-9]*\.\)\{0,1\}projector\)$/\1/p' 's/^package:\(org\.lumen\.projector\)$/\1/p'
mut look_alikes_watched 's/^package:\(org\.lumen\.\([a-z0-9]*\.\)\{0,1\}projector\)$/\1/p' 's/^package:\(org\.lumen\..*projector.*\)$/\1/p'
mut image_core_watched '    package:/data/*) ;;
    *) return 0 ;;' '    *) ;;'
# the health deadline
mut later_deadline 'HEALTH_S=180' 'HEALTH_S=200'
mut no_deadline '    if [ "$healthy" = 0 ] && [ "$t" -ge "$HEALTH_S" ]; then rollback "$pkg" "$vc" no-health; return 0; fi' ':'
mut any_health '[ "$(getprop sys.lumen.core.health)" = "$pkg $vc" ] && healthy=1' 'healthy=1'
# the crash loop
mut no_crash_loop '    if [ "$starts" -gt $((MAX_RESTARTS + 1)) ]; then rollback "$pkg" "$vc" crash-loop; return 0; fi' ':'
mut crash_limit_off_by_one 'if [ "$starts" -gt $((MAX_RESTARTS + 1)) ]' 'if [ "$starts" -gt "$MAX_RESTARTS" ]'
mut empty_pid_counts '    if [ -n "$pid" ] && [ "$pid" != "$last" ]; then' '    if [ "$pid" != "$last" ]; then'
# the boot loop and the confirmation
mut no_boot_loop '    if [ "$n" -gt "$MAX_BOOTS" ]; then rollback "$pkg" "$vc" boot-loop; return 0; fi' ':'
mut boot_limit_off_by_one 'if [ "$n" -gt "$MAX_BOOTS" ]' 'if [ "$n" -ge "$MAX_BOOTS" ]'
mut other_trial_counts '    case "$trial" in "$pkg $vc "*) n=${trial##* } ;; esac' '    n=${trial##* }'
mut confirmed_counted '  if [ "$(getprop persist.lumen.core.good)" != "$pkg $vc" ]; then' '  if true; then'
mut not_confirmed '  setprop persist.lumen.core.good "$pkg $vc"' ':'
mut short_window '  while [ "$t" -le "$WINDOW_S" ]; do' '  while [ "$t" -le 10 ]; do'
# the rollback
mut bare_uninstall '  out=$(pm uninstall-system-updates "$1" 2>&1)' '  out=$(pm uninstall-system-updates 2>&1)'
mut failure_unseen '    *Success*) ;;' '    *) ;;'
mut core_not_restarted '  content query --uri content://org.lumen.core/info > /dev/null 2>&1' ':'
mut no_restart '    setprop sys.powerctl reboot,lumen-core-rollback' ':'
mut restart_every_time '*) again=1 ;;' '*) again=0 ;;'
mut never_restart '*) again=0 ;; esac' '*) again=1 ;; esac'
mut restart_unlogged '    log "restart after the rollback of $1 $2"' ':'
mut look_alike_refused 'in *",$2,"*) again=1' 'in *"$2"*) again=1'
mut no_refused '  setprop persist.lumen.core.refused "$(refused_with "$2")"' ':'
mut refused_dupes '    case "$seen" in *" $v "*) continue ;; esac' ':'
mut refused_words '    case "$v" in '"''"'|*[!0-9]*) continue ;; esac' ':'
mut refused_unbounded '  echo $seen | tr '"' '"' '"'\n'"' | tail -n "$KEEP_REFUSED"' '  echo $seen | tr '"' '"' '"'\n'"' | tail -n 99'
mut no_reason '  setprop persist.lumen.core.rollback "$1 $2 $3"' ':'
mut no_log_trim '  if [ "$(wc -l < "$LOG")" -gt "$KEEP_LOG" ]; then' '  if false; then'
mut trial_kept '  setprop persist.lumen.core.trial ""
  setprop sys.lumen.core.watch "image"' '  setprop sys.lumen.core.watch "image"'

echo "core_watch_mutate: $PASS killed, $FAIL survived or broken"
[ "$FAIL" = 0 ]
