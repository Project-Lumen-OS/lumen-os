#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS boot gate of every projector that keeps two systems (image path /system/etc/lumen/lumen_ota.sh, 0755
# root:root; run only by /system/etc/init/lumen_ota.rc, the replaced /system/etc/init/update_verifier.rc
# (lumen_update_verifier.rc), lumen_areas.rc and lumen_escape.sh, as root, u:r:su:s0). It takes an update back that does
# not start, and it is the way out of a start that never completes. What differs between the models is data:
# ota_gate.conf below.
#
# Beside it lie the parts that only some of these words need: lumen_ota_hal.sh (ota_gate.conf and the boot HAL),
# lumen_ota_escape.sh and lumen_ota_finish.sh. 'count' and 'verifier', for which init waits, read none of them.
#
#   lumen_ota.sh count     exec at post-fs-data: file reads and writes only, zero boot HAL calls, no conf. Counts
#                          the boot attempts of an update slot and publishes only 'pending' there, never a rollback
#   lumen_ota.sh decide    background (started by sys.lumen.ota=pending, and by sys.lumen.ota.request=probe): reads
#                          the boot HAL under a 2 s timeout per call with strict parsing and publishes
#                          sys.lumen.ota.hal; on an update slot (once per boot) it confirms a marked slot or rolls
#                          back after more than max_attempts attempts. An unknown answer never causes a reboot
#   lumen_ota.sh verifier  'exec_start update_verifier' at zygote-start: skipped while pending or rollback
#   lumen_ota.sh watch     background while pending, on a projector with one half from init on: zygote or system_server
#                          started start_count_max times, or no boot_completed within deadline s -> roll back
#   lumen_ota.sh health    background at boot_completed + health_delay s: report a marked slot; mark a healthy
#                          unmarked slot (read back); roll back an unhealthy unmarked one
#   lumen_ota.sh mark      background on request (updater "Keep this version"): the health gate at once
#   lumen_ota.sh info      background at boot: read-only slot facts for the updater app; deletes the package
#                          parse cache that count set aside
#   lumen_ota.sh finish    background on request (sys.lumen.ota.request=finish, the updater's last install step):
#                          copies the image's last copy (ro.lumen.ota.last_copy, the vendor's read-write
#                          xgimiconfig) from the running half into the other one and checks it (lumen_ota_finish.sh)
#   lumen_ota.sh escape    from lumen_escape.sh only: this start never completes. The first start of a Lumen OS that
#                          was installed from a DSU try goes back to the stock system in the other slot on wiped data
#                          (lumen_ota_escape.sh). Without a proven way back: the last step of the model, last= of
#                          ota_gate.conf. No user way back: that is the XGIMI recovery USB stick
#   lumen_ota.sh next      background on request (sys.lumen.ota.request=next), in Lumen OS Live (a DSU try) only: the
#                          updater's "Restart and reinstall with VERSION" leaves its request for the stock system in
#                          /metadata/lumen_live_next (see "A DSU try" below)
#
#   lumen_ota.sh early     exec at init, only on a projector with one half (lumen_areas.rc): its boot loader counts nothing
#                          and knows of no other system. Counts the starts of a new version in misc, before /data and
#                          before anything of Android runs, and after AREA_TRIES of them puts the table of the version
#                          before back (lumen_ota_hal.sh, "One half"). The first start after an installation counts as well, and
#                          what was there before it is the system of the maker
#   lumen_ota.sh settled   background at boot_completed of such a first start: from now on nothing takes this system back
#
# 'count' blocks init at post-fs-data while the vendor's PWM watchdog reboots the projector when early boot is late. So
# it never calls the boot HAL (its paths and property names are fixed here: a broken conf cannot stop it) and every HAL
# read is done by 'decide' in the background. Two routes to the boot HAL: hal=bootctl is the HIDL boot@1.2 one of the HB,
# reached through the pinned 32-bit AOSP bootctl. hal=aidl is IBootControl through 'service call', with bootctl as the
# fallback.
#
# A projector with one half (hal=areas) has no slots and no boot HAL. Its two systems lie in two areas, _a in super and
# _b on another partition, 'early' says in sys.lumen.half which of them runs, and everything here reads it as the slot.
#
# What counts as "an update slot": libsnapshot's boot indicator /metadata/ota/snapshot-boot exists and names the
# OTHER slot (the slot that started the update). On every other boot this script changes nothing:
# 'verifier' runs the real /system/bin/update_verifier exactly like the stock rc, 'decide' is not started (a
# normal boot makes zero boot HAL calls) and the other modes only publish properties.
#
# Image data: /system/etc/lumen/ota_gate.conf (the word OTA_GATE of the family names the file), read strictly by every
# mode except count and verifier: key=value lines, '#' comments, each key once, nothing else:
#   hal=bootctl|aidl|areas  health=<1 to 8 init service names that must run>  lamp=<one of them: the lamp/fans service>
#   ns=ro.lumen  max_attempts=1..9  deadline=60..840  health_delay=0..600  start_count_max=2..20
#   last=fastbootd|restart  the last step of a start that never completes and has no proven way back to stock:
#     fastbootd  reboot into fastbootd, on every slot. Only for a model whose fastbootd a computer can reach
#     restart    restart, at most RESTARTS_MAX times in a row, so that the bootloader takes its tries of this slot and
#                then starts the other one. Only on a slot that never completed a start (not marked successful)
# (lamp is optional; ns must be ro.lumen, the namespace count and verifier use without the conf.)
#
# Properties read: ro.boot.slot_suffix, ro.lumen.ota.gate (kill switch), ro.lumen.build_id,
# ro.lumen.ota.test_fail (rollback drill), ro.lumen.restart_word (the word with which the reason of a restart has to begin
# on this boot loader, empty on most), sys.boot_completed, sys.system_server.start_count, init.svc_debug_pid.zygote,
# init.svc.<health>.
# Properties published (read by org.lumen.updater and org.lumen.projector):
#   sys.lumen.slot                    current slot suffix (_a/_b)
#   sys.lumen.ota                     none | pending | marked | merging | unhealthy | rollback | rolledback
#   sys.lumen.ota.attempt             boot attempt of the pending slot
#   sys.lumen.ota.why                 why 'unhealthy', or why a rollback is not possible (else empty)
#   sys.lumen.ota.hal                 probing, then ok or bad:<why> ('decide'; empty = not read this boot)
#   sys.lumen.ota.marked              1 / 0: the running slot is marked successful (empty = unknown)
#   sys.lumen.ota.merge               none | snapshotted | merging | cancelled | other (empty = unknown)
#   sys.lumen.ota.active              active slot suffix as the boot HAL reads it (empty = unknown)
#   sys.lumen.vbmeta_other.flags      AVB header flags of vbmeta_<other> (decimal), or 'none' / 'bad'
#   sys.lumen.vbmeta_cur.flags        the same for the running slot
# State files (root only) in /metadata/lumen_ota, on a projector with one half, whose system has no /metadata, in
# /data/misc/lumen_ota: attempts ("<n> <slot>"), rolledback ("<date> <slot> <reason>",
# slot = the update slot we left), no_rollback ("<slot> <reason>": this update slot can no longer be rolled back;
# lumen_escape.sh then stops waiting for the gate), restarts ("<n> <slot>": restarts of last=restart in a row,
# lumen_escape.sh removes it when a start completes), log.txt (moves to log.old at 64 KiB). Each state file is
# written whole: a temp file in the same folder, then one rename (put), so a power cut leaves the old or the new one.
# Kill switch: ro.lumen.ota.gate=0 -> behave exactly like stock (update_verifier runs on every boot).
# NEVER writes any partition: only slot metadata through the boot HAL and its own files under
# /metadata/lumen_ota (plus the package parse cache below, in /data/system). Three exceptions. With hal=areas the slot
# metadata are the table of super that starts and one sector of misc (lumen_ota_hal.sh, "One half"). The way back to stock of
# 'escape' writes the recovery wipe request into misc bytes 0..2047 (the BCB, the block Android's factory reset writes)
# and reads it back; its kill switch: ro.lumen.tostock=0. 'finish' writes the OTHER
# half's copy of the partitions ro.lumen.ota.last_copy names, with the running half's own bytes.

R=${LUMEN_OTA_ROOT:-}  # empty on the projector, a folder of the test in :ota-image
D=$R/metadata/lumen_ota
CONF=$R/system/etc/lumen/ota_gate.conf
LOG_MAX=65536
ODSIGN_MAX=330  # seconds that the watch of one half gives odsign before its own limit begins
TAG=lumen_ota

say() { log -t "$TAG" "$*"; echo "$(date +%m%d-%H%M%S) $*" 2>/dev/null >> "$D/log.txt"; }

cur=$(getprop ro.boot.slot_suffix)
if [ -z "$cur" ]; then
  cur=$(getprop sys.lumen.half)   # one half: set by 'early', empty on every other projector
  [ -z "$cur" ] || D=$R/data/misc/lumen_ota
fi
case "$cur" in
  _a) curn=0; other=_b; othern=1 ;;
  _b) curn=1; other=_a; othern=0 ;;
  *)  curn=; other=; othern= ;;
esac

ota_slot() {  # 0 = this boot runs an update target slot (marked or not)
  [ -n "$curn" ] || return 1
  [ -z "$(getprop sys.lumen.half)" ] || { [ "$(getprop sys.lumen.half.state)" = try ]; return; }
  src=; read -r src _ 2>/dev/null < "$R/metadata/ota/snapshot-boot"
  [ -n "$src" ] && [ "$src" != "$cur" ]
}

gate_off() { [ "$(getprop ro.lumen.ota.gate)" = "0" ]; }

firstword() { fw=; read -r fw _ 2>/dev/null < "$1"; echo "$fw"; }

restart() { rw=$(getprop ro.lumen.restart_word); setprop sys.powerctl "reboot,${rw:+$rw,}$1"; }  # reason

setwhy() { setprop sys.lumen.ota.why "$(printf '%.90s' "$1")"; }

put() {  # file text -> 0 when written: a temp file in the same folder (one per process), then one rename over the old
  put_t=$1.$$.tmp   # a name of its own: the callers use t, n and the like
  printf '%s\n' "$2" 2>/dev/null > "$put_t" && mv -f "$put_t" "$1" 2>/dev/null && return 0
  rm -f "$put_t" 2>/dev/null; return 1
}

# lumen-compat(3.0): the state folder of the first gate of the Z9X, lumen_ota_v1 (z9x_ota in images before the rename).
# After a failed update the older image in the other slot reads attempts and rolledback there and tells its updater that
# the update was taken back. So on an update slot 'count' begins with what that image left, each change goes into its
# folder too, and the first start that is no update slot removes the folder: no older image is left then.
OLD=
for f in z9x_ota lumen_ota_v1; do   # lumen-compat(3.0)
  [ -z "$OLD" ] && [ -d "$R/metadata/$f" ] && OLD=$R/metadata/$f
done
same_state() {  # from to: the three state files of one folder, or their absence, in the other one
  for f in attempts rolledback no_rollback; do
    if [ -f "$1/$f" ]; then cp -p "$1/$f" "$2/$f" 2>/dev/null; else rm -f "$2/$f" 2>/dev/null; fi
  done
}
mirror() { [ -z "$OLD" ] || same_state "$D" "$OLD"; }

# ---- gate actions
confirmed() {  # who: the update slot is marked successful, no rollback any more
  rm -f "$D/attempts"
  put "$D/no_rollback" "$cur marked successful"
  mirror
  merge_state
  case "$MS" in snapshotted|merging) st=merging ;; *) st=marked ;; esac
  setprop sys.lumen.ota "$st"
  setprop sys.lumen.ota.why ""
  say "slot $cur is marked successful ($1); merge status ${MS:-unknown}: $st"
}

unhealthy() {  # why: report only, never reboot
  setprop sys.lumen.ota unhealthy
  setwhy "$1"
  say "UNHEALTHY (slot $cur, no reboot): $1"
}

rollback() {  # reason -> 0: the other slot is active and the reboot is requested; 1: not possible
  say "ROLLBACK ($1): slot $cur -> $other"
  nr=
  if [ -z "$other" ]; then nr="no slot suffix"
  else
    is_marked "$curn"
    case $? in
      0) nr="slot $cur is already marked successful" ;;
      2) nr="cannot read whether slot $cur is marked (boot HAL)" ;;
    esac
    if [ -z "$nr" ]; then
      merge_state
      case "$MS" in
        merging) nr="the snapshot merge has started" ;;
        # cancelled in fastbootd ('fastboot snapshot-update cancel', typed by hand): a later write of this slot's
        # system lands on storage the old slot shares with it under Virtual A/B, so no way back
        cancelled) nr="the update was cancelled (system written again)" ;;
        ''|other) [ "$HK" = bootctl ] && nr="the snapshot merge status is unknown (boot HAL)" ;;
      esac
    fi
    if [ -z "$nr" ]; then
      is_bootable "$othern"
      case $? in
        1) nr="slot $other is not bootable" ;;
        2) [ "$HK" = bootctl ] && nr="cannot read whether slot $other is bootable (boot HAL)" ;;
      esac
    fi
    [ -n "$nr" ] || set_active "$othern" || nr="setActiveBootSlot($othern) failed"
  fi
  if [ -n "$nr" ]; then
    put "$D/no_rollback" "$cur $nr"
    mirror
    setwhy "no rollback: $nr"
    say "rollback NOT possible: $nr (lumen_escape and the bootloader's tries take over)"
    return 1
  fi
  put "$D/rolledback" "$(date +%Y%m%d-%H%M%S) $cur $1"
  mirror
  setprop sys.lumen.ota rollback
  restart lumen-ota-rollback
  return 0
}

avb_flags() {  # partition -> decimal flags, 'none' (no AVB0 magic) or 'bad'  (reads 128 bytes)
  dev=$R/dev/block/by-name/$1
  [ -e "$dev" ] || { echo none; return; }
  magic=$(timeout 2 dd if="$dev" bs=4 count=1 2>/dev/null)
  [ "$magic" = AVB0 ] || { echo none; return; }
  # flags: big-endian u32 at offset 120 of the AVB vbmeta header (bit 2 = verification disabled)
  set -- $(timeout 2 dd if="$dev" bs=1 skip=120 count=4 2>/dev/null | od -A n -t u1)
  [ $# -eq 4 ] || { echo bad; return; }
  echo $(( ($1 << 24) + ($2 << 16) + ($3 << 8) + $4 ))
}

health_ok() {  # prints the failed check, returns 1 on failure (services from ota_gate.conf health=)
  sc=$(getprop sys.system_server.start_count)
  case "$sc" in
    '') ;;
    *[!0-9]*|?????*) echo "system_server restarted ($sc)"; return 1 ;;
    *) [ "$sc" -le 1 ] || { echo "system_server restarted ($sc)"; return 1; } ;;
  esac
  for s in $HEALTH; do
    [ "$(getprop "init.svc.$s")" = running ] && continue
    if [ "$s" = "$LAMP" ]; then echo "$s (lamp/fans) not running"; else echo "$s not running"; fi
    return 1
  done
  # soft checks: logged only
  [ -n "$(pidof org.lumen.projector)" ] || say "soft: org.lumen.projector not running"
  [ "$(getprop sys.lumen.blobs)" = ok ] || say "soft: sys.lumen.blobs=$(getprop sys.lumen.blobs)"
  return 0
}

if [ "$1" = escape ]; then
  # a DSU try runs on top of the stock slots: its next boot is stock anyway
  [ "$(getprop ro.gsid.image_running)" = 1 ] && exit 0
  mkdir -p "$D" 2>/dev/null
  . "$R/system/etc/lumen/lumen_ota_hal.sh"
  . "$R/system/etc/lumen/lumen_ota_escape.sh"
  tostock || last_step
  exit 0
fi

# A DSU try (Lumen OS started by gsid on top of the stock system, ro.gsid.image_running=1): the A/B slots, misc and
# /metadata are the stock system's, and the next boot is stock anyway (one-shot try). The gate never acts there: no
# state file, no boot HAL call, no rollback; update_verifier runs exactly as the stock rc runs it.
# One request is its own there: 'next' (sys.lumen.ota.request=next, the updater's "Restart and reinstall with
# VERSION"): Lumen OS Live cannot write itself while it runs, so it leaves the version it wants
# (sys.lumen.ota.next_version, one of ours) and the models of this image (ro.lumen.models) in /metadata/lumen_live_next
# (0600, written whole: a temp file, then one rename), the one store the stock system reads too. After the restart the
# Lumen OS Live app there (its NextReceiver, lumen_installer.sh next) reads, removes and judges it.
# Answer: sys.lumen.ota.next = ok or bad:<why>. Outside a DSU try it is refused (bad:not_live): nothing is written.
NEXT_FILE=$R/metadata/lumen_live_next
next_bad() { setprop sys.lumen.ota.next "bad:$1"; log -t "$TAG" "next: refused: $1"; exit 0; }
live_next() {
  v=$(getprop sys.lumen.ota.next_version)
  # a Lumen OS version (Engine.VERSION of that app: 1.0.10, 1.0.10-beta3), nothing a shell or a reader could misread
  case "$v" in ''|*[!0-9a-z.-]*) next_bad "version '$(printf '%.40s' "$v")'" ;; esac
  printf '%s\n' "$v" | grep -qxE '[0-9]+\.[0-9]+\.[0-9]+(-[0-9a-z]+)*' || next_bad "version '$(printf '%.40s' "$v")'"
  [ ${#v} -le 40 ] || next_bad "version too long"
  m=$(getprop ro.lumen.models | tr ' ' ',')      # an image of several models has spaces there, the app splits at commas
  case "$m" in ''|*[!A-Z0-9,]*) next_bad "models '$(printf '%.40s' "$m")'" ;; esac
  [ -d "$R/metadata" ] || next_bad "no /metadata"
  t=$NEXT_FILE.$$.tmp
  if printf 'version=%s\nmodels=%s\n' "$v" "$m" 2>/dev/null > "$t" && chmod 600 "$t" 2>/dev/null && mv -f "$t" "$NEXT_FILE" 2>/dev/null
  then
    sync
    setprop sys.lumen.ota.next ok
    log -t "$TAG" "next: Lumen OS Live asks for $v (models $m) after the restart"
  else
    rm -f "$t" 2>/dev/null
    next_bad write
  fi
}
if [ "$(getprop ro.gsid.image_running)" = 1 ]; then
  case "$1" in
    verifier) shift; exec "$R/system/bin/update_verifier" "$@" ;;
    count) setprop sys.lumen.ota none; log -t "$TAG" "DSU try: the OTA gate is off for this boot" ;;
    next) live_next ;;
  esac
  exit 0
fi
[ "$1" = next ] && next_bad not_live

case "$1" in
early)
  gate_off && exit 0
  . "$R/system/etc/lumen/lumen_ota_hal.sh"
  areas_early
  ;;
settled)
  [ "$(getprop sys.lumen.half.state)" = first ] || exit 0
  . "$R/system/etc/lumen/lumen_ota_hal.sh"
  area_settled
  ;;
finish)
  . "$R/system/etc/lumen/lumen_ota_finish.sh"
  finish
  ;;
verifier)
  # Stock behaviour unless 'count' found an update slot. No HAL call and no conf here (this blocks init
  # before zygote-start). Skipping keeps the slot unmarked before boot_completed, so a broken update can
  # still roll back; with userdata checkpointing update_verifier would not mark it anyway (vold does).
  if ! gate_off; then
    case "$(getprop sys.lumen.ota)" in
      pending|rollback) say "update_verifier: not run on update slot $cur ($(getprop sys.lumen.ota))"; exit 0 ;;
    esac
  fi
  shift
  exec "$R/system/bin/update_verifier" "$@"
  ;;
count)
  # blocks init at post-fs-data: a few getprop/setprop calls and file reads, no boot HAL, no conf
  mkdir -p "$D" 2>/dev/null
  rm -f "$D"/*.tmp 2>/dev/null   # temp files of a state write that a power cut stopped (put)
  if [ -f "$D/log.txt" ] && [ $(( $(wc -c < "$D/log.txt" 2>/dev/null) + 0 )) -gt $LOG_MAX ]; then
    mv -f "$D/log.txt" "$D/log.old" 2>/dev/null
  fi
  setprop sys.lumen.slot "$cur"
  # PackageManager parse cache, once per Lumen build (before system_server starts). The image keeps one
  # fixed mtime for every file and the fingerprint stays the base one, so after an update the cached parse
  # results would still look current. Init waits for this exec and the PWM watchdog punishes a late early boot,
  # so the cache is only renamed here (one rename); 'info' deletes it in the background. Should the rename fail,
  # a delete of at most 2 s. The build is recorded only once package_cache is gone, else the next boot tries again.
  bid=$(getprop ro.lumen.build_id)
  if [ -n "$bid" ] && [ -d "$R/data/system" ]; then
    old=; read -r old 2>/dev/null < "$R/data/system/lumen_pkgcache.build_id"
    if [ "$old" != "$bid" ]; then
      pc=$R/data/system/package_cache   # an unfinished delete: pc.lumen_old exists, the rename moves pc into it
      if [ ! -e "$pc" ] || mv "$pc" "$pc.lumen_old" 2>/dev/null || { timeout 2 rm -rf "$pc" 2>/dev/null; [ ! -e "$pc" ]; }; then
        put "$R/data/system/lumen_pkgcache.build_id" "$bid"
        say "package parse cache set aside for build $bid"
      else
        say "package parse cache of an older build neither renamed nor deleted within 2 s: tried again next boot"
      fi
    fi
  fi
  if gate_off; then setprop sys.lumen.ota none; exit 0; fi
  if ota_slot; then
    [ -z "$OLD" ] || same_state "$OLD" "$D"
    n=; s=
    read -r n s 2>/dev/null < "$D/attempts"
    case "$n" in 0|[1-9]|[1-9][0-9]|[1-9][0-9][0-9]|[1-9][0-9][0-9][0-9]) ;; *) n=0 ;; esac
    [ "$s" = "$cur" ] || n=0
    n=$((n + 1))
    if put "$D/attempts" "$n $cur"; then say "update slot $cur boot attempt $n"
    else say "update slot $cur boot attempt $n, but $D/attempts cannot be written"; fi
    mirror
    setprop sys.lumen.ota.attempt "$n"
    # pending is the conservative value (StrGate keeps the projector awake, Preflight blocks installs);
    # the rc trigger on it starts lumen_ota_decide and lumen_ota_watch once this exec has returned
    setprop sys.lumen.ota pending
  else
    tgt=; how=
    if [ -f "$D/rolledback" ]; then read -r rd tgt how 2>/dev/null < "$D/rolledback"; how="$how ($rd)"
    elif [ -f "$D/attempts" ]; then read -r rn tgt 2>/dev/null < "$D/attempts"; how="bootloader fallback after $rn attempt(s)"
    fi
    if [ "$(getprop sys.lumen.half.state)" = back ]; then
      # 'early' of the version that did not start has put this one back, maybe before that one had ever seen $D
      [ -n "$tgt" ] || { tgt=$other; how="it did not complete its start"; }
    fi
    if [ -n "$tgt" ] && [ -n "$cur" ] && [ "$tgt" != "$cur" ]; then
      # the update slot is not the one running: we (or the bootloader's retry counter) went back
      setprop sys.lumen.ota rolledback
      say "booted $cur after a failed update of $tgt: $how"
    else
      if [ -f "$D/rolledback" ] || [ -f "$D/attempts" ]; then
        say "slot $cur is no longer an update slot (state of ${tgt:-an unknown slot} cleared): nothing was rolled back"
      fi
      setprop sys.lumen.ota none
    fi
    rm -f "$D/rolledback" "$D/attempts" "$D/no_rollback"
    [ -z "$OLD" ] || rm -rf "$R/metadata/z9x_ota" "$R/metadata/lumen_ota_v1" 2>/dev/null   # lumen-compat(3.0)
  fi
  exit 0
  ;;
decide)
  . "$R/system/etc/lumen/lumen_ota_hal.sh"
  # first run of this boot (sys.* props start empty): the only one that acts; a later run (probe request)
  # only reads the HAL again and publishes what it read
  first=; [ -z "$(getprop sys.lumen.ota.hal)" ] && first=1
  setprop sys.lumen.ota.hal probing
  if gate_off; then setprop sys.lumen.ota.hal "bad:gate off"; exit 0; fi
  if ! load_conf; then
    setprop sys.lumen.ota.hal "bad:conf"
    say "$CONF: $CONF_WHY"
    if [ -n "$first" ] && [ "$(getprop sys.lumen.ota)" = pending ] && ota_slot; then
      put "$D/no_rollback" "$cur gate conf missing or invalid"
      mirror
      setwhy "no rollback: gate conf missing or invalid"
      say "rollback NOT possible on $cur: gate conf missing or invalid (lumen_escape and the bootloader's tries take over)"
    fi
    exit 0
  fi
  probe
  [ -n "$first" ] || exit 0
  [ "$(getprop sys.lumen.ota)" = pending ] && ota_slot || exit 0
  if [ "$M_CUR" = 0 ]; then
    # marked already (e.g. a restart during the merge): never a rollback, whatever the attempt count says;
    # count's attempt was provisional
    confirmed "seen at boot, e.g. a restart during the merge"
    setprop sys.lumen.ota.attempt ""
    exit 0
  fi
  n=$(getprop sys.lumen.ota.attempt)
  case "$n" in [1-9]|[1-9][0-9]|[1-9][0-9][0-9]|[1-9][0-9][0-9][0-9]|[1-9][0-9][0-9][0-9][0-9]) ;; *) n=1 ;; esac
  if [ "$n" = 1 ] && [ "$(firstword "$D/no_rollback")" = "$cur" ]; then
    # first attempt of this update, so the record is from an earlier one: it must not take this update's
    # rollback away
    say "no_rollback of an earlier update of $cur removed ($(cut -d' ' -f2- "$D/no_rollback"))"
    rm -f "$D/no_rollback"
    mirror
  fi
  if [ $M_CUR = 2 ]; then say "update slot $cur boot attempt $n/$MAX_ATTEMPTS (marked state unknown)"
  else say "update slot $cur boot attempt $n/$MAX_ATTEMPTS"; fi
  if [ -f "$D/rolledback" ]; then
    rd=; rs=; rr=
    read -r rd rs rr 2>/dev/null < "$D/rolledback"
    if [ "$rs" = "$cur" ]; then
      say "the rollback requested at $rd ($rr) did not take effect: still on $cur"
      put "$D/no_rollback" "$cur rollback to $other did not take effect"
    fi
    rm -f "$D/rolledback"
    mirror
  fi
  rb=
  if [ "$(getprop ro.lumen.ota.test_fail)" = 1 ]; then rb="test_fail (rollback drill)"
  elif [ "$n" -gt "$MAX_ATTEMPTS" ]; then rb="boot attempts"; fi
  if [ -n "$rb" ]; then
    if [ "$(firstword "$D/no_rollback")" = "$cur" ]; then
      say "$rb: slot $cur cannot be rolled back ($(cut -d' ' -f2- "$D/no_rollback")); lumen_escape and the bootloader's tries decide"
    else
      rollback "$rb" && exit 0
    fi
  fi
  exit 0
  ;;
watch)
  . "$R/system/etc/lumen/lumen_ota_hal.sh"
  if ! load_conf; then say "watch: $CONF: $CONF_WHY (nothing watched)"; exit 0; fi
  unjudged() {  # 0 = a new version that nothing has judged yet. On one half the watch begins at init, before 'count' says pending
    case "$(getprop sys.lumen.ota)" in pending) ;; '') [ "$(getprop sys.lumen.half.state)" = try ] ;; *) return 1 ;; esac
  }
  back() { rollback "$1" || return 1; [ "$HK" != areas ] || area_hard 60; exit 0; }
  t=0; od=0; sct=; zp=; zn=0
  while [ $t -lt $DEADLINE ]; do
    [ "$(getprop sys.boot_completed)" = 1 ] && exit 0
    unjudged || exit 0
    # a crash loop: init restarts zygote and system_server while boot never completes. This comes before
    # lumen_escape's 8 starts, which waits for the gate while it can still act. system_server counts its starts by
    # itself, so one that dies before its code runs (a broken services.jar) is never in that number. Zygote ends with
    # every system_server, and init gives each new one another pid
    z=$(getprop init.svc_debug_pid.zygote)
    [ -z "$z" ] || [ "$z" = "$zp" ] || { zp=$z; zn=$((zn + 1)); }
    if [ -z "$sct" ]; then
      sc=$(getprop sys.system_server.start_count)
      case "$sc" in
        ''|*[!0-9]*) ;;
        *) if [ ${#sc} -gt 4 ] || [ "$sc" -ge "$START_MAX" ]; then sct="system_server restarted ($sc starts)"; fi ;;
      esac
      [ -n "$sct" ] || [ "$zn" -lt "$START_MAX" ] || sct="zygote restarted ($zn starts)"
      [ -z "$sct" ] || back "$sct"
    fi
    sleep 10
    # one half: the watch begins at init, and init waits for odsign, which compiles for minutes after a change of the boot classes. That is no hang, so
    # the limit begins behind it, or after $ODSIGN_MAX seconds
    if [ "$HK" = areas ] && [ $od -lt $ODSIGN_MAX ] && [ "$(getprop odsign.verification.done)" != 1 ]; then od=$((od + 10)); else t=$((t + 10)); fi
  done
  [ "$(getprop sys.boot_completed)" = 1 ] && exit 0
  unjudged || exit 0
  back "no boot_completed within ${DEADLINE}s"
  # one half: no bootloader counts tries there, so a restart would only cut off a start that may still complete
  [ "$HK" != areas ] || { say "$cur goes on without a way back (lumen_escape decides)"; exit 0; }
  # stuck and no way back: restart, so the bootloader's tries (and lumen_escape) see a failed start
  say "slot $cur did not complete boot within ${DEADLINE}s: restarting (lumen-ota-stuck)"
  restart lumen-ota-stuck
  ;;
health|mark)
  [ "$(getprop sys.lumen.ota)" = pending ] || exit 0
  ota_slot || exit 0
  . "$R/system/etc/lumen/lumen_ota_hal.sh"
  if ! load_conf; then
    say "$1: $CONF: $CONF_WHY"
    unhealthy "gate conf missing or invalid: not checked, not marked"
    exit 0
  fi
  # with userdata checkpointing vold marks the slot at boot_completed: then it is usually marked already
  is_marked "$curn"; m=$?
  [ $m = 0 ] && confirmed "by vold at boot_completed"
  [ "$1" = health ] && sleep $HEALTH_DELAY
  if [ $m != 0 ]; then
    is_marked "$curn"; m=$?
    [ $m = 0 ] && confirmed "by vold after boot_completed"
  fi
  hw=$(health_ok); hok=$?
  if [ $m = 0 ]; then
    # marked: the merge runs or ran, a rollback is impossible. Report only, never reboot.
    if [ $hok = 0 ]; then say "health checks passed on $cur"; else unhealthy "$hw"; fi
    exit 0
  fi
  if [ $hok = 0 ]; then
    mark_ok; mk=$?
    if [ $mk = 0 ]; then
      rm -f "$D/attempts"
      put "$D/no_rollback" "$cur marked successful"
      mirror
      setprop sys.lumen.ota marked
      setprop sys.lumen.ota.why ""
      say "slot $cur marked successful by the health gate; update_engine merges in the background"
    elif [ $mk = 2 ]; then
      # not proven marked: attempts stays and no no_rollback is written, so the next boot counts on and a slot that
      # stays unmarked still rolls back after max_attempts (rollback refuses a slot that reads back as marked)
      unhealthy "healthy, but markBootSuccessful failed (no read-back) (boot HAL)"
    else
      unhealthy "healthy, but markBootSuccessful failed (boot HAL)"
    fi
    exit 0
  fi
  rollback "health: $hw" && exit 0
  unhealthy "$hw"
  ;;
info)
  setprop sys.lumen.slot "$cur"
  if [ -n "$other" ]; then
    setprop sys.lumen.vbmeta_other.flags "$(avb_flags "vbmeta$other")"
    setprop sys.lumen.vbmeta_cur.flags "$(avb_flags "vbmeta$cur")"
  fi
  # the parse cache count set aside (init does not wait for this service)
  if [ -e "$R/data/system/package_cache.lumen_old" ]; then
    rm -rf "$R/data/system/package_cache.lumen_old" 2>/dev/null
    say "old package parse cache deleted"
  fi
  ;;
*)
  echo "usage: lumen_ota.sh verifier|early|settled|count|decide|watch|health|mark|info|finish|next|escape" >&2
  exit 2
  ;;
esac
exit 0
