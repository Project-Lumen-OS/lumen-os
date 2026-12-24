#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the Lumen Core watchdog (platform/image/lumen_core_watch.sh, lumen_core_watch.rc) on a fake root:
# getprop / setprop / pm / pidof / content / sleep / date are shims. The fake pm answers `pm path` and
# `pm list packages --show-versioncode` from files and takes an update away on `pm uninstall-system-updates PACKAGE`;
# the fake pidof gives the next pid of a list per call (the last one stays).
# Checks: the image's own Core (no update) is left alone; a healthy update is confirmed after the window; no health line
# in time, a health line of another version, a crash loop and a boot loop each take the update away by that one
# package (never a bare uninstall-system-updates), write the refused list (numbers only, each once, the newest 8) and
# the reason; a refused uninstall is recorded; the MT9681 Core package is watched too; a confirmed update is not counted
# as a trial; the rc starts the oneshot as root on boot_completed.   sh platform/image/test/core_watch_test.sh
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../.." && pwd)
SCRIPT="${CORE_WATCH_SCRIPT:-$G/platform/image/lumen_core_watch.sh}"
RC="$G/platform/image/lumen_core_watch.rc"
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_core_watch.XXXXXX") && [ -d "$W" ] || { echo "FAIL cannot create a temp dir" >&2; exit 2; }
: "${W:?}"
trap 'rm -rf "$W"' EXIT
B=$W/bin
mkdir -p "$B"

cat > "$B/getprop" <<EOF
#!/bin/sh
cat "$W/props/\$1" 2>/dev/null || true
EOF
cat > "$B/setprop" <<EOF
#!/bin/sh
printf '%s' "\$2" > "$W/props/\$1"
EOF
cat > "$B/sleep" <<EOF
#!/bin/sh
n=\$(cat "$W/slept" 2>/dev/null || echo 0)
echo \$((n + \$1)) > "$W/slept"
# the health line shows up after HEALTH_AT seconds of the watch (a Core that starts slowly)
if [ -f "$W/health_at" ] && [ "\$((n + \$1))" -ge "\$(cat "$W/health_at")" ]; then cp "$W/health_later" "$W/props/sys.lumen.core.health"; fi
exit 0
EOF
cat > "$B/date" <<'EOF'
#!/bin/sh
echo 1765600000
EOF
cat > "$B/content" <<EOF
#!/bin/sh
echo "content \$*" >> "$W/calls"
EOF
cat > "$B/pidof" <<EOF
#!/bin/sh
[ -f "$W/pids.\$1" ] || exit 1
first=\$(head -n 1 "$W/pids.\$1")
if [ "\$(wc -l < "$W/pids.\$1")" -gt 1 ]; then tail -n +2 "$W/pids.\$1" > "$W/pids.tmp"; mv "$W/pids.tmp" "$W/pids.\$1"; fi
[ -n "\$first" ] && echo "\$first"
exit 0
EOF
cat > "$B/pm" <<EOF
#!/bin/sh
echo "pm \$*" >> "$W/calls"
case "\$1" in
  path) cat "$W/path.\$2" 2>/dev/null || exit 1 ;;
  list) if [ "\$3" = "-s" ]; then for f in "$W"/path.*; do echo "package:\${f##*/path.}"; done; exit 0; fi
        [ -f "$W/vc.\$4" ] && echo "package:\$4 versionCode:\$(cat "$W/vc.\$4")"
        echo "package:\$4.other versionCode:7" ;;
  uninstall-system-updates)
    [ -n "\${2:-}" ] || { echo "Uninstalling updates to EVERY system app"; exit 0; }
    [ -f "$W/refuse_uninstall" ] && { echo "Couldn't uninstall package: \$2"; exit 0; }
    echo "package:/system/priv-app/Core/Core.apk" > "$W/path.\$2"; echo "Success" ;;
esac
exit 0
EOF
chmod +x "$B"/*
PATH=$B:$PATH
export PATH

pass=0; fail=0
check() {
  if eval "$2"; then pass=$((pass + 1)); else echo "FAIL $1" >&2; fail=$((fail + 1)); fi
}
P=org.lumen.projector
X=org.lumen.line.projector
prop() { cat "$W/props/$1" 2>/dev/null || true; }

# fresh unit: both Core packages on the image (system path, version 100); two updated system apps that only look like
# Core (never watched)
reset() {
  rm -rf "$W/props" "$W/root" "$W"/path.* "$W"/vc.* "$W"/pids.* "$W/calls" "$W/slept" "$W/health_at" "$W/health_later" \
    "$W/refuse_uninstall"
  mkdir -p "$W/props" "$W/root"
  : > "$W/calls"
  for p in $P $X; do echo "package:/system/app/Core/Core.apk" > "$W/path.$p"; echo 100 > "$W/vc.$p"; done
  for p in org.lumen.projectorx org.lumen.a.b.projector; do echo "package:/data/app/~~d==/$p/base.apk" > "$W/path.$p"; echo 5 > "$W/vc.$p"; done
}
updated() {   # PKG VC
  echo "package:/data/app/~~x==/$1-y==/base.apk" > "$W/path.$1"
  echo "$2" > "$W/vc.$1"
}
run() { LUMEN_CORE_WATCH_ROOT=$W/root sh "$W/watch.sh" > "$W/out" 2>&1; }

# the timings of the image (pinned here); the runs below take ten times longer steps (same deadlines, fewer shim calls)
for c in HEALTH_S=180 WINDOW_S=600 STEP_S=2 MAX_RESTARTS=3 MAX_BOOTS=3 KEEP_REFUSED=8 KEEP_LOG=200; do
  check "timing $c" 'grep -qx "$c" "$SCRIPT"'
done
sed 's/^STEP_S=2$/STEP_S=20/' "$SCRIPT" > "$W/watch.sh"

# 1 the image's own Core: nothing to watch, nothing taken away
reset
echo "$P 5" > "$W/props/persist.lumen.core.trial"
run
check "image Core: no uninstall" '! grep -q uninstall "$W/calls"'
check "image Core: state image" '[ "$(prop sys.lumen.core.watch)" = image ]'
check "image Core: an old trial cleared" '[ -z "$(prop persist.lumen.core.trial)" ]'
check "image Core: no sleeping watch" '[ ! -f "$W/slept" ]'

# 2 a healthy update: confirmed after the whole window, kept
reset; updated $P 120
printf '%s' "$P 120" > "$W/props/sys.lumen.core.health"
printf '4100\n' > "$W/pids.$P"
run
check "healthy: no uninstall" '! grep -q uninstall "$W/calls"'
check "healthy: confirmed" '[ "$(prop persist.lumen.core.good)" = "$P 120" ]'
check "healthy: trial cleared" '[ -z "$(prop persist.lumen.core.trial)" ]'
check "healthy: state good" '[ "$(prop sys.lumen.core.watch)" = "good $P 120" ]'
check "healthy: watched the whole window" '[ "$(cat "$W/slept")" -ge 600 ]'
check "healthy: log line" 'grep -q "good $P 120 starts 1" "$W/root/data/lumen/core/watch.log"'

# 3 a slow but healthy start (health after 100 s): kept
reset; updated $P 121
echo 100 > "$W/health_at"; printf '%s' "$P 121" > "$W/health_later"
printf '4100\n' > "$W/pids.$P"
run
check "slow start: no uninstall" '! grep -q uninstall "$W/calls"'
check "slow start: confirmed" '[ "$(prop persist.lumen.core.good)" = "$P 121" ]'

# 4 no health line in time: rollback no-health, by the one package
reset; updated $P 130
echo 190 > "$W/health_at"; printf '%s' "$P 130" > "$W/health_later"
printf '4100\n' > "$W/pids.$P"
run
check "no health: uninstall of the package" 'grep -qx "pm uninstall-system-updates $P" "$W/calls"'
check "no health: never a bare uninstall" '! grep -qx "pm uninstall-system-updates" "$W/calls"'
check "no health: refused" '[ "$(prop persist.lumen.core.refused)" = 130 ]'
check "no health: reason" '[ "$(prop persist.lumen.core.rollback)" = "$P 130 no-health" ]'
check "no health: state" '[ "$(prop sys.lumen.core.watch)" = "rolled-back $P 130 no-health" ]'
check "no health: not confirmed" '[ -z "$(prop persist.lumen.core.good)" ]'
check "no health: gave up at the deadline" '[ "$(cat "$W/slept")" -ge 180 ] && [ "$(cat "$W/slept")" -lt 190 ]'
check "no health: the projector restarts, after the update is gone" '[ "$(prop sys.powerctl)" = "reboot,lumen-core-rollback" ]'
check "no health: the restart is logged" 'tail -n 1 "$W/root/data/lumen/core/watch.log" | grep -q "restart after the rollback of $P 130"'

# 4b the same version again although it was refused: no second restart, only the call to its provider
reset; updated $P 130
printf '%s' "12 130" > "$W/props/persist.lumen.core.refused"
printf '4100\n' > "$W/pids.$P"
run
check "refused before: taken away again" 'grep -qx "pm uninstall-system-updates $P" "$W/calls"'
check "refused before: no second restart" '[ -z "$(prop sys.powerctl)" ]'
check "refused before: Core started again" 'grep -q "content query --uri content://org.lumen.core/info" "$W/calls"'
# another number that only looks like it is no earlier refusal
reset; updated $P 130
printf '%s' "1301 13" > "$W/props/persist.lumen.core.refused"
printf '4100\n' > "$W/pids.$P"
run
check "look-alike refused before: restart" '[ "$(prop sys.powerctl)" = "reboot,lumen-core-rollback" ]'
check "no health: logged" 'grep -q "rollback $P 130 no-health" "$W/root/data/lumen/core/watch.log"'

# 5 a health line of another version does not count
reset; updated $P 131
printf '%s' "$P 1310" > "$W/props/sys.lumen.core.health"
printf '4100\n' > "$W/pids.$P"
run
check "other version health: rollback" '[ "$(prop persist.lumen.core.rollback)" = "$P 131 no-health" ]'

# 6 a crash loop: healthy each start, but the process keeps coming back with a new pid
reset; updated $P 140
printf '%s' "$P 140" > "$W/props/sys.lumen.core.health"
printf '4100\n4200\n4300\n4400\n4500\n4600\n' > "$W/pids.$P"
run
check "crash loop: rollback" '[ "$(prop persist.lumen.core.rollback)" = "$P 140 crash-loop" ]'
check "crash loop: uninstall of the package" 'grep -qx "pm uninstall-system-updates $P" "$W/calls"'
# three restarts (four starts) stay inside the limit
reset; updated $P 141
printf '%s' "$P 141" > "$W/props/sys.lumen.core.health"
printf '4100\n4200\n\n4300\n4400\n' > "$W/pids.$P"
run
check "three restarts: kept" '! grep -q uninstall "$W/calls"'
check "three restarts: confirmed" '[ "$(prop persist.lumen.core.good)" = "$P 141" ]'

# 7 a boot loop: the fourth boot of an unconfirmed update takes it away at once
reset; updated $P 150
printf '%s' "$P 150 3" > "$W/props/persist.lumen.core.trial"
printf '%s' "$P 150" > "$W/props/sys.lumen.core.health"
printf '4100\n' > "$W/pids.$P"
run
check "boot loop: rollback" '[ "$(prop persist.lumen.core.rollback)" = "$P 150 boot-loop" ]'
check "boot loop: at once" '[ ! -f "$W/slept" ]'
# the third boot is still watched (and counted), then confirmed
reset; updated $P 151
printf '%s' "$P 151 2" > "$W/props/persist.lumen.core.trial"
printf '%s' "$P 151" > "$W/props/sys.lumen.core.health"
printf '4100\n' > "$W/pids.$P"
run
check "third boot: kept" '! grep -q uninstall "$W/calls"'
check "third boot: confirmed" '[ "$(prop persist.lumen.core.good)" = "$P 151" ]'
check "third boot: watched" '[ -f "$W/slept" ]'
# a trial of another version starts over
reset; updated $P 152
printf '%s' "$P 99 9" > "$W/props/persist.lumen.core.trial"
printf '%s' "$P 152" > "$W/props/sys.lumen.core.health"
printf '4100\n' > "$W/pids.$P"
run
check "other trial: kept" '! grep -q uninstall "$W/calls"'
# a confirmed update is not a trial any more
reset; updated $P 153
printf '%s' "$P 153" > "$W/props/persist.lumen.core.good"
printf '%s' "$P 153 3" > "$W/props/persist.lumen.core.trial"
printf '%s' "$P 153" > "$W/props/sys.lumen.core.health"
printf '4100\n' > "$W/pids.$P"
run
check "confirmed: not a trial" '! grep -q uninstall "$W/calls"'

# 8 the refused list: numbers only, each once, the newest eight
reset; updated $P 170
printf '%s' "1 2 x3 4 5 6 7 8 9 170" > "$W/props/persist.lumen.core.refused"
run
check "refused list" '[ "$(prop persist.lumen.core.refused)" = "2 4 5 6 7 8 9 170" ]'

# 9 a refused uninstall: recorded, the version still refused
reset; updated $P 180
: > "$W/refuse_uninstall"
run
check "uninstall refused: state" '[ "$(prop sys.lumen.core.watch)" = "failed $P 180 no-health" ]'
check "uninstall refused: still refused" '[ "$(prop persist.lumen.core.refused)" = 180 ]'
check "uninstall refused: logged" 'grep -q "rollback $P 180 failed" "$W/root/data/lumen/core/watch.log"'

# 10 a family's own Core package name (org.lumen.NAME.projector) is watched as well, look-alikes never
reset; updated $X 190
run
check "named Core package: rollback" '[ "$(prop persist.lumen.core.rollback)" = "$X 190 no-health" ]'
check "named Core package: uninstall of that package" 'grep -qx "pm uninstall-system-updates $X" "$W/calls"'
check "named Core package: the other one untouched" '! grep -qx "pm uninstall-system-updates $P" "$W/calls"'
check "look-alikes untouched" '! grep -q "uninstall-system-updates org.lumen.projectorx" "$W/calls" && ! grep -q "uninstall-system-updates org.lumen.a.b" "$W/calls"'

# 11 the log stays short
reset; updated $P 200
mkdir -p "$W/root/data/lumen/core"
i=0; while [ $i -lt 300 ]; do echo "old $i"; i=$((i + 1)); done > "$W/root/data/lumen/core/watch.log"
run
check "log trimmed" '[ "$(wc -l < "$W/root/data/lumen/core/watch.log")" -le 200 ] && tail -n 2 "$W/root/data/lumen/core/watch.log" | grep -q "rollback $P 200"'

# 12 the rc
check "rc: started on boot_completed" 'grep -A1 "^on property:sys.boot_completed=1" "$RC" | grep -q "start lumen_core_watch"'
check "rc: the script" 'grep -q "^service lumen_core_watch /system/bin/sh /system/etc/lumen/lumen_core_watch.sh" "$RC"'
check "rc: root" 'grep -q "^    user root" "$RC"'
check "rc: oneshot, disabled" 'grep -q "^    oneshot" "$RC" && grep -q "^    disabled" "$RC"'
check "rc: its data folder" 'grep -q "mkdir /data/lumen/core 0750 root system" "$RC"'

echo "core_watch_test: $pass passed, $fail failed"
[ "$fail" = 0 ]
