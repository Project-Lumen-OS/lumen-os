#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS: the watch over a start that never completes, on every projector that keeps two systems (image path
# /system/etc/lumen/lumen_escape.sh, started by lumen_escape.rc at post-fs-data). It ends at sys.boot_completed=1.
# A start counts as failed when system_server started 8 times without that, or after 15 min without it. The first start
# after an install formats the data and compiles, so the limit stays far above it. The 15 min are counted by this loop's
# own sleeps: a projector that goes to standby in the middle of a start does not lose them (/proc/uptime runs on there).
# Then it waits 15 s, so that a USB boot logger writes one more round, and looks once more: a start that completes in
# the meantime is a good one.
#
# What it does then:
#   a DSU try (ro.gsid.image_running=1, Lumen OS started by gsid on top of the stock system): a plain reboot. The try is
#     one-shot, so the next start is the stock system. fastbootd would leave the projector in the stock recovery with the
#     request kept in misc.
#   an installed Lumen OS: lumen_ota.sh escape. The first start of an install next to the stock system goes back to that
#     system on wiped data. Without a proven way back, the last step of the model
#     (last= of /system/etc/lumen/ota_gate.conf).
# Quiet while the gate can still take an update back in this start: sys.lumen.ota is pending or rollback and
# /metadata/lumen_ota/no_rollback does not name this slot. The gate acts first (a rollback after 4 system_server
# starts or 480 s, or reboot,lumen-ota-stuck). Once it wrote no_rollback for this slot, or the slot is marked, the
# rules above apply again. The 15 min hold even while the gate can act, should its watch not run.
R=${LUMEN_OTA_ROOT:-}  # empty on the projector, a folder of the test in :ota-image
D=$R/metadata/lumen_ota
LIMIT=900              # s awake without boot_completed
STARTS=8               # starts of system_server without boot_completed
cur=$(getprop ro.boot.slot_suffix)
if [ -z "$cur" ]; then
  cur=$(getprop sys.lumen.half)   # one half, see lumen_ota.sh: its state lies in /data
  [ -z "$cur" ] || D=$R/data/misc/lumen_ota
fi
say() { log -t lumen_escape "$*"; }
live() { [ "$(getprop ro.gsid.image_running)" = 1 ]; }
completed() {  # 0 = the start is a good one; the count of the restarts in a row ends with it (in a DSU try /metadata is stock's)
  [ "$(getprop sys.boot_completed)" = 1 ] || return 1
  live || rm -f "$D/restarts" 2>/dev/null
  return 0
}
gate_acts() {  # 0 = the gate can still take the update back by itself
  case "$(getprop sys.lumen.ota)" in pending|rollback) ;; *) return 1 ;; esac
  nr=; read -r nr _ 2>/dev/null < "$D/no_rollback"
  [ "$nr" != "$cur" ]
}
t=0 waited=
while :; do
  completed && exit 0
  if [ "$t" -lt $LIMIT ]; then
    n=$(getprop sys.system_server.start_count)
    case "$n" in ''|*[!0-9]*) n=0 ;; esac
    if gate_acts; then
      [ -n "$waited" ] || say "update slot $cur: the OTA gate acts first (sys.lumen.ota=$(getprop sys.lumen.ota))"
      waited=1 n=0
    fi
    if [ "$n" -lt $STARTS ]; then sleep 5; t=$((t + 5)); continue; fi
  fi
  say "start not completed (system_server starts=$(getprop sys.system_server.start_count), ${t} s)"
  sleep 15
  completed && { say "completed after all"; exit 0; }
  if live; then
    say "DSU try: rebooting into the stock system"
    setprop sys.powerctl reboot
  else
    sh "$R/system/etc/lumen/lumen_ota.sh" escape
  fi
  exit 0
done
