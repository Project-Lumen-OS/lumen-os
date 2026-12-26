#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The last copy of an update, `lumen_ota.sh finish` (/system/etc/lumen/lumen_ota_finish.sh, never started by itself).
# It needs R, cur, other and say() of lumen_ota.sh.
#
# update_engine copies every partition of ro.product.ab_ota_partitions and checks each copy
# against the checksum it read of the running half when the install began. The vendor keeps xgimiconfig mounted
# read-write and writes it on an input or picture change, so a switch during the multi-minute install failed it with
# code 20 (seen on an X50). An image that names it in ro.lumen.ota.last_copy keeps it out of that list; the
# updater installs without the slot switch (SWITCH_SLOT_ON_REBOOT=0), then asks for this copy while its full-screen
# notice holds the remote's input and picture keys (seconds), and lets update_engine switch only after 'ok'.
# Per partition, at most twice: sync (the vendor's pending writes reach the partition), flush the block caches,
# sha256 of the running half, dd into the other half, sync, flush, sha256 of the copy and of the running half again.
# All three equal = the copy is the running half as it was during the whole step. Anything else: once more, then
# 'bad:changed <name>' (the updater shows its error and leaves the slot alone).
# Answer: sys.lumen.ota.finish = copying, then ok or bad:<why>. Refuses: no slot suffix, an update slot still pending,
# no list, a name that is not a plain partition name or one FwSet never copies, a missing half, halves of other sizes.
FINISH_TRIES=2
FINISH_TIMEOUT=300      # s per read or write of one partition (150 MB on the X50: about 2 s)
# vendors/xgimi/modules/lumen-fwcopy FwSet.NEVER, POST_ONLY and DYNAMIC (LastCopyTest asks for each of them)
FINISH_NEVER=" vbmeta mmcblk0 mmcblk0boot0 mmcblk0boot1 uenv recovery init_boot vendor_boot xgimicri xgimisps \
xgimidatabase persist project_id tvcertificate tvcustomer factory calibration frp misc metadata userdata cache super \
rom_emmc_boot system system_ext product vendor odm vendor_dlkm odm_dlkm system_dlkm "

fin_bad() { setprop sys.lumen.ota.finish "bad:$(printf '%.80s' "$1")"; say "finish: refused or failed: $1"; exit 0; }

fin_size() {  # block device or (host test) file -> bytes, empty when unreadable
  z=$(blockdev --getsize64 "$1" 2>/dev/null) || z=
  case "$z" in ''|*[!0-9]*) [ -f "$1" ] && z=$(wc -c < "$1" | tr -d ' ') || z= ;; esac
  echo "$z"
}

fin_sha() { timeout $FINISH_TIMEOUT sha256sum "$1" 2>/dev/null | { read -r h _; echo "$h"; }; }

fin_flush() { for f in "$@"; do blockdev --flushbufs "$f" >/dev/null 2>&1; done; return 0; }

fin_one() {  # name -> 0 when the other half holds the running half's bytes, checked; FWHY on failure
  src=$R/dev/block/by-name/$1$cur; dst=$R/dev/block/by-name/$1$other
  [ -e "$src" ] && [ -e "$dst" ] || { FWHY="no $1 in both halves"; return 2; }
  zs=$(fin_size "$src"); zd=$(fin_size "$dst")
  [ -n "$zs" ] && [ "$zs" -gt 0 ] && [ "$zs" = "$zd" ] || { FWHY="$1 sizes $zs/$zd"; return 2; }
  t=0; fw=changed
  while [ $t -lt $FINISH_TRIES ]; do
    t=$((t + 1))
    sync; fin_flush "$src" "$dst"
    h1=$(fin_sha "$src")
    if [ ${#h1} = 64 ] && timeout $FINISH_TIMEOUT dd if="$src" of="$dst" bs=1048576 2>/dev/null; then
      sync; fin_flush "$dst" "$src"
      h2=$(fin_sha "$dst"); h3=$(fin_sha "$src")
      if [ "$h1" = "$h2" ] && [ "$h1" = "$h3" ]; then
        say "finish: $1$cur -> $1$other copied and checked, try $t, sha256 $h1"
        return 0
      fi
      fw=changed
      say "finish: $1 try $t: before $h1, copy $h2, after $h3 (the running half changed or the copy differs)"
    else
      fw=write
      say "finish: $1 try $t: read or write failed"
    fi
  done
  FWHY="$fw $1"
  return 1
}

finish() {
  setprop sys.lumen.ota.finish copying
  [ -n "$other" ] || fin_bad "no slot suffix"
  [ "$(getprop sys.lumen.ota)" = pending ] && fin_bad "pending"
  list=$(getprop ro.lumen.ota.last_copy)
  [ -n "$list" ] || fin_bad "no last copy"
  names=
  for n in $(echo "$list" | tr ',' ' '); do
    case "$n" in *[!a-z0-9_]*|*_a|*_b) fin_bad "name $n" ;; esac
    [ ${#n} -le 40 ] || fin_bad "name $n"
    case "$FINISH_NEVER" in *" $n "*) fin_bad "never $n" ;; esac
    names="$names $n"
  done
  [ -n "$names" ] || fin_bad "no last copy"
  for n in $names; do
    FWHY=
    fin_one "$n" || fin_bad "$FWHY"
  done
  setprop sys.lumen.ota.finish ok
  say "finish: last copy done ($list), $cur -> $other"
}
