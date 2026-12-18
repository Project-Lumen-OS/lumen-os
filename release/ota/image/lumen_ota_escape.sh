#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS: when the boot does not complete, reboot into fastbootd. Fork of overlay/debug/lumen_escape.sh for the
# projectors with the neutral OTA gate (tools/devices/ota/image/lumen_ota.sh); same image path
# /system/etc/xgimi/lumen_escape.sh, started by the unchanged lumen_escape.rc at post-fs-data. Its own file name
# differs from the origin's because tools/image/compose.sh stages every input flat into one folder.
# Triggers: system_server started 8 times without sys.boot_completed=1, or 15 min of uptime without it.
# Waits 15 s before the reboot so the USB boot logger (lumen_earlylog) writes one more round.
# Quiet while the OTA gate can still act on this boot: sys.lumen.ota is pending or rollback and
# /metadata/lumen_ota/no_rollback does not name this slot. The gate acts first (a rollback after 4 system_server
# starts or 480 s, or reboot,lumen-ota-stuck); once it wrote no_rollback for this slot, or the slot is marked, the
# triggers above apply again. The 15 min uptime limit holds even while the gate can act: should its watch not run,
# a crash loop still ends in fastbootd.
# During a DSU try (ro.gsid.image_running=1, Lumen OS started by gsid on top of the stock system) the same triggers
# end in a plain reboot instead: the try is one-shot, so the next boot is the stock system; fastbootd would leave the
# stock projector in recovery with the request kept in misc.
# A first start of an installed Lumen OS next to the stock system (written from a DSU try: the slot is not marked
# successful yet, the other slot holds a stock system marked successful with verification on in its vbmeta) ends in
# the stock system on wiped data instead (lumen_ota.sh tostock auto: the recovery wipe request, set-active-boot-slot
# of the stock slot, reboot,recovery; the DSU install safety review, F4): such a projector may have
# no computer, and HB fastbootd has no idle timeout. fastbootd stays where a computer installed Lumen OS (both
# vbmeta slots with verification off), after a successful first start, and whenever the way back cannot be proven.
R=${LUMEN_OTA_ROOT:-}  # empty on the projector; tools/devices/test/lumen_ota_test.sh points it at a temp dir
cur=$(getprop ro.boot.slot_suffix)
waited=
gate_acts() {  # 0 = the OTA gate can still roll this boot back by itself
  case "$(getprop sys.lumen.ota)" in pending|rollback) ;; *) return 1 ;; esac
  nr=; read -r nr _ 2>/dev/null < "$R/metadata/lumen_ota/no_rollback"
  [ "$nr" != "$cur" ]
}
while :; do
  [ "$(getprop sys.boot_completed)" = 1 ] && exit 0
  up=; read -r up _ 2>/dev/null < "$R/proc/uptime"; up=${up%%.*}
  case "$up" in ''|*[!0-9]*) up=0 ;; esac
  if [ "$up" -lt 900 ] && gate_acts; then
    [ -n "$waited" ] || log -t lumen_escape "update slot $cur: the OTA gate acts first (sys.lumen.ota=$(getprop sys.lumen.ota))"
    waited=1
    sleep 5
    continue
  fi
  n=$(getprop sys.system_server.start_count)
  case "$n" in ''|*[!0-9]*) n=0 ;; esac
  if [ "$n" -ge 8 ] || [ "$up" -ge 900 ]; then
    if [ "$(getprop ro.gsid.image_running)" = 1 ]; then
      log -t lumen_escape "DSU try: boot not completed (system_server starts=$n, uptime=${up}s): rebooting into the stock system"
      sleep 15
      setprop sys.powerctl reboot
      exit 0
    fi
    log -t lumen_escape "boot not completed (system_server starts=$n, uptime=${up}s)"
    sleep 15
    if sh "$R/system/etc/lumen/lumen_ota.sh" tostock auto; then
      log -t lumen_escape "first start of slot $cur never completed: back to the stock slot, its recovery wipes the data"
      exit 0
    fi
    log -t lumen_escape "boot not completed (system_server starts=$n, uptime=${up}s): rebooting into fastbootd"
    setprop sys.powerctl reboot,fastboot
    exit 0
  fi
  sleep 5
done
