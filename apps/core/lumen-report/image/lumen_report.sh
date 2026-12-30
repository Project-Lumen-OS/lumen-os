#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen problem report logs (/system/etc/lumen/lumen_report.sh 0755, started by lumen_report.rc as a root oneshot).
# The report app (apps/core/lumen-report RootLogs, inside the projector app) is not the system uid on every model, and
# Android 13+ hands such an app only its own log lines unless the user answers a dialog. Problem reports must always
# carry the system log without asking, so the app sets sys.lumen.report.req to a fresh token and this
# script collects the logs as root, answers in sys.lumen.report.done = "<token> ok|busy|none|refused", waits until the
# app acknowledged the read (sys.lumen.report.ack = <token>, at most ACK_STEPS) and removes the files again.
#
# Output /dev/lumen_report (tmpfs, gone at reboot), folder 0750 and files 0640, owner root, group = the uid of the
# report app (HOSTS, read from packages.list), so no other app can read them:
#   token              the request token (the app reads nothing whose token differs)
#   logcat.txt         logcat -d -D of main, system and events (-v threadtime -v uid), the last CAP_LOG bytes
#   crash.txt          the crash buffer, the last CAP_CRASH bytes
#   kernel.txt         dmesg, the last CAP_KERNEL bytes
#   hdmi_control.txt   dumpsys hdmi_control (CEC), audio.txt dumpsys audio, power.txt dumpsys power: the first
#                      CAP_DUMP bytes each, every dumpsys bounded to DUMP_TIMEOUT seconds
#   times.txt          the token, then "<uptime in s> <step>" as each step begins, the last one "ready". Written line by line, so an app that has
#                      waited long enough sees what is slow before the token is there
#   names.txt          the names of networks and devices that the system has stored (NAMES_AWK). No part of a report: the app takes
#                      each of them out of every line, and Android tells an app without a system permission none of them
# Every line passes scrub() of lumen_scrub.sh before it is written.
# A request closer than MIN_GAP_CS after the last collection answers busy; a token that is not 1-24 of [0-9a-z-] gets
# no answer and nothing runs; an image whose reports are off (ro.lumen.report.url=off) answers refused.
# A request that comes while this runs is not started twice by init: the script serves the newest token before it exits.
# The log of the last starts is kept by lumen_logkeep.sh. A report request also hands the app its files (persist.txt, export folder below).
# mksh + toybox + awk only.

. "${LUMEN_REPORT_ROOT:-}/system/etc/lumen/lumen_scrub.sh" || exit 1
OUT=$R/dev/lumen_report
MIN_GAP_CS=1000
# 0.25 s steps: the app reads the files within a few seconds, 60 s at most
ACK_STEPS=${LUMEN_REPORT_ACK_STEPS:-240}
CAP_LOG=6291456
# what logcat may hand the scrub at most: the cap plus room for the markers
RAW_LOG=7340032
CAP_CRASH=524288
CAP_KERNEL=1048576
CAP_DUMP=262144
DUMP_TIMEOUT=5
FILES="token times.txt names.txt logcat.txt crash.txt kernel.txt hdmi_control.txt audio.txt power.txt persist.txt"
# the app reads the kept starts for up to some minutes (filter and scrub of up to a few hundred MB): the wait for its
# ack when it got them, 0.25 s steps
ACK_STEPS_KEPT=${LUMEN_REPORT_ACK_STEPS_KEPT:-2400}

# step WHAT: it begins now
step() {
  read -r up _ < "$R/proc/uptime"
  echo "$up $1" >> "$OUT/times.txt"
}

# scrubbed IN OUT: IN scrubbed into OUT, or one line saying it could not be: never an unscrubbed line
scrubbed() {
  scrub < "$1" > "$2" && return 0
  echo "(left out: the text could not be scrubbed)" > "$2"
}

# collect NAME CAP COMMAND...: the scrubbed output of COMMAND, its newest CAP bytes
collect() {
  name=$1 cap=$2
  shift 2
  step "read $name"
  "$@" 2>&1 | tail -c "$RAW_LOG" > "$OUT/.raw"
  step "scrub $name"
  scrubbed "$OUT/.raw" "$OUT/.scrubbed"
  tail -c "$cap" "$OUT/.scrubbed" > "$OUT/$name.new"
  rm -f "$OUT/.raw" "$OUT/.scrubbed"
  put "$name"
}

# "<wifi|bluetooth> <name>" of every network, of the own hotspot and of every device in the files of the system, for names.txt
NAMES_AWK='
index(FILENAME, ".xml") {
  if (!index($0, "name=\"SSID\"") && !index($0, "name=\"WifiSsid\"")) next
  v = substr($0, index($0, ">") + 1); i = index(v, "</")
  if (i > 1) print "wifi " substr(v, 1, i - 1)
  next
}
index($0, "Name = ") == 1 || index($0, "Aliase = ") == 1 { print "bluetooth " substr($0, index($0, "= ") + 2) }'
names() {
  set --
  for f in "$R/data/misc/apexdata/com.android.wifi/WifiConfigStore.xml" "$R/data/misc/apexdata/com.android.wifi/WifiConfigStoreSoftAp.xml" \
      "$R/data/misc_ce/0/apexdata/com.android.wifi/WifiConfigStore.xml" "$R/data/misc/bluedroid/bt_config.conf"; do
    [ -f "$f" ] && set -- "$@" "$f"
  done
  : > "$OUT/names.txt.new"
  [ $# -gt 0 ] && awk "$NAMES_AWK" "$@" 2> /dev/null | head -c 65536 > "$OUT/names.txt.new"
  put names.txt
}

valid() {
  case "$1" in ''|*[!0-9a-z-]*) return 1 ;; esac
  [ "${#1}" -le 24 ]
}

clear_out() {
  for f in $FILES; do rm -f "$OUT/$f" "$OUT/$f.new"; done
  rm -f "$OUT/.raw" "$OUT/.scrubbed"
  rm -rf "$LK/export"
}

# the kept starts for the app: LK/export (0750, group = the report app) holds a hard link of every finished
# (compressed) chunk and a copy of every open one, named <start>.<file>; persist.txt lists "<name> <bytes>" (pstore
# files as <start>.pstore.<file>) plus budget.txt. The chunks were scrubbed when they were written (keep).
export_kept() {
  X=$LK/export
  rm -rf "$X"
  ls -d "$LK"/b[0-9]* > /dev/null 2>&1 || return 1
  mkdir -p "$X" && chown "0:$gid" "$X" && chmod 0750 "$X" || return 1
  : > "$OUT/persist.txt.new"
  for b in "$LK"/b[0-9]*; do
    [ -d "$b" ] || continue
    bn=${b##*/}
    for f in "$b"/* "$b"/pstore/*; do
      [ -f "$f" ] || continue
      case "$f" in "$b"/pstore/*) name=$bn.pstore.${f##*/} ;; *) name=$bn.${f##*/} ;; esac
      case "$f" in
        *.gz) ln "$f" "$X/$name" 2> /dev/null || cp "$f" "$X/$name" ;;
        *) cp "$f" "$X/$name" ;;                     # an open chunk: the writer goes on adding to it
      esac
      chown "0:$gid" "$X/$name" && chmod 0640 "$X/$name" || continue
      echo "$name $(stat -c %s "$X/$name")" >> "$OUT/persist.txt.new"
    done
  done
  [ -f "$LK/budget.txt" ] && cp "$LK/budget.txt" "$X/budget.txt" && chown "0:$gid" "$X/budget.txt" && chmod 0640 "$X/budget.txt" && echo "budget.txt $(stat -c %s "$X/budget.txt")" >> "$OUT/persist.txt.new"
  put persist.txt
}

# put NAME: OUT/NAME.new (written by the caller) gets its owner and mode, then replaces NAME
put() {
  chown "0:$gid" "$OUT/$1.new" && chmod 0640 "$OUT/$1.new" && mv -f "$OUT/$1.new" "$OUT/$1"
}

serve() {
  clear_out
  [ "$(getprop ro.lumen.report.url)" = off ] && { setprop sys.lumen.report.done "$req refused"; return; }
  gid=$(host_gid) || { setprop sys.lumen.report.done "$req none"; return; }
  mkdir -p "$OUT" && chown "0:$gid" "$OUT" && chmod 0750 "$OUT" || { setprop sys.lumen.report.done "$req none"; return; }

  # the floor between two collections, in 1/100 s of uptime
  now=$(sed -n 's/^\([0-9]*\)\.\([0-9][0-9]\).*/\1\2/p' "$R/proc/uptime" 2>/dev/null)
  case "$now" in ''|*[!0-9]*) setprop sys.lumen.report.done "$req none"; return ;; esac
  last=$(cat "$OUT/.last" 2>/dev/null)
  case "$last" in ''|*[!0-9]*) last=0 ;; esac
  gap=$((now - last))
  if [ "$last" -ne 0 ] && [ "$gap" -ge 0 ] && [ "$gap" -lt "$MIN_GAP_CS" ]; then
    setprop sys.lumen.report.done "$req busy"
    return
  fi
  echo "$now" > "$OUT/.last"
  chmod 0600 "$OUT/.last"
  umask 077

  printf '%s\n' "$req" > "$OUT/times.txt.new"
  put times.txt
  step names.txt
  names
  collect logcat.txt "$CAP_LOG" logcat -d -D -b main,system,events -v threadtime -v uid
  collect crash.txt "$CAP_CRASH" logcat -d -b crash -v threadtime -v uid
  collect kernel.txt "$CAP_KERNEL" dmesg
  for s in hdmi_control audio power; do
    step "$s.txt"
    dumpsys -t "$DUMP_TIMEOUT" "$s" 2>&1 | head -c "$CAP_DUMP" > "$OUT/.raw"
    scrubbed "$OUT/.raw" "$OUT/.scrubbed"
    head -c "$CAP_DUMP" "$OUT/.scrubbed" > "$OUT/$s.txt.new"
    rm -f "$OUT/.raw" "$OUT/.scrubbed"
    put "$s.txt"
  done
  steps=$ACK_STEPS
  step "kept starts"
  export_kept && steps=$ACK_STEPS_KEPT
  printf '%s\n' "$req" > "$OUT/token.new"
  if ! put token; then
    clear_out
    setprop sys.lumen.report.done "$req none"
    return
  fi
  step ready
  setprop sys.lumen.report.done "$req ok"

  # the app reads the files, then acknowledges; they never stay longer than ACK_STEPS (ACK_STEPS_KEPT with kept starts)
  n=0
  while [ "$n" -lt "$steps" ]; do
    [ "$(getprop sys.lumen.report.ack)" = "$req" ] && break
    [ "$(getprop sys.lumen.report.req)" = "$req" ] || break
    sleep 0.25
    n=$((n + 1))
  done
  clear_out
}

req=$(getprop sys.lumen.report.req)
valid "$req" || exit 0
# this request has its answer: init only looks for a newer one (lumen_report.rc)
case "$(getprop sys.lumen.report.done)" in "$req "*) exit 0 ;; esac
while :; do
  serve
  next=$(getprop sys.lumen.report.req)
  [ "$next" != "$req" ] && valid "$next" || break
  req=$next
done
exit 0
