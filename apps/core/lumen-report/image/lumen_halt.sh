#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Who keeps the data partition in use when the projector goes off (/system/etc/lumen/lumen_halt.sh, service lumen_halt of lumen_report.rc).
# init ends all services, then vold, and unmounts /data, which takes about 1.5 s. If somebody still uses /data, init tries until 6 s are over, writes some
# seconds of debug output, kills everything and tries once more: 12 s in place of 4 on X50, TITAN and T10, and that output pushes the names out of the
# memory of the kernel. init starts this one itself when the power goes off ("shutdown critical") and leaves it alone until the end. HALT_WAIT steps after
# vold it writes who holds /data, and sends those the same KILL that init sends some seconds later, so /data gets its clean end. A usual power-off says
# nothing. Its lines (tag lumen-halt) go into pmsg, which outlives a warm start: pstore/logcat_pmsg.txt of the next report.
# No personal data: names of programs, and of a path only its first folders.

# R is empty on the device (init gives services a clean environment); the host test sets it.
R=${LUMEN_REPORT_ROOT:-}
HALT_STEPS=70    # of 0.2 s
HALT_WAIT=12
HALT_AGAIN=22
# never ended here: init's own helpers for this very moment, the watchdog, and the server of an update that is not merged yet
HALT_SPARED=" init ueventd apexd vdc watchdogd fsck.f2fs e2fsck "
# reads ls -l of the folders fd and the links cwd, root and exe, then the maps under the names that head writes. The expressions stand behind substr and index: see the
# leak that lumen_scrub.sh tells of
HALT_AWK='
function short(p,   a, n, i, m, s) {
  n = split(p, a, "/"); m = 5
  if (a[3] == "media") m = 3
  if (a[3] == "local") m = 4
  for (i = 2; i <= n && i <= m; i++) s = s "/" a[i]
  gsub(/[^A-Za-z0-9_.@:\/-]/, "_", s)
  return s
}
function pid(p) { sub(/^.*\/proc\//, "", p); sub(/\/.*$/, "", p); return p }
function seen(id, how, p) {
  if (id == "" || (id in got) || (p != "/data" && substr(p, 1, 6) != "/data/")) return
  got[id] = 1; print id, how, short(p)
}
substr($0, 1, 4) == "==> " { now = pid($2); next }
substr($0, 1, 1) == "/" { now = pid($0); next }
{ at = index($0, " -> /data") }
at {
  how = "open"; id = now; from = substr($0, 1, at - 1)
  if (match(from, /\/proc\/[0-9]+\/(cwd|root|exe)$/)) { id = pid(from); how = substr(from, length(from) - 2); if (how == "oot") how = "root" }
  seen(id, how, substr($0, at + 4)); next
}
{ at = index($0, " /data/") }
at && now != "" { seen(now, "mapped", substr($0, at + 1)) }'

halt_say() { log -p w -t lumen-halt "$1"; }
halt_mounted() {
  while read -r _ m _; do [ "$m" = /data ] && return 0; done < "$R/proc/mounts"
  return 1
}
# the holders, one line each, and their numbers in HELD
halt_holders() {
  HELD= n=0
  set -- $({ ls -l "$R"/proc/[0-9]*/fd "$R"/proc/[0-9]*/cwd "$R"/proc/[0-9]*/root "$R"/proc/[0-9]*/exe; head -v -n 20000 "$R"/proc/[0-9]*/maps; } 2> /dev/null | awk "$HALT_AWK")
  while [ $# -ge 3 ]; do
    c=
    read -r c 2> /dev/null < "$R/proc/$1/comm"
    if [ -n "$c" ] && [ "$1" != $$ ]; then
      HELD="$HELD $1"
      n=$((n + 1))
      [ "$n" -gt 12 ] || halt_say "/data is held by $c ($1): $2 $3"
    fi
    shift 3
  done
  while read -r d m k _; do
    case "$m" in /data) continue ;; esac
    case "$d $m" in /data/*|*" /data/"*) n=$((n + 1)); halt_say "/data is held by a mount: $k on $(echo "$m" | cut -d/ -f1-4)" ;; esac
  done < "$R/proc/mounts"
  for f in "$R"/sys/block/loop*/loop/backing_file; do
    b=
    read -r b 2> /dev/null < "$f"
    case "$b" in /data/*) n=$((n + 1)); f=${f%/loop/*}; halt_say "/data is held by ${f##*/}: $(echo "$b" | cut -d/ -f1-4)" ;; esac
  done
  [ "$n" -gt 0 ] || halt_say "/data is held by no program, mount or loop device: the kernel itself keeps it"
}
halt_end() {
  for p in $HELD; do
    c=
    read -r c 2> /dev/null < "$R/proc/$p/comm"
    case "$HALT_SPARED" in *" $c "*) continue ;; esac
    case "$c" in ''|snapuserd*) continue ;; esac
    [ "$p" -gt 1 ] && kill -9 "$p" 2> /dev/null && halt_say "ended $c ($p)"
  done
}

t=0 gone=0 look=
while [ "$t" -lt "$HALT_STEPS" ]; do
  if ! halt_mounted; then
    [ -z "$look" ] || halt_say "/data is free, $(((t - look) * 2)) tenths of a second after the first look"
    exit 0
  fi
  if [ "$gone" -gt 0 ] || ! pidof vold > /dev/null; then gone=$((gone + 1)); fi
  case "$gone" in
    "$HALT_WAIT") look=$t; halt_say "/data is still in use $((HALT_WAIT * 2)) tenths of a second after vold"; halt_holders; halt_end ;;
    "$HALT_AGAIN") halt_say "/data is still in use"; halt_holders ;;
  esac
  sleep 0.2
  t=$((t + 1))
done
exit 0
