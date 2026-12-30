#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The way out of a start that never completes, `lumen_ota.sh escape` (/system/etc/lumen/lumen_ota_escape.sh, never started by itself): back to the stock
# system in the other half, or the last step of the model. It needs lumen_ota_hal.sh, and R, D, CONF, cur, curn, other, othern, say(), put(), restart() and
# avb_flags() of lumen_ota.sh.

RESTARTS_MAX=3         # restarts in a row of last=restart
NL='
'

# ---- first start
# An installed Lumen OS that was written from a DSU try keeps the stock system in the other slot until the first
# update. When the first start of this slot (not marked successful) never completes, lumen_escape.sh runs 'escape',
# which goes back there. Users have no way back from inside Lumen OS: the XGIMI recovery USB stick brings
# the stock system back.
# A stock fallback: vbmeta<other> has AVB flags 0 (verification on: no Lumen OS system starts from that slot, so it
# is the stock system the in-DSU installer kept; the computer installer disables verification in both slots), no
# update pending (/metadata/ota/snapshot-boot) and merge status none, the boot HAL reads the current slot as this
# one and the other slot as marked successful and bootable (tries left: the bootloader skips a slot without tries
# even when it is marked successful). Order of the writes:
#   1. the recovery wipe request in misc bytes 0..2047 ("boot-recovery", "recovery --wipe_data --reason=..."),
#      read back: whichever slot starts next, its recovery (the stock recovery in both boot slots: the installer
#      refuses boot_a != boot_b) formats /data and /metadata first, so stock never starts on Lumen OS's data;
#   2. set-active-boot-slot <stock>, read back (set_active);
#   3. reboot,recovery (init keeps a BCB whose command is set).
MISC=$R/dev/block/by-name/misc
# Since 1.0.10-beta6 the in-DSU installer also gives the stock slot's vbmeta flags 3 after the switch,
# so the first update (it goes to that slot and never writes vbmeta) boots; stock starts with it (device test of both
# slots with flags 3). Such a stock slot is known by the installer's record in the MANIFEST of this
# slot's lumen_blobs partition: stock_slot=<that slot>, stock_system=<first sector of its system in super>:<sha256 of
# the 4096 bytes there> and stock_table=<byte offset of its primary LP metadata in super>:<sha256 of the first 80
# bytes>. The running slot's own LP table names only its own partitions (system<other> is not mapped here), so both
# are read from super. The record holds only while that slot's table and the start of its system are unchanged: an
# update to slot <other> rewrites its table first (the record, carried over in lumen_blobs, then also names the running
# slot). A computer install leaves no record: the last step of the model there.
stock_record() {  # -> 0 when the record names slot $other and its table and system still match; SR_WHY says why not
  SR_WHY=
  bl=$R/dev/block/mapper/lumen_blobs$cur
  sp=$R/dev/block/by-name/super
  [ -e "$bl" ] || { SR_WHY="no lumen_blobs$cur"; return 1; }
  man=$(timeout 3 dd if="$bl" bs=65536 count=64 2>/dev/null | timeout 3 tar -xOf - MANIFEST 2>/dev/null)
  rs=$(printf '%s\n' "$man" | sed -n 's/^stock_slot=//p' | head -n 1)
  rsys=$(printf '%s\n' "$man" | sed -n 's/^stock_system=//p' | head -n 1)
  rtab=$(printf '%s\n' "$man" | sed -n 's/^stock_table=//p' | head -n 1)
  ssec=${rsys%%:*} toff=${rtab%%:*}
  case "$rsys:$rtab" in
    [0-9]*:????????????????????????????????????????????????????????????????:[0-9]*:????????????????????????????????????????????????????????????????) ;;
    *) SR_WHY="no record of a stock system in slot $other"; return 1 ;; esac
  case "$ssec$toff" in *[!0-9]*) SR_WHY="no record of a stock system in slot $other"; return 1 ;; esac
  # the table offset is small (12288 + slot * metadata size); 32-bit shell arithmetic only on it
  if [ ${#toff} -gt 9 ] || [ $((toff % 16)) != 0 ]; then SR_WHY="no record of a stock system in slot $other"; return 1; fi
  [ "$rs" = "$other" ] || { SR_WHY="the record names slot ${rs:-none}, not $other"; return 1; }
  [ -e "$sp" ] || { SR_WHY="no super"; return 1; }
  th=$(timeout 3 dd if="$sp" bs=16 skip=$((toff / 16)) count=5 2>/dev/null | sha256sum | cut -d' ' -f1)
  [ "$th" = "${rtab#*:}" ] || { SR_WHY="the partition table of slot $other changed since the install (an update)"; return 1; }
  hd=$(timeout 3 dd if="$sp" bs=512 skip="$ssec" count=8 2>/dev/null | sha256sum | cut -d' ' -f1)
  [ "$hd" = "${rsys#*:}" ] || { SR_WHY="system$other is no longer the stock system the installer recorded"; return 1; }
  return 0
}
stock_fallback() {  # -> 0 when slot $other is a stock fallback; TS_WHY says why not (vbmeta first: no HAL call then)
  TS_WHY=
  if [ -z "$othern" ]; then TS_WHY="no slot suffix"; return 1; fi
  vf=$(avb_flags "vbmeta$other")
  case "$vf" in
    0) ;;
    3) stock_record || { TS_WHY="vbmeta$other flags 3, $SR_WHY: no stock system in slot $other"; return 1; } ;;
    *) TS_WHY="vbmeta$other flags $vf: no stock system in slot $other"; return 1 ;;
  esac
  if [ -e "$R/metadata/ota/snapshot-boot" ]; then TS_WHY="an update is pending"; return 1; fi
  if ! load_conf; then TS_WHY="gate conf: $CONF_WHY"; return 1; fi
  if [ "$HK" = bootctl ] && [ ! -x "$BOOTCTL" ]; then TS_WHY="no bootctl"; return 1; fi
  if ! slot_read current; then TS_WHY="current slot unknown (boot HAL)"; return 1; fi
  if [ "$HV" != "$curn" ]; then TS_WHY="current slot $HV, slot suffix $cur"; return 1; fi
  merge_state
  if [ "$MS" != none ]; then TS_WHY="snapshot merge status ${MS:-unknown}"; return 1; fi
  is_marked "$othern"
  case $? in
    0) ;;
    1) TS_WHY="slot $other is not marked successful (or has no tries left)"; return 1 ;;
    *) TS_WHY="cannot read whether slot $other is marked (boot HAL)"; return 1 ;;
  esac
  is_bootable "$othern"
  case $? in
    0) ;;
    1) TS_WHY="slot $other is not bootable"; return 1 ;;
    *) TS_WHY="cannot read whether slot $other is bootable (boot HAL)"; return 1 ;;
  esac
  return 0
}
bcb_wipe() {  # reason -> 0 when misc bytes 0..2047 read back as the wipe request; the old bytes in $D/bcb.old
  [ -e "$MISC" ] || { say "escape: no $MISC"; return 1; }
  ba="recovery${NL}--wipe_data${NL}--reason=$1${NL}"
  { printf 'boot-recovery'; head -c 51 /dev/zero; printf '%s' "$ba"; head -c $((1984 - ${#ba})) /dev/zero; } 2>/dev/null > "$D/bcb.new"
  [ $(( $(wc -c < "$D/bcb.new" 2>/dev/null) + 0 )) -eq 2048 ] || { say "escape: wipe request not built"; rm -f "$D/bcb.new"; return 1; }
  dd if="$MISC" of="$D/bcb.old" bs=2048 count=1 2>/dev/null
  [ $(( $(wc -c < "$D/bcb.old" 2>/dev/null) + 0 )) -eq 2048 ] || { say "escape: misc not readable"; rm -f "$D/bcb.new" "$D/bcb.old"; return 1; }
  dd if="$D/bcb.new" of="$MISC" bs=2048 count=1 conv=notrunc 2>/dev/null
  sync
  if dd if="$MISC" bs=2048 count=1 2>/dev/null | cmp -s - "$D/bcb.new"; then rm -f "$D/bcb.new"; return 0; fi
  say "escape: the wipe request does not read back"
  bcb_restore
  rm -f "$D/bcb.new"
  return 1
}
bcb_restore() {  # the bytes bcb_wipe found -> 0 when they read back
  [ -f "$D/bcb.old" ] || return 1
  dd if="$D/bcb.old" of="$MISC" bs=2048 count=1 conv=notrunc 2>/dev/null
  sync
  dd if="$MISC" bs=2048 count=1 2>/dev/null | cmp -s - "$D/bcb.old" && { rm -f "$D/bcb.old"; return 0; }
  say "escape: the old BCB does not read back"
  return 1
}
completed() {  # 0 = the start completed while this script asked its questions: asked last before anything is written
  [ "$(getprop sys.boot_completed)" = 1 ] || return 1
  say "escape: slot $cur completed its start after all"
}
# One half: /data is mounted by now, and what is written to it here the kernel would write over. So the note says that the starts are used up, and 'early' of the
# next one goes back (lumen_ota_hal.sh, area_undo).
half_tostock() {
  completed && return 0
  if ! area_note || [ "$NS" != first ] || ! area_say first $AREA_TRIES; then say "escape: the note of the installation cannot be written"; return 1; fi
  say "escape: the first start after the installation never completed: the next one goes back to the system of the maker"
  restart lumen-ota-stuck
  area_hard 60
  return 0
}
tostock() {  # -> 0 when the restart into the stock system is requested (or not needed), 1 when the way back is not proven
  if [ "$(getprop ro.lumen.tostock)" = 0 ]; then say "escape: the way back to stock is turned off (ro.lumen.tostock=0)"; return 1; fi
  if [ "$(getprop sys.lumen.half.state)" = first ]; then half_tostock; return; fi
  if ! stock_fallback; then say "escape: no way back to stock: $TS_WHY"; return 1; fi
  is_marked "$curn"
  case $? in
    1) ;;
    0) say "escape: slot $cur is marked successful: not a first start"; return 1 ;;
    *) say "escape: cannot read whether slot $cur is marked (boot HAL)"; return 1 ;;
  esac
  completed && return 0
  if ! bcb_wipe lumen-firstboot; then say "escape: the wipe request could not be written"; return 1; fi
  rm -f "$D/bcb.old"
  if set_active "$othern"; then
    say "escape: first start of $cur never completed: slot $other active, wipe request set"
  else
    say "escape: setActiveBootSlot($othern) failed: the wipe request stays; the bootloader's tries end on slot $other"
  fi
  setprop sys.powerctl reboot,recovery
  return 0
}
# Google services in a folder on the data partition (lumen_gapps_addon.sh, "In a folder"). Their count is there only in a start with them that is not complete, and only on a model that has such a folder.
# This start gets one more without them before anything else is tried: the mark holds for this half and this build, and the page of Google services tells the user.
gapps_off() {  # -> 0 when they are off and the restart is requested
  gs=$R/data/lumen/gapps_state; gn=
  [ -e "$gs/count" ] || return 1
  read -r gn _ 2>/dev/null < "$gs/count"
  if ! put "$gs/off" "${gn:-1} ${cur:-one} $(getprop ro.lumen.build_id)" || ! rm -f "$gs/count"; then say "escape: $gs cannot be written"; return 1; fi
  sync
  say "escape: this start of $cur never completed, and it was one with Google services: once more without them"
  restart lumen-ota-stuck
}
last_step() {  # last= of ota_gate.conf, read alone: another line that is broken does not take the way out away
  completed && return
  gapps_off && return
  case "$(sed -n 's/^last=//p' "$CONF" 2>/dev/null)" in
    fastbootd)
      say "escape: this start of $cur never completed: rebooting into fastbootd"
      setprop sys.powerctl reboot,fastboot
      return ;;
    restart) ;;
    *) say "escape: $CONF names no last step: slot $cur stays as it is"; return ;;
  esac
  if ! load_conf; then say "escape: gate conf: $CONF_WHY: slot $cur stays as it is"; return; fi
  is_marked "$curn"
  case $? in
    1) ;;
    0) say "escape: slot $cur completed a start before (marked successful): it stays as it is"; return ;;
    *) say "escape: cannot read whether slot $cur is marked (boot HAL): it stays as it is"; return ;;
  esac
  n=; s=
  read -r n s 2>/dev/null < "$D/restarts"
  case "$n" in [1-9]) ;; *) n=0 ;; esac
  [ "$s" = "$cur" ] || n=0
  if [ "$n" -ge $RESTARTS_MAX ]; then
    say "escape: slot $cur restarted $n times and never completed a start: no more restarts, the bootloader's tries decide"
    return
  fi
  completed && return
  n=$((n + 1))
  if ! put "$D/restarts" "$n $cur"; then say "escape: $D/restarts cannot be written: no restart"; return; fi
  sync
  say "escape: this start of $cur never completed: restart $n of $RESTARTS_MAX (lumen-ota-stuck)"
  restart lumen-ota-stuck
}
