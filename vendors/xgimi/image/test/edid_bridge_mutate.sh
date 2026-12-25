#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of the EDID bridge (vendors/xgimi/image/lumen_edid.sh) against its host test
# (vendors/xgimi/image/test/edid_bridge_test.sh): each edit below takes one of its checks away (the model gate, the
# gate of a bind, the room of the copies' tmpfs, the read-only binds, the cleanup after a failure, the newest request
# served before the exit, the bridge's own log). The test must turn red on each and pass unmutated. Edits are made on a
# copy; the tree is never changed.   sh vendors/xgimi/image/test/edid_bridge_mutate.sh
set -u
G=$(cd "$(dirname "$0")/../../../.." && pwd)
SRC=$G/vendors/xgimi/image/lumen_edid.sh
TEST=$G/vendors/xgimi/image/test/edid_bridge_test.sh
W=$(mktemp -d "${TMPDIR:-/tmp}/edidmut.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
PASS=0
FAIL=0
suite() { EDID_BRIDGE_SCRIPT=$1 sh "$TEST" > "$W/out" 2>&1; }
if ! suite "$SRC"; then echo "FAIL unmutated test is red"; tail -20 "$W/out"; exit 1; fi
# name old new: the one place of OLD in the script becomes NEW (the whole file as one awk record, index, no patterns;
# OLD may span lines)
mut() {
  name=$1
  # EBM_ONLY="a b": only these mutants (a quick re-check)
  if [ -n "${EBM_ONLY:-}" ]; then case " $EBM_ONLY " in *" $name "*) ;; *) return ;; esac; fi
  n=$(OLD=$2 awk 'BEGIN { RS = "\001"; o = ENVIRON["OLD"] } { s = $0; while ((i = index(s, o)) > 0) { c++; s = substr(s, i + length(o)) } } END { print c + 0 }' "$SRC")
  if [ "$n" != 1 ]; then FAIL=$((FAIL + 1)); echo "BROKEN $name (found $n times)"; return; fi
  OLD=$2 NEW=$3 awk 'BEGIN { RS = "\001"; ORS = ""; o = ENVIRON["OLD"]; r = ENVIRON["NEW"] }
    { i = index($0, o); print substr($0, 1, i - 1) r substr($0, i + length(o)) }' "$SRC" > "$W/m.sh"
  if cmp -s "$SRC" "$W/m.sh"; then FAIL=$((FAIL + 1)); echo "BROKEN $name (edit not applied)"; return; fi
  if suite "$W/m.sh"; then FAIL=$((FAIL + 1)); echo "FAIL $name (test still green)"
  else PASS=$((PASS + 1)); echo "ok   $name"; fi
}
# who may ask, and what
mut model_gate '*" ${model:-none} "*) ;; *) refuse' '*) ;; x) refuse'
mut capability_gate '[ "$(getprop ro.lumen.cap.edid_bridge)" = yes ] || refuse' 'true || refuse'
mut req_len '[ "${#1}" -le 32 ]' 'true'
mut answered_served_again 'case "$(getprop sys.lumen.edid.done)" in "$req "*) exit 0 ;; esac' ':'
mut stock_while_bound '[ -s "$LIST" ] && { n=$(ls' 'false && { n=$(ls'
# the gate of a bind
mut name_gate 'edid_name "$name" || refuse "not an EDID file name: $name"' ':'
mut size_check '[ "$(wc -c < "$f")" -eq "$(wc -c < "$s")" ] || refuse "$name: not the stock size"' ':'
mut max_diff 'MAX_DIFF=5' 'MAX_DIFF=6'
mut base_block '[ "$2" -eq 0 ] || refuse "$name: a change in the base block"' ':'
mut max_files '[ "$n" -le "$MAX_FILES" ] || refuse "more than $MAX_FILES files"' ':'
# the copies' tmpfs and the binds
mut small_tmpfs 'size=4m,' 'size=64k,'
mut few_inodes 'nr_inodes=64' 'nr_inodes=16'
mut no_ro_remount 'mount -o remount,ro "$M" || fail "read-only remount of $M failed"' ':'
mut bind_rw 'mount -o bind,ro "$M/$name" "$t"' 'mount -o bind "$M/$name" "$t"'
mut fail_keeps_binds 'say "$1"
  unbind_all
  answer failed' 'say "$1"
  answer failed'
mut unbind_was '[ "$was" -eq 1 ] && answer "ok was"' ':'
# the newest request before the exit
mut no_next_request '[ "$next" != "$req" ] && valid "$next" || break' 'break'
# the bridge's own log
mut request_unlogged 'say "request (model $model)"' ':'
mut refusal_unlogged 'refuse() {
  say "$1"' 'refuse() {
  :'
mut stderr_unlogged 'exec 2>> "$LOG"' ':'
mut log_world_readable 'chmod 0640 "$LOG"' 'chmod 0644 "$LOG"'
mut log_uncut '[ "$(wc -c < "$LOG")" -gt "$LOG_MAX" ]' 'false'
# the Dolby Vision layer: only its files' Tmin lines, in range, read-only after a seal, the vendor's paths only
mut dv_tmin_gate 'dv_tmin_only "$DVM/$name" "$f" || refuse' 'true || refuse'
mut dv_other_line 'case "$a" in "Tmin = "[0-9].[0-9][0-9][0-9][0-9]) ;; *) r=1; break ;; esac' ':'
mut dv_tmin_lo 'DV_TMIN_LO=1' 'DV_TMIN_LO=0'
mut dv_tmin_hi 'DV_TMIN_HI=9999' 'DV_TMIN_HI=49'
mut dv_no_seal_ro 'mount -o remount,ro "$DVM" || dv_fail' ': || dv_fail'
mut dv_open_rw 'mount -o remount,rw "$DVM" || dv_fail "read-write remount of $DVM failed"
        answer' ':
        answer'
mut dv_bind_ro 'mount -o bind "$DVM/$name" "$t"' 'mount -o bind,ro "$DVM/$name" "$t"'
mut dv_stock_while_up 'if dv_up; then
        n=$(ls "$DV/stock"' 'if false; then
        n=$(ls "$DV/stock"'
mut dv_open_needs_stock '[ -s "$DV/files.txt" ] && [ -n "$(ls "$DV/stock" 2>/dev/null)" ] || refuse' 'true || refuse'
mut dv_path_gate 'case "$p" in /mnt/vendor/xgimiconfig/"$model"/HDR_BIN/dolby_user_0[1-9].txt) ;; *) continue ;; esac' ':'
mut dv_top_readable 'chmod 0640 "$DV/top/$name"' 'chmod 0644 "$DV/top/$name"'
echo "edid_bridge_mutate: $PASS killed, $FAIL not killed or broken"
[ "$FAIL" -eq 0 ]
