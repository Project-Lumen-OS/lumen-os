#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS boot rescue (image path /system/etc/lumen/lumen_rescue.sh, 0755 root:root; run only by
# /system/etc/init/lumen_rescue.rc as root, u:r:su:s0).
#
#   lumen_rescue.sh count   exec at 'on init': one more start of this slot; when the 3 starts before it
#                         all failed to reach sys.boot_completed -> reboot,fastboot
#   lumen_rescue.sh ok      background at sys.boot_completed=1: the start completed, counter back to 0
#
# A projector whose system fails to complete boot 3 times in a row
# restarts into fastbootd (the same 'reboot,fastboot' as 'adb reboot fastboot'), where a computer can write the
# system again without wiping data. Without it a projector in a boot loop (lamp off, no adb, no fastboot, e.g. the
# loop of the PWM watchdog of the vendor) could only be saved with the USB stick of the stock. XGIMI's fastbootd leaves by itself after about 2 minutes and the projector starts normally
# again; a system that still fails comes back to fastbootd after 3 more failed starts.
#
# 'on init' is the first trigger after first-stage init mounted /metadata (fstab.mt9952:
# first_stage_mount) with logd started, so a loop that dies anywhere later (vendor init, data mount,
# post-fs-data, zygote, system_server, the PWM watchdog at ~20 s) is counted. A failure before init's
# second stage (kernel, first-stage mount, dm-verity) is not: nothing of /system runs there.
# A start that hangs without a reset is the matter of lumen_escape.sh: it restarts the projector (last=restart of
# ota_gate.conf), so such a start is counted here as well.
#
# Counter /metadata/lumen_rescue/count = "<n> <slot>": starts of <slot> since its last completed boot,
# this one included. Another slot starts at 0 (OTA rollback, bootloader slot fallback, an install into
# the other slot), so every slot gets its own 3 tries. Reset before rebooting to fastbootd.
# Not fighting the OTA gate (lumen_ota.sh): on an update slot (libsnapshot indicator names the other
# slot) the gate rolls back by itself at its attempt 4, at post-fs-data of this same start. Rescue waits
# for that while the gate can still do it: at most OTA_GRACE more starts (an update that dies before
# post-fs-data never reaches the gate), and not at all once lumen_ota.sh wrote no_rollback for this slot
# (slot marked successful, boot HAL failure, an update cancelled in fastbootd, or a rollback that did
# not take effect).
# Kill switch: ro.lumen.rescue=0 (image) or the file /metadata/lumen_rescue/off (adb root on a running
# system): starts are still counted and logged, nothing reboots.
# Log: /metadata/lumen_rescue/log.txt and logcat tag lumen_rescue (log.txt moves to log.old at 64 KiB).
# Writes only its own files; init writes the fastbootd request into misc (bootloader message) exactly
# as for 'adb reboot fastboot'. No HAL call, no /data access: a few short process spawns per boot.

R=${Z9X_ROOT:-}        # empty on the projector; tools/devices/test/lumen_ota_test.sh points it at a temp dir
D=$R/metadata/lumen_rescue
# The state folder of an image before the files were named by their function (platform/image/lumen_legacy_names.tsv): this script reads it
# at 'on init', before lumen_migrate.sh (post-fs-data), so it moves it itself, once.
[ -d "$R/metadata/z9x_rescue" ] && [ ! -e "$D" ] && mv "$R/metadata/z9x_rescue" "$D"   # lumen-compat(3.0)
RESCUE_AFTER=3         # failed starts in a row
OTA_GRACE=3            # more starts an update slot gets for lumen_ota.sh's own rollback
LOG_MAX=65536
TAG=lumen_rescue

say() {
  log -t "$TAG" "$*"
  up=; read -r up _ 2>/dev/null < "$R/proc/uptime"
  echo "$(date +%m%d-%H%M%S) up ${up%%.*}s $*" 2>/dev/null >> "$D/log.txt"
}

cur=$(getprop ro.boot.slot_suffix)

off() { [ "$(getprop ro.lumen.rescue)" = 0 ] || [ -e "$D/off" ]; }

ota_waits() {  # 0 = lumen_ota.sh can still roll this update slot back by itself
  [ -n "$cur" ] && [ "$(getprop ro.lumen.ota.gate)" != 0 ] || return 1
  src=; read -r src _ 2>/dev/null < "$R/metadata/ota/snapshot-boot"
  [ -n "$src" ] && [ "$src" != "$cur" ] || return 1
  nr=; read -r nr _ 2>/dev/null < "$R/metadata/lumen_ota/no_rollback"
  [ "$nr" != "$cur" ]
}

case "$1" in
count)
  mkdir -p "$D" 2>/dev/null
  if [ -f "$D/log.txt" ] && [ $(wc -c < "$D/log.txt") -gt $LOG_MAX ]; then mv -f "$D/log.txt" "$D/log.old" 2>/dev/null; fi
  n=; s=
  read -r n s 2>/dev/null < "$D/count"
  case "$n" in ''|*[!0-9]*) n=0 ;; esac
  if [ "$s" != "$cur" ]; then
    [ "$n" -gt 0 ] && say "slot ${s:-?} -> ${cur:-?}: count starts over (was $n)"
    n=0
  fi
  # n = earlier starts of this slot that did not complete boot
  if [ "$n" -ge $RESCUE_AFTER ]; then
    if ota_waits && [ "$n" -lt $((RESCUE_AFTER + OTA_GRACE)) ]; then
      say "start $((n + 1)) of $cur after $n failed: update slot, lumen_ota.sh rolls back first"
    elif off; then
      say "start $((n + 1)) of $cur after $n failed: rescue is off (ro.lumen.rescue=0 or $D/off), no reboot"
    elif echo "0 $cur" 2>/dev/null > "$D/count"; then
      say "RESCUE: $n starts of $cur in a row did not complete boot: reboot,fastboot (lumen-install rescue)"
      setprop sys.powerctl reboot,fastboot
      exit 0
    else
      say "RESCUE needed after $n failed starts of $cur, but $D/count cannot be reset: no reboot"
    fi
  fi
  n=$((n + 1))
  if echo "$n $cur" 2>/dev/null > "$D/count"; then say "start $n of $cur"
  else say "cannot write $D/count (start $n of $cur)"; fi
  ;;
ok)
  mkdir -p "$D" 2>/dev/null
  n=; read -r n _ 2>/dev/null < "$D/count"
  if echo "0 $cur" 2>/dev/null > "$D/count"; then say "boot completed on $cur (start ${n:-?})"
  else say "boot completed on $cur, but $D/count cannot be reset"; fi
  ;;
*)
  echo "usage: lumen_rescue.sh count|ok" >&2
  exit 2
  ;;
esac
exit 0
