#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of vendors/xgimi/image/lumen_carry.sh against vendors/xgimi/image/test/lumen_carry_test.sh: each
# edit below would carry a wrong, torn or foreign copy, replace a database Lumen OS has already, leave the copy or the
# XGIMI system changed, or write settings that were not asked for. The test must turn red on each, and pass
# unmutated.   sh vendors/xgimi/image/test/lumen_carry_mutate.sh
set -u
G=$(cd "$(dirname "$0")/../../../.." && pwd)
SRC=$G/vendors/xgimi/image/lumen_carry.sh
TEST=$G/vendors/xgimi/image/test/lumen_carry_test.sh
W=$(mktemp -d "${TMPDIR:-/tmp}/lcarrymut.XXXXXX")
trap 'rm -rf "$W"' EXIT
PASS=0
FAIL=0
if ! sh "$TEST" "$SRC" >"$W/out" 2>&1; then echo "FAIL unmutated test is red"; tail -20 "$W/out"; exit 1; fi
# name old new: the one place of OLD in the script becomes NEW (the whole file as one awk record, index, no patterns;
# OLD may span lines)
mut() {
  name=$1
  # LCM_ONLY="a b": only these mutants (a quick re-check)
  if [ -n "${LCM_ONLY:-}" ]; then case " $LCM_ONLY " in *" $name "*) ;; *) return ;; esac; fi
  n=$(OLD=$2 awk 'BEGIN { RS = "\001"; o = ENVIRON["OLD"] } { s = $0; while ((i = index(s, o)) > 0) { c++; s = substr(s, i + length(o)) } } END { print c + 0 }' "$SRC")
  if [ "$n" != 1 ]; then FAIL=$((FAIL + 1)); echo "FAIL $name (found $n times)"; return; fi
  OLD=$2 NEW=$3 awk 'BEGIN { RS = "\001"; ORS = ""; o = ENVIRON["OLD"]; r = ENVIRON["NEW"] }
    { i = index($0, o); print substr($0, 1, i - 1) r substr($0, i + length(o)) }' "$SRC" >"$W/m.sh"
  if cmp -s "$SRC" "$W/m.sh"; then FAIL=$((FAIL + 1)); echo "FAIL $name (edit not applied)"; return; fi
  if sh "$TEST" "$W/m.sh" >"$W/out" 2>&1; then FAIL=$((FAIL + 1)); echo "FAIL $name (test still green)"
  else PASS=$((PASS + 1)); echo "ok   $name"; fi
}
# the statistics choice (choice)
mut choice_wrong_block 'CHOICE_BLOCK=768' 'CHOICE_BLOCK=769'
mut choice_any_magic 'CHOICE_MAGIC=LUMEN-CHOICE-V1' 'CHOICE_MAGIC=LUMEN-CHOICE-V'
mut choice_always_on '"$CHOICE_MAGIC
stats=0") echo 0 ;;' '"$CHOICE_MAGIC
stats=0") echo 1 ;;'
mut choice_misc_in_live '[ "$(prop ro.gsid.image_running)" != 1 ] && [ -e "$MISC" ]' '[ -e "$MISC" ]'
mut choice_not_cleared '[ -z "$v" ] || dd if=/dev/zero of="$MISC"' '[ -z "$v" ] || true dd if=/dev/zero of="$MISC"'
mut choice_file_kept '    rm -f "$f"
  fi
  [ -n "$v" ]' '  fi
  [ -n "$v" ]'
mut choice_file_wins '    [ -n "$v" ] || v=$w' '    v=${w:-$v}'
mut choice_no_prop '  setprop persist.lumen.choice.stats "$v"' '  :'
mut choice_clears_any '    [ -z "$v" ] || dd' '    dd'
mut wrong_db 'DB=xgimidisp.db' 'DB=xgimipq.db'
mut no_wal 'FILES="$DB $DB-wal"' 'FILES="$DB"'
mut shm_too 'FILES="$DB $DB-wal"' 'FILES="$DB $DB-wal $DB-shm"'
mut any_setting '  for s in $SETTINGS; do [ "$s" = "$1" ] && return 0; done' '  return 0'
mut no_cap '[ ${#1} -le 8 ] && [ "$1" -le "$CAP" ]' 'true'
mut no_magic '[ "$(head -c 15 "$1" 2>/dev/null)" = "SQLite format 3" ]' 'true'
mut save_any_model '*) result none no_model; return 0 ;;' '*) ;;'
mut save_no_vendor_ok "''|*[!A-Za-z0-9._:/+-]*) result none no_vendor_build" "*[!A-Za-z0-9._:/+-]*) result none no_vendor_build"
mut no_stable_check 'if [ "$a" = "$b" ] && [ "$b" = "$c" ]; then ok=1; break; fi' 'ok=1; break'
mut stable_before_only '[ "$a" = "$b" ] && [ "$b" = "$c" ]' '[ "$a" = "$a" ]'
mut busy_keeps_temp '[ -n "$ok" ] || { rm -rf "$NEW"; result none busy' '[ -n "$ok" ] || { result none busy'
mut no_replace 'rm -rf "$SNAP"
  mv "$NEW" "$SNAP"' 'mv "$NEW" "$SNAP"'
mut folder_open 'mkdir -p "$NEW" && chmod 700 "$NEW"' 'mkdir -p "$NEW" && chmod 755 "$NEW"'
mut no_model_line '    echo "model=$m"' '    :'
mut no_set_lines '        echo "set=$s $(printf' '        : "set=$s $(printf'
mut null_kept '[ -n "$v" ] && [ "$v" != null ] || continue' '[ -n "$v" ] || continue'
mut load_any_format '[ "$(conf format)" = "$FORMAT" ] || { loaded skipped format; return 0; }' ':'
mut load_any_model '[ "$(conf model)" = "$(model)" ] || { loaded skipped other_model; return 0; }' ':'
mut load_any_vendor '[ -n "$(conf vendor)" ] && [ "$(conf vendor)" = "$(vendor_build)" ] || { loaded skipped other_vendor_build; return 0; }' ':'
mut replace_own '[ -e "$DATA/$f" ] && { loaded kept own_database; return 0; }' ':'
mut own_db_only 'for f in $FILES; do
    [ -e "$DATA/$f" ] && { loaded kept own_database' 'for f in $DB; do
    [ -e "$DATA/$f" ] && { loaded kept own_database'
mut ignore_in_use 'in_use && { loaded skipped in_use; return 0; }' ':'
mut in_use_db_only 'case "$t" in "$DATA/$DB"|"$DATA/$DB"-*) return 0 ;; esac' 'case "$t" in "$DATA/$DB") return 0 ;; esac'
mut no_sha 'size_ok "$n" && [ "$(fsize "$SNAP/$f")" = "$n" ] && [ "$(sha "$SNAP/$f")" = "$s" ]' 'size_ok "$n" && [ "$(fsize "$SNAP/$f")" = "$n" ]'
mut no_size 'size_ok "$n" && [ "$(fsize "$SNAP/$f")" = "$n" ] && [ "$(sha "$SNAP/$f")" = "$s" ]' '[ "$(sha "$SNAP/$f")" = "$s" ]'
mut any_file 'case " $FILES " in *" $f "*) ;; *) loaded skipped unknown_file; return 0 ;; esac' ':'
mut no_db_needed 'grep -q "^file=$DB " "$SNAP/carry.conf" || { loaded skipped no_database; return 0; }' ':'
mut load_no_magic 'sqlite_file "$SNAP/$DB" || { loaded skipped not_sqlite; return 0; }' ':'
mut no_chown '&& chown root:system "$t" && chmod 600 "$t"' '&& chmod 600 "$t"'
mut mode_644 'chmod 600 "$t"' 'chmod 644 "$t"'
mut clobber 'if ! ln "$t" "$DATA/$f" 2>/dev/null; then' 'if ! ln -f "$t" "$DATA/$f" 2>/dev/null; then'
mut first_keeps_wal '      for p in $placed; do rm -f "$DATA/$p"; done
      loaded skipped vendor_first' '      loaded skipped vendor_first'
mut temp_left '    rm -f "$t"
    placed="$placed $f"' '    placed="$placed $f"'
mut no_restorecon 'for p in $placed; do have restorecon && restorecon "$DATA/$p" 2>/dev/null; done' ':'
mut no_pending "grep '^set=' \"\$SNAP/carry.conf\" >\"\$STATE/settings.pending\"" ": >\"\$STATE/settings.pending\""
mut copy_kept '  rm -rf "$SNAP"
  result "$1" "$2"' '  result "$1" "$2"'
mut no_prop 'have setprop && setprop sys.lumen.carry "$1" 2>/dev/null' ':'
mut no_first_again 'setprop sys.lumen.carry none 2>/dev/null; first; result none no_copy' 'setprop sys.lumen.carry none 2>/dev/null; result none no_copy'
mut no_first_prop '  [ -n "$l" ] && have setprop && setprop sys.lumen.carry_first "$l" 2>/dev/null' ':'
mut first_on_import_only '  have setprop && setprop sys.lumen.carry "$1" 2>/dev/null
  first' '  have setprop && setprop sys.lumen.carry "$1" 2>/dev/null'
mut overwrite_set '[ -z "$cur" ] || [ "$cur" = null ] || continue' ':'
mut pending_kept '  rm -f "$p"
  result applied "$n"' '  result applied "$n"'
mut bad_b64_ok "case \"\$b\" in ''|*[!A-Za-z0-9+/=]*) continue ;; esac" ':'
echo "lumen_carry mutants: $PASS killed, $FAIL survived or not applied"
[ "$FAIL" = 0 ]
