#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The boot HAL of a projector with two system halves, and what stands in for it on one with a single half, for lumen_ota.sh and lumen_ota_escape.sh
# (/system/etc/lumen/lumen_ota_hal.sh, never started by itself): the settings of the model out of ota_gate.conf, the three routes, and one interface for them.
# It needs R, CONF, cur, curn, say() and restart() of lumen_ota.sh. Nothing here reboots or decides: an answer that is not understood is "unknown" for the caller.

HAL=android.hardware.boot.IBootControl/default
HAL_TIMEOUT=2          # s per boot HAL / bootctl call
BOOTCTL=$R/system/bin/bootctl
NL='
'

suffix() { case "$1" in 0) echo _a ;; 1) echo _b ;; esac; }

# ---- ota_gate.conf, strict: any doubt is 'invalid' (CONF_WHY says why), never a guess
num_in() {  # value min max -> 0 when a plain decimal (no sign, no leading zero, at most 4 digits) in range
  case "$1" in ''|*[!0-9]*|0?*|?????*) return 1 ;; esac
  [ "$1" -ge "$2" ] && [ "$1" -le "$3" ]
}
name_ok() { case "$1" in ''|*[!a-z0-9_.-]*) return 1 ;; esac; [ ${#1} -le 40 ]; }
load_conf() {  # -> HK HEALTH LAMP MAX_ATTEMPTS DEADLINE HEALTH_DELAY START_MAX; 1 = missing or invalid
  HK=; HEALTH=; LAMP=; NSV=; MAX_ATTEMPTS=; DEADLINE=; HEALTH_DELAY=; START_MAX=; LAST=; CONF_WHY=; seen=' '; ln=0
  [ -f "$CONF" ] || { CONF_WHY="missing"; return 1; }
  while IFS= read -r line || [ -n "$line" ]; do
    ln=$((ln + 1))
    case "$line" in ''|'#'*) continue ;; *=*) ;; *) CONF_WHY="line $ln: no key=value"; return 1 ;; esac
    k=${line%%=*}; v=${line#*=}
    case "$seen" in *" $k "*) CONF_WHY="line $ln: $k given twice"; return 1 ;; esac
    seen="$seen$k "
    case "$k" in
      hal) case "$v" in bootctl|aidl|areas) HK=$v ;; esac ;;
      health)
        set -f; set -- $v; set +f
        [ $# -ge 1 ] && [ $# -le 8 ] && [ "$*" = "$v" ] || { CONF_WHY="line $ln: health: 1 to 8 names, one space apart"; return 1; }
        for w in "$@"; do name_ok "$w" || { CONF_WHY="line $ln: health: bad name"; return 1; }; done
        HEALTH=$v ;;
      lamp) name_ok "$v" && LAMP=$v ;;
      ns) [ "$v" = ro.lumen ] && NSV=$v ;;
      max_attempts) num_in "$v" 1 9 && MAX_ATTEMPTS=$v ;;
      deadline) num_in "$v" 60 840 && DEADLINE=$v ;;  # below the 900 s limit of lumen_escape.sh
      health_delay) num_in "$v" 0 600 && HEALTH_DELAY=$v ;;
      start_count_max) num_in "$v" 2 20 && START_MAX=$v ;;
      last) case "$v" in fastbootd|restart) LAST=$v ;; esac ;;
      *) CONF_WHY="line $ln: unknown key"; return 1 ;;
    esac
    case "$k" in
      hal) v2=$HK ;; health) v2=$HEALTH ;; lamp) v2=$LAMP ;; ns) v2=$NSV ;; max_attempts) v2=$MAX_ATTEMPTS ;;
      deadline) v2=$DEADLINE ;; health_delay) v2=$HEALTH_DELAY ;; last) v2=$LAST ;; *) v2=$START_MAX ;;
    esac
    [ -n "$v2" ] || { CONF_WHY="line $ln: $k: bad value"; return 1; }
  done < "$CONF"
  for k in hal health ns max_attempts deadline health_delay start_count_max last; do
    case "$seen" in *" $k "*) ;; *) CONF_WHY="$k missing"; return 1 ;; esac
  done
  if [ -n "$LAMP" ]; then
    case " $HEALTH " in *" $LAMP "*) ;; *) CONF_WHY="lamp is not in health"; return 1 ;; esac
  fi
  return 0
}

# ---- boot HAL, hal=aidl (AIDL android.hardware.boot.IBootControl/default through
# 'service call', transaction = method order in the AIDL: 1 getActiveBootSlot, 2 getCurrentSlot,
# 4 getSnapshotMergeStatus, 6 isSlotBootable(i32), 7 isSlotMarkedSuccessful(i32), 8 markBootSuccessful,
# 9 setActiveBootSlot(i32)). A good reply is exactly one line (measured on a Z9X):
#   Result: Parcel(<tab>00000000 00000001   '........')    status EX_NONE + one value
#   Result: Parcel(<tab>00000000    '....')                status EX_NONE, void
# Anything else is a failure: logged, and the caller treats the answer as unknown. bootctl is used only where
# a HAL call fails and /system/bin/bootctl exists.
hal() {  # code [i32 arg] -> HV = the value (one digit) or 'void'; 1 on a failed call
  hc="$*"
  if [ $# -gt 1 ]; then out=$(timeout $HAL_TIMEOUT service call $HAL "$1" i32 "$2" 2>&1)
  else out=$(timeout $HAL_TIMEOUT service call $HAL "$1" 2>&1); fi
  rc=$? HV=
  case "$out" in
    *"$NL"*) ;;
    "Result: Parcel("*"')")
      w=${out#"Result: Parcel("}; w=${w%")"}   # quoted: a bare '(' opens a pattern group in ksh
      set -f; set -- $w; set +f
      if [ "$rc" = 0 ] && [ "${1-}" = 00000000 ]; then
        case "$#:${2-}:${3-}" in
          "2:'....':") HV=void ;;
          3:0000000[0-9]:"'........'") HV=${2#0000000} ;;
        esac
      fi ;;
  esac
  [ -n "$HV" ] && return 0
  say "boot HAL call $hc failed (rc $rc): $(printf '%s\n' "$out" | tr '\t\n' '  ' | cut -c1-160)"
  return 1
}

slot_flag() {  # code bootctl-verb slot -> 0 yes, 1 no, 2 unknown
  if hal "$1" "$3"; then
    case "$HV" in 1) return 0 ;; 0) return 1 ;; esac
    say "boot HAL call $1 $3: '$HV' is not a boolean"; return 2
  fi
  [ -x "$BOOTCTL" ] || return 2
  bc_flag "$2" "$3"   # the strict bootctl reply shapes below
}

set_active_aidl() {  # slot -> 0 when accepted and the active slot does not read back as something else
  if hal 9 "$1" && [ "$HV" = void ]; then :
  elif hal 1 && [ "$HV" = "$1" ]; then
    # a reply of a shape not measured yet, but the switch happened: finish the rollback. Going on would
    # leave the old slot active behind this one, which vold then marks and update_engine merges.
    say "setActiveBootSlot($1): reply not understood, but the active slot reads $1"; return 0
  elif [ -x "$BOOTCTL" ] && timeout $HAL_TIMEOUT "$BOOTCTL" set-active-boot-slot "$1" >/dev/null 2>&1; then :
  else return 1; fi
  hal 1 || return 0      # accepted; no read-back available
  [ "$HV" = "$1" ] && return 0
  say "active slot reads $HV after setActiveBootSlot($1)"
  return 1
}

mark_ok_aidl() {  # markBootSuccessful -> 0 marked (read back), 1 not accepted, 2 accepted but not read back as marked
  if hal 8 && [ "$HV" = void ]; then :
  elif [ -x "$BOOTCTL" ] && timeout $HAL_TIMEOUT "$BOOTCTL" mark-boot-successful >/dev/null 2>&1; then :
  else return 1; fi
  mark_readback
}

# ---- boot HAL, hal=bootctl: the pinned AOSP bootctl, every call under 'timeout'. Strict replies (stdout and
# stderr together):
#   get-current-slot, get-active-boot-slot   exit 0 and exactly '0' or '1'
#   is-slot-bootable, is-slot-marked-successful N   exit 0 and exactly '1' = yes; exit 70 (EX_SOFTWARE) and exactly
#                                            '0' = no; an error is exit 70 with a message or with nothing: unknown
#   get-snapshot-merge-status                exit 0 and exactly one of none unknown snapshotted merging cancelled
#   mark-boot-successful, set-active-boot-slot N   exit 0 and nothing = accepted
# Anything else (another exit status, a timeout = 124, any text, an extra line) is "unknown": logged, never acted on.
bc() {  # verb [slot] -> BO = what bootctl printed, BRC = its exit status
  if [ -x "$BOOTCTL" ]; then BO=$(timeout $HAL_TIMEOUT "$BOOTCTL" "$@" 2>&1); BRC=$?
  else BO="no $BOOTCTL"; BRC=127; fi
}
bc_bad() { say "bootctl $* failed (rc $BRC): $(printf '%s\n' "$BO" | tr '\t\n' '  ' | cut -c1-160)"; }
bc_slot() {  # verb -> HV = 0 or 1; 1 = unknown
  bc "$1"; HV=
  [ "$BRC" = 0 ] && case "$BO" in 0|1) HV=$BO ;; esac
  [ -n "$HV" ] && return 0
  bc_bad "$1"; return 1
}
bc_flag() {  # verb slot -> 0 yes, 1 no, 2 unknown (bootctl.cpp handle_return: printf("%d") of the bool)
  bc "$1" "$2"
  case "$BRC:$BO" in
    0:1) return 0 ;;
    70:0) return 1 ;;
  esac
  bc_bad "$1" "$2"; return 2
}
bc_void() {  # verb [slot] -> 0 accepted
  bc "$@"
  [ "$BRC" = 0 ] && [ -z "$BO" ] && return 0
  bc_bad "$@"; return 1
}

set_active_bc() {  # slot -> 0 when accepted and the active slot does not read back as something else
  if bc_void set-active-boot-slot "$1"; then
    if bc_slot get-active-boot-slot; then
      [ "$HV" = "$1" ] && return 0
      say "active slot reads $HV after set-active-boot-slot $1"; return 1
    fi
    say "set-active-boot-slot $1 accepted, the active slot cannot be read back"; return 0
  fi
  if bc_slot get-active-boot-slot && [ "$HV" = "$1" ]; then
    # the switch happened although the reply is not the expected one: finish the rollback (see set_active_aidl)
    say "set-active-boot-slot $1: reply not understood, but the active slot reads $1"; return 0
  fi
  return 1
}

mark_ok_bc() {  # mark-boot-successful -> 0 marked (read back), 1 not accepted, 2 accepted but not read back as marked
  bc_void mark-boot-successful || return 1
  mark_readback
}

mark_readback() {  # after an accepted mark: 0 only when the slot reads back as marked (an exit 0 alone proves nothing)
  is_marked "$curn"
  case $? in
    0) return 0 ;;
    1) say "mark accepted, but slot $cur reads back as not marked" ;;
    *) say "mark accepted, but whether slot $cur is marked cannot be read back" ;;
  esac
  return 2
}

# ---- One half, hal=areas: no slots, no boot HAL, and a boot loader that knows of one system. The first stage maps the partition system as the first table
# of super says (slot 0: its first copy, and the second one if the first is damaged). So the two systems lie in two areas, _a in super itself and _b on
# another partition of the maker, and the table names one of them. The second table (slot 1) keeps the one that ran before.
#
# An update (apps/core/lumen-areas) writes the area that does not run, the running table into slot 1, the note, and the new table into slot 0 at last. The
# note is one sector of misc, at 56 KiB, and is written whole:
#   lumen-areas 1 <try|first|back|kept> <starts> <sha256 of the new table> <sha256 of the one before> end
#   try   the new version has not completed a start yet
#   first the same after the installation out of Lumen OS Live, which leaves its note too (SpareInstall.java). What was there before is the system of the maker, for which
#         these data are none. So the way back empties them, and only 'early' can do that: /data is not mounted yet
#   back  the one before was put back, and it has not told so yet
#   kept  nothing is open: the new version is a good one, or it is gone
# A digest is that of a whole copy, as many bytes as the geometry gives each table.
#
# What it cannot do: a new version that dies before init runs 'early' is never counted, so nothing puts the one before back. The updater asks the finished
# image for what makes that unlikely before it writes a table.
AREA_TRIES=3           # starts of a new version, the next one is no start any more
AREA_NOTE=112          # the sector of the note
AREA_SUPER=$R/dev/block/by-name/super
AREA_MISC=$R/dev/block/by-name/misc

area_u32() { od -A n -t u4 -j "$1" -N 4 "$AREA_SUPER" 2>/dev/null | tr -d ' \n'; }

area_geometry() {  # -> AT = blocks of 4 KiB for each table; 1 = no two tables here
  AT=$(area_u32 4136); ac=$(area_u32 4140)
  case "$AT" in ''|*[!0-9]*|????????*) return 1 ;; esac
  [ "$ac" = 2 ] && [ "$AT" -ge 4096 ] && [ $((AT % 4096)) = 0 ] || return 1
  AT=$((AT / 4096))
}

# the first block of a copy: slot (0 or 1), copy (0 the first one, 1 the second)
area_at() { echo $((3 + ($2 * 2 + $1) * AT)); }
area_sum() { dd if="$AREA_SUPER" bs=4096 skip="$(area_at "$1" "$2")" count="$AT" 2>/dev/null | sha256sum | cut -c1-64; }

area_place() {  # -> AP = _a or _b, where the table that starts has its system; 1 = no table
  AP=
  for ap in 0 1; do
    ao=$(($(area_at 0 $ap) * 4096))
    [ "$(area_u32 $ao)" = 1095520304 ] || continue   # 0PLA
    case "$(area_u32 $((ao + 120)))" in 1) AP=_a ;; 2) AP=_b ;; esac   # the devices it names: super alone, or another partition too
    [ -n "$AP" ] && return 0
  done
  return 1
}

area_note() {  # -> NS NN NEW OLD; 1 = there is none
  NS=; NN=; NEW=; OLD=
  set -f; set -- $(dd if="$AREA_MISC" bs=512 skip=$AREA_NOTE count=1 2>/dev/null | tr -d '\000'); set +f
  [ $# = 7 ] && [ "$1 $2 $7" = "lumen-areas 1 end" ] || return 1
  case "$3" in try|first|back|kept) ;; *) return 1 ;; esac
  case "$4" in ''|*[!0-9]*|???*) return 1 ;; esac
  case "$5$6" in *[!0-9a-f]*) return 1 ;; esac
  [ ${#5} = 64 ] && [ ${#6} = 64 ] && [ "$5" != "$6" ] || return 1
  NS=$3; NN=$4; NEW=$5; OLD=$6
}

area_say() {  # state starts -> 0 when the note reads back so
  printf '%-511s\n' "lumen-areas 1 $1 $2 $NEW $OLD end" | dd of="$AREA_MISC" bs=512 seek=$AREA_NOTE count=1 conv=notrunc,fsync 2>/dev/null
  as="$1 $2 $NEW $OLD"
  area_note && [ "$NS $NN $NEW $OLD" = "$as" ]
}

area_starts() {  # -> AS = new | old | empty: which of the two tables of the note a start reads
  AS=
  for ac in 0 1; do
    case "$(area_sum 0 $ac)" in "$NEW") AS=new; return ;; "$OLD") AS=old; return ;; esac
  done
}

area_copy() {  # from-slot from-copy to-copy sum -> 0 when that copy of slot 0 reads back with this sum
  dd if="$AREA_SUPER" of="$AREA_SUPER" bs=4096 skip="$(area_at "$1" "$2")" seek="$(area_at 0 "$3")" count="$AT" conv=notrunc,fsync 2>/dev/null
  blockdev --flushbufs "$AREA_SUPER" 2>/dev/null
  [ "$(area_sum 0 "$3")" = "$4" ]
}

# The table of the version before into slot 0, the second copy first: as long as the first one is whole nobody reads the second, and a power cut in the
# first one leaves a whole second one. 0 when a start reads it now.
area_back() {
  for af in 0 1; do [ "$(area_sum 1 $af)" = "$OLD" ] && break; af=; done
  [ -n "$af" ] || { say "the table of the version before is not there"; return 1; }
  area_copy 1 $af 1 "$OLD" || { say "the second copy of the table cannot be written"; return 1; }
  if area_copy 1 $af 0 "$OLD"; then
    area_say back 0 || say "the note about it cannot be written"
    return 0
  fi
  say "the first copy of the table cannot be written"
  area_starts; [ "$AS" = old ]
}

# Init that hangs in a step of its own does not hear the request for a restart. The table is right by then, so the start may end hard. An init that does restart
# ends this script long before. The kernel leaves no word for the boot loader then, and without one the Play 6 stays off until somebody presses its button. So
# the word stands here, at the begin of misc, unless a request for the recovery or the boot loader is there. The boot loader leaves other bytes in the place of a
# word that it has read, so the place is never empty, and the word ends with a zero byte.
area_hard() {  # seconds
  sleep "$1"
  case "$(dd if="$AREA_MISC" bs=32 count=1 2>/dev/null | tr -d '\000')" in
    boot-recovery*|boot-bootloader*) ;;
    *) printf 'boot-poweron\0' | dd of="$AREA_MISC" conv=notrunc,fsync 2>/dev/null ;;
  esac
  echo b 2>/dev/null > "$R/proc/sysrq-trigger"
}

# The way back of 'early'. After the installation the begin of the data goes before the table: cut off between the two, the new system starts with empty data and goes back at the next start.
area_undo() {
  if [ "$NS" = first ]; then
    if [ "$(getprop ro.lumen.tostock)" = 0 ]; then say "the way back to the system of the maker is turned off (ro.lumen.tostock=0)"; return 1; fi
    area_is_bootable none || { say "the table of the system of the maker is not there"; return 1; }
    dd if=/dev/zero of="$R/dev/block/by-name/userdata" bs=4096 count=1 conv=notrunc,fsync 2>/dev/null || { say "the data cannot be emptied"; return 1; }
  fi
  area_back
}

# The first start after the installation is complete. A note that stayed would count good starts, and the fourth one would go back, so it is written three times if it has to be.
area_settled() {
  for aw in 1 2 3; do
    area_note && [ "$NS" = first ] || return 0
    if area_say kept 0; then setprop sys.lumen.half.state ""; say "the first start after the installation is complete"; return 0; fi
    sleep 5
  done
  say "the note of the installation cannot be written"
}

# 'early': init waits for it, and nothing of Android runs yet. Without a note there is nothing to do but to say where the system lies.
areas_early() {
  area_geometry && area_place || return 0
  setprop sys.lumen.half "$AP"
  area_note || return 0
  area_starts
  ast=$NS
  case "$NS:$AS" in
    try:new|first:new)
      if [ "$NN" -ge $AREA_TRIES ]; then
        if area_undo; then
          say "$NN starts of the new version did not complete: the one before is back"
          sync
          restart lumen-ota-rollback
          area_hard 20
          return 0
        fi
        say "$NN starts of the new version did not complete, and there is no way back"
      else
        area_say $ast $((NN + 1)) || say "the start cannot be counted"
      fi
      setprop sys.lumen.half.state $ast ;;
    try:old) area_say kept 0 ;;   # the power went before the table was written
    back:old) setprop sys.lumen.half.state back; area_say kept 0 ;;
  esac
}

area_is_marked() {  # slot -> 0 yes, 1 no, 2 unknown
  [ "$1" = "$curn" ] || return 0
  [ "$(getprop sys.lumen.half.state)" != try ]
}
area_is_bootable() {
  [ "$1" = "$curn" ] && return 0
  area_geometry && area_note || return 1
  [ "$(area_sum 1 0)" = "$OLD" ] || [ "$(area_sum 1 1)" = "$OLD" ]
}
area_active() { area_geometry && area_place || return 1; case "$AP" in _a) HV=0 ;; *) HV=1 ;; esac; }
area_set_active() { [ "$1" != "$curn" ] && area_geometry && area_note && area_back; }
area_mark_ok() {
  area_geometry && area_note && [ "$NS" = try ] || return 1
  area_starts; [ "$AS" = new ] || return 1
  area_say kept 0 || return 2
  setprop sys.lumen.half.state ""
}

# ---- one interface for the three routes (HK from ota_gate.conf)
is_marked() {
  case "$HK" in
    bootctl) bc_flag is-slot-marked-successful "$1" ;;
    areas) area_is_marked "$1" ;;
    *) slot_flag 7 is-slot-marked-successful "$1" ;;
  esac
}
is_bootable() {
  case "$HK" in
    bootctl) bc_flag is-slot-bootable "$1" ;;
    areas) area_is_bootable "$1" ;;
    *) slot_flag 6 is-slot-bootable "$1" ;;
  esac
}
merge_state() {  # -> MS = none | snapshotted | merging | cancelled | other, or empty when unknown
  MS=
  if [ "$HK" = areas ]; then MS=none
  elif [ "$HK" = bootctl ]; then
    bc get-snapshot-merge-status
    if [ "$BRC" = 0 ]; then
      case "$BO" in none|snapshotted|merging|cancelled) MS=$BO ;; unknown) MS=other ;; esac
    fi
    [ -n "$MS" ] || bc_bad get-snapshot-merge-status
  elif hal 4; then
    case "$HV" in 0) MS=none ;; 2) MS=snapshotted ;; 3) MS=merging ;; 4) MS=cancelled ;; *) MS=other ;; esac
  elif [ -x "$BOOTCTL" ]; then
    case "$(timeout $HAL_TIMEOUT "$BOOTCTL" get-snapshot-merge-status 2>/dev/null)" in
      none) MS=none ;; snapshotted) MS=snapshotted ;; merging) MS=merging ;; cancelled) MS=cancelled ;;
      unknown) MS=other ;;
    esac
  fi
}
slot_read() {  # active|current -> HV = slot number; 1 = unknown
  if [ "$HK" = areas ]; then
    if [ "$1" = active ]; then area_active; else HV=$curn; fi
    return
  fi
  if [ "$HK" = bootctl ]; then
    if [ "$1" = active ]; then bc_slot get-active-boot-slot; else bc_slot get-current-slot; fi
    return
  fi
  if [ "$1" = active ]; then hal 1; else hal 2; fi || return 1
  case "$HV" in 0|1) return 0 ;; esac
  say "boot HAL: $1 slot '$HV' is not a slot"; HV=; return 1
}
set_active() { case "$HK" in bootctl) set_active_bc "$1" ;; areas) area_set_active "$1" ;; *) set_active_aidl "$1" ;; esac; }
mark_ok() { case "$HK" in bootctl) mark_ok_bc ;; areas) area_mark_ok ;; *) mark_ok_aidl ;; esac; }

yn() { case "$1" in 0) echo 1 ;; 1) echo 0 ;; *) echo '?' ;; esac; }

probe() {  # read every slot fact once -> M_CUR (0 yes, 1 no, 2 unknown) + the sys.lumen.ota.hal/.marked/.merge/.active props
  hw=; cs=; as=; b0=2; b1=2; m0=2; m1=2; MS=
  if [ -z "$curn" ]; then hw="no slot suffix"
  elif [ "$HK" = bootctl ] && [ ! -x "$BOOTCTL" ]; then hw="no bootctl"
  else
    slot_read current && cs=$HV
    slot_read active && as=$HV
    is_bootable 0; b0=$?; is_bootable 1; b1=$?
    is_marked 0; m0=$?; is_marked 1; m1=$?
    merge_state
    if [ -z "$cs" ]; then hw="current slot unknown"
    elif [ "$cs" != "$curn" ]; then hw="current slot $cs, slot suffix $cur"
    elif [ -z "$as" ]; then hw="active slot unknown"
    elif [ $b0 = 2 ] || [ $b1 = 2 ]; then hw="bootable unknown"
    elif [ $m0 = 2 ] || [ $m1 = 2 ]; then hw="marked unknown"
    elif [ -z "$MS" ]; then hw="merge status unknown"
    fi
  fi
  if [ "$curn" = 1 ]; then M_CUR=$m1; else M_CUR=$m0; fi
  case $M_CUR in 0) mp=1 ;; 1) mp=0 ;; *) mp= ;; esac
  setprop sys.lumen.ota.marked "$mp"
  setprop sys.lumen.ota.merge "$MS"
  setprop sys.lumen.ota.active "$(suffix "$as")"
  if [ -n "$hw" ]; then setprop sys.lumen.ota.hal "$(printf 'bad:%.80s' "$hw")"; else setprop sys.lumen.ota.hal ok; fi
  say "boot HAL ($HK): current ${cs:-?} active ${as:-?} bootable a=$(yn $b0) b=$(yn $b1) marked a=$(yn $m0) b=$(yn $m1) merge ${MS:-?}: ${hw:-ok}"
}
