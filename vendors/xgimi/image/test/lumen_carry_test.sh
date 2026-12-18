#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of vendors/xgimi/image/lumen_carry.sh (the picture settings of the XGIMI system in Lumen OS Live): save on
# a fake XGIMI system, load on a fake Lumen OS, apply of the Android settings, and every refusal. Stubs on PATH stand for
# getprop, settings, setprop, chown, restorecon and (where the host has none) sha256sum. Exit 0 only if all pass.
#   sh vendors/xgimi/image/test/lumen_carry_test.sh [SCRIPT]     (SCRIPT: a mutant, for lumen_carry_mutate.sh)
set -u
G=$(cd "$(dirname "$0")/../../../.." && pwd)
SCRIPT=${1:-$G/vendors/xgimi/image/lumen_carry.sh}
T=$(mktemp -d "${TMPDIR:-/tmp}/lcarry.XXXXXX")
case "$T" in *[!A-Za-z0-9._/-]*) echo "temp dir path has unusual characters: $T"; exit 1 ;; esac
trap 'rm -rf "$T"' EXIT
PASS=0
FAIL=0
ok() { PASS=$((PASS + 1)); }
bad() { FAIL=$((FAIL + 1)); echo "FAIL $*"; }
check() { if eval "$2"; then ok; else bad "$1: $2"; fi; }

# ---- stubs
B=$T/bin
mkdir -p "$B"
cat >"$B/getprop" <<'EOF'
#!/bin/sh
sed -n "s/^$1=//p" "$LCT_PROPS" 2>/dev/null | head -n 1
EOF
cat >"$B/setprop" <<'EOF'
#!/bin/sh
echo "$1=$2" >>"$LCT_SETPROP"
EOF
cat >"$B/settings" <<'EOF'
#!/bin/sh
# settings get|put NS KEY [VALUE]: one file per key under $LCT_SETTINGS
f=$LCT_SETTINGS/$2.$3
case "$1" in
  get) if [ -f "$f" ]; then cat "$f"; else echo null; fi ;;
  put) printf '%s' "$4" >"$f"; echo "$2 $3" >>"$LCT_SETTINGS.puts" ;;
esac
EOF
cat >"$B/chown" <<'EOF'
#!/bin/sh
echo "$*" >>"$LCT_CHOWN"
EOF
cat >"$B/restorecon" <<'EOF'
#!/bin/sh
echo "$*" >>"$LCT_RESTORECON"
EOF
if ! command -v sha256sum >/dev/null 2>&1; then
  printf '#!/bin/sh\nexec shasum -a 256 "$@"\n' >"$B/sha256sum"
fi
# never the host's sync: it flushes every disk of the host and waits minutes for writeback on a busy CI host
printf '#!/bin/sh\nexit 0\n' >"$B/sync"
chmod 755 "$B"/*
export PATH="$B:$PATH"

# a fake SQLite database: the 16-byte header and some content
mkdb() { { printf 'SQLite format 3\000'; printf '%s' "$2"; } >"$1"; }

# a fresh world: XGIMI system dirs (data, metadata) or Lumen OS dirs share the metadata folder
world() {
  rm -rf "$T/w"; mkdir -p "$T/w/stock" "$T/w/live" "$T/w/meta" "$T/w/proc" "$T/w/set" "$T/w/set_live"
  : >"$T/w/setprop"; : >"$T/w/chown"; : >"$T/w/restorecon"
  printf 'ro.boot.xgimi.modelname=G0111\nro.vendor.build.fingerprint=XGIMI/horse_popular/horse_popular:14/UP1A/1.3.38:user/release-keys\n' >"$T/w/props"
  export LCT_PROPS=$T/w/props LCT_SETPROP=$T/w/setprop LCT_CHOWN=$T/w/chown LCT_RESTORECON=$T/w/restorecon
  export LC_METADATA=$T/w/meta LC_PROC=$T/w/proc
}
stock() { export LC_DATA=$T/w/stock LCT_SETTINGS=$T/w/set; sh "$SCRIPT" "$@" >"$T/w/out" 2>&1; tail -n 1 "$T/w/out"; }
live() { export LC_DATA=$T/w/live LCT_SETTINGS=$T/w/set_live; sh "$SCRIPT" "$@" >"$T/w/out" 2>&1; tail -n 1 "$T/w/out"; }
same() { cmp -s "$1" "$2"; }
JSON='[{"id":101,"name":"Мой фильм \"ночь\" ; $HOME `x`"}]'

# ---- save
world
check save_no_database '[ "$(stock save)" = "result none no_database" ] && [ ! -e "$T/w/meta/lumen_carry" ]'

world
mkdb "$T/w/stock/xgimidisp.db" "picture rows"
mkdb "$T/w/stock/xgimidisp.db-wal" "wal frames"
printf 'x' >"$T/w/stock/xgimidisp.db-shm"
printf '%s' "$JSON" >"$T/w/set/system.customize_data_key"
r=$(stock save)
check save_saved 'case "$r" in "result saved "*) true ;; *) false ;; esac'
S=$T/w/meta/lumen_carry
check save_db_copied 'same "$S/xgimidisp.db" "$T/w/stock/xgimidisp.db"'
check save_wal_copied 'same "$S/xgimidisp.db-wal" "$T/w/stock/xgimidisp.db-wal"'
check save_no_shm '[ ! -e "$S/xgimidisp.db-shm" ]'
check save_no_temp '[ ! -e "$T/w/meta/.lumen_carry.new" ]'
check save_format 'grep -qx "format=1" "$S/carry.conf"'
check save_model 'grep -qx "model=G0111" "$S/carry.conf"'
check save_vendor 'grep -qx "vendor=XGIMI/horse_popular/horse_popular:14/UP1A/1.3.38:user/release-keys" "$S/carry.conf"'
DBSHA=$(sha256sum "$T/w/stock/xgimidisp.db" | awk '{print $1}')
DBSIZE=$(ls -ln "$T/w/stock/xgimidisp.db" | awk '{print $5}')
check save_file_line 'grep -qx "file=xgimidisp.db $DBSHA $DBSIZE" "$S/carry.conf"'
check save_wal_line 'grep -q "^file=xgimidisp.db-wal " "$S/carry.conf"'
B64=$(printf '%s' "$JSON" | base64 | tr -d '\n')
check save_setting_line 'grep -qx "set=system:customize_data_key $B64" "$S/carry.conf"'
check save_folder_private '[ "$(ls -ld "$S" | cut -c1-10)" = "drwx------" ]'
check save_stock_untouched '[ -f "$T/w/stock/xgimidisp.db-shm" ] && [ ! -s "$T/w/setprop" ] && [ ! -s "$T/w/chown" ] && [ ! -e "$T/w/set.puts" ]'

# a new copy replaces the whole old one
echo old >"$S/stale"
rm -f "$T/w/stock/xgimidisp.db-wal" "$T/w/set/system.customize_data_key"
r=$(stock save)
check save_replaces_whole '[ ! -e "$S/stale" ] && [ ! -e "$S/xgimidisp.db-wal" ] && ! grep -q "^file=xgimidisp.db-wal" "$S/carry.conf"'
check save_unset_setting_left_out '! grep -q "^set=" "$S/carry.conf"'

world
printf 'not a database at all' >"$T/w/stock/xgimidisp.db"
check save_not_sqlite '[ "$(stock save)" = "result none not_sqlite" ] && [ ! -e "$T/w/meta/lumen_carry" ]'

world
mkdb "$T/w/stock/xgimidisp.db" "x"
printf 'ro.vendor.build.fingerprint=a/b:14/c\n' >"$T/w/props"
check save_no_model '[ "$(stock save)" = "result none no_model" ] && [ ! -e "$T/w/meta/lumen_carry" ]'
printf 'ro.boot.xgimi.modelname=G0111\n' >"$T/w/props"
check save_no_vendor_build '[ "$(stock save)" = "result none no_vendor_build" ]'
printf 'ro.xgimi.modelname=G0130\nro.vendor.build.fingerprint=a/b:14/c\n' >"$T/w/props"
check save_old_model_prop 'case "$(stock save)" in "result saved "*) grep -qx "model=G0130" "$T/w/meta/lumen_carry/carry.conf" ;; *) false ;; esac'

world
mkdb "$T/w/stock/xgimidisp.db" "x"
dd if=/dev/zero bs=1048576 count=17 2>/dev/null >>"$T/w/stock/xgimidisp.db"
check save_too_big '[ "$(stock save)" = "result none too_big xgimidisp.db" ] && [ ! -e "$T/w/meta/lumen_carry" ]'

# a vendor writing while the copy is taken: every try sees another database (a cp that changes its source)
world
mkdb "$T/w/stock/xgimidisp.db" "x"
mkdir -p "$T/busy"
printf '#!/bin/sh\n/bin/cp "$@" && printf y >>"$1"\n' >"$T/busy/cp"
chmod 755 "$T/busy/cp"
r=$(PATH="$T/busy:$PATH" stock save)
check save_busy '[ "$r" = "result none busy" ] && [ ! -e "$T/w/meta/lumen_carry" ] && [ ! -e "$T/w/meta/.lumen_carry.new" ]'

# without the settings tool the database still goes
world
mkdb "$T/w/stock/xgimidisp.db" "x"
mkdir -p "$T/nos"
for c in sh sed awk head ls cp mv rm mkdir chmod cat printf tr sha256sum shasum sleep sync getprop readlink grep echo; do
  p=$(command -v "$c" 2>/dev/null) && [ -n "$p" ] && case "$p" in /*) ln -sf "$p" "$T/nos/$c" ;; esac
done
r=$(PATH="$T/nos" LC_DATA=$T/w/stock LCT_SETTINGS=$T/w/set "$T/nos/sh" "$SCRIPT" save 2>&1 | tail -n 1)
check save_without_settings_tool 'case "$r" in "result saved "*) ! grep -q "^set=" "$T/w/meta/lumen_carry/carry.conf" ;; *) false ;; esac'

# ---- load
world
check load_no_copy '[ "$(live load)" = "result none no_copy" ] && grep -qx "sys.lumen.carry=none" "$T/w/setprop"'
check load_no_first_yet '! grep -q "^sys.lumen.carry_first=" "$T/w/setprop"'

# the whole way: save on the XGIMI system, load on Lumen OS, apply at boot completed
world
mkdb "$T/w/stock/xgimidisp.db" "picture rows"
mkdb "$T/w/stock/xgimidisp.db-wal" "wal frames"
printf '%s' "$JSON" >"$T/w/set/system.customize_data_key"
stock save >/dev/null
r=$(live load)
check load_imported '[ "$r" = "result imported G0111" ]'
check load_db_placed 'same "$T/w/live/xgimidisp.db" "$T/w/stock/xgimidisp.db"'
check load_wal_placed 'same "$T/w/live/xgimidisp.db-wal" "$T/w/stock/xgimidisp.db-wal"'
check load_mode_0600 '[ "$(ls -l "$T/w/live/xgimidisp.db" | cut -c1-10)" = "-rw-------" ] && [ "$(ls -l "$T/w/live/xgimidisp.db-wal" | cut -c1-10)" = "-rw-------" ]'
check load_owner 'grep -q "^root:system .*/\.lumen_carry\.xgimidisp\.db$" "$T/w/chown" && grep -q "^root:system .*/\.lumen_carry\.xgimidisp\.db-wal$" "$T/w/chown"'
check load_restorecon 'grep -qx "$T/w/live/xgimidisp.db" "$T/w/restorecon" && grep -qx "$T/w/live/xgimidisp.db-wal" "$T/w/restorecon"'
check load_no_temp '! ls -a "$T/w/live" | grep -q "^\.lumen_carry"'
check load_copy_deleted '[ ! -e "$T/w/meta/lumen_carry" ]'
check load_prop 'grep -qx "sys.lumen.carry=imported" "$T/w/setprop"'
check load_state 'grep -qx "imported G0111" "$T/w/live/lumen_carry/last"'
check load_first_prop 'grep -qx "sys.lumen.carry_first=imported G0111" "$T/w/setprop"'
check load_pending 'grep -qx "set=system:customize_data_key $B64" "$T/w/live/lumen_carry/settings.pending"'
check load_stock_untouched 'same "$T/w/stock/xgimidisp.db" "$T/w/live/xgimidisp.db" && [ -f "$T/w/stock/xgimidisp.db-wal" ]'
r=$(live apply)
check apply_applied '[ "$r" = "result applied 1" ]'
check apply_value '[ "$(cat "$T/w/set_live/system.customize_data_key")" = "$JSON" ]'
check apply_once '[ ! -e "$T/w/live/lumen_carry/settings.pending" ] && [ "$(live apply)" = "result none no_settings" ]'
# every later start without a copy says the first start's result again (a report of any day shows it)
: >"$T/w/setprop"
r=$(live load)
check load_first_again '[ "$r" = "result none no_copy" ] && grep -qx "sys.lumen.carry=none" "$T/w/setprop" && grep -qx "sys.lumen.carry_first=imported G0111" "$T/w/setprop"'
# the next start of the same Lumen OS Live: its own database stays, a newer copy is dropped
mkdb "$T/w/stock/xgimidisp.db" "changed on the XGIMI system"
cp "$T/w/live/xgimidisp.db" "$T/w/live_before"
stock save >/dev/null
r=$(live load)
check load_kept_own '[ "$r" = "result kept own_database" ] && same "$T/w/live/xgimidisp.db" "$T/w/live_before" && [ ! -e "$T/w/meta/lumen_carry" ]'

# a value the user set in Lumen OS already stays
world
mkdb "$T/w/stock/xgimidisp.db" "x"
printf '%s' "$JSON" >"$T/w/set/system.customize_data_key"
stock save >/dev/null
live load >/dev/null
printf 'mine' >"$T/w/set_live/system.customize_data_key"
check apply_keeps_set_value '[ "$(live apply)" = "result applied 0" ] && [ "$(cat "$T/w/set_live/system.customize_data_key")" = mine ]'

# only the listed settings
world
mkdir -p "$T/w/live/lumen_carry"
printf 'set=global:adb_enabled %s\nset=system:customize_data_key %s\n' "$(printf 1 | base64)" "$(printf '[]' | base64)" >"$T/w/live/lumen_carry/settings.pending"
r=$(live apply)
check apply_only_listed '[ "$r" = "result applied 1" ] && [ ! -e "$T/w/set_live/global.adb_enabled" ] && [ "$(cat "$T/w/set_live/system.customize_data_key")" = "[]" ]'
rm -f "$T/w/set_live/system.customize_data_key"
printf 'set=system:customize_data_key not;base64\n' >"$T/w/live/lumen_carry/settings.pending"
check apply_bad_value '[ "$(live apply)" = "result applied 0" ] && [ ! -e "$T/w/set_live/system.customize_data_key" ]'
# a value outside the base64 letters is refused before any decoder sees it (a lenient one would decode "W10=;;" to [])
mkdir -p "$T/lenient"
printf '#!/bin/sh\nif [ "$1" = -d ]; then tr -d ";" | /usr/bin/base64 -d; else /usr/bin/base64 "$@"; fi\n' >"$T/lenient/base64"
chmod 755 "$T/lenient/base64"
printf 'set=system:customize_data_key W10=;;\n' >"$T/w/live/lumen_carry/settings.pending"
r=$(PATH="$T/lenient:$PATH" live apply)
check apply_strict_base64 '[ "$r" = "result applied 0" ] && [ ! -e "$T/w/set_live/system.customize_data_key" ]'

# refusals: nothing placed, the copy deleted
refuse() {  # name expected-result edit...
  n=$1; e=$2; shift 2
  world
  mkdb "$T/w/stock/xgimidisp.db" "picture rows"
  mkdb "$T/w/stock/xgimidisp.db-wal" "wal frames"
  stock save >/dev/null
  eval "$*"
  r=$(live load)
  check "load_$n" '[ "$r" = "$e" ] && [ ! -e "$T/w/live/xgimidisp.db" ] && [ ! -e "$T/w/live/xgimidisp.db-wal" ] && [ ! -e "$T/w/meta/lumen_carry" ] && ! ls -a "$T/w/live" | grep -q "^\.lumen_carry"'
}
refuse other_model "result skipped other_model" 'sed -i.b "s/^ro.boot.xgimi.modelname=.*/ro.boot.xgimi.modelname=G0100/" "$T/w/props"'
refuse other_vendor "result skipped other_vendor_build" 'sed -i.b "s/1.3.38/1.3.39/" "$T/w/props"'
refuse format "result skipped format" 'sed -i.b "s/^format=1/format=2/" "$T/w/meta/lumen_carry/carry.conf"'
refuse damaged "result skipped damaged" 'printf z >>"$T/w/meta/lumen_carry/xgimidisp.db"'
refuse damaged_same_size "result skipped damaged" 'printf "SQLite format 3\\000picture rowz" >"$T/w/meta/lumen_carry/xgimidisp.db"'
refuse wrong_size "result skipped damaged" 'sed -i.b "s/^\\(file=xgimidisp.db [0-9a-f]*\\) [0-9]*$/\\1 99/" "$T/w/meta/lumen_carry/carry.conf"'
refuse damaged_wal "result skipped damaged" 'printf z >>"$T/w/meta/lumen_carry/xgimidisp.db-wal"'
refuse missing_wal "result skipped damaged" 'rm "$T/w/meta/lumen_carry/xgimidisp.db-wal"'
refuse unknown_file "result skipped unknown_file" 'echo "file=../evil 0 1" >>"$T/w/meta/lumen_carry/carry.conf"'
refuse no_db_line "result skipped no_database" 'sed -i.b "/^file=xgimidisp.db /d" "$T/w/meta/lumen_carry/carry.conf"'
refuse not_sqlite "result skipped not_sqlite" 'printf "NOT A DB AT ALL." >"$T/w/meta/lumen_carry/xgimidisp.db"; s=$(sha256sum "$T/w/meta/lumen_carry/xgimidisp.db" | awk "{print \$1}"); sed -i.b "s/^file=xgimidisp.db [0-9a-f]* [0-9]*$/file=xgimidisp.db $s 16/" "$T/w/meta/lumen_carry/carry.conf"'
refuse in_use "result skipped in_use" 'mkdir -p "$T/w/proc/321/fd"; ln -s "$T/w/live/xgimidisp.db-shm" "$T/w/proc/321/fd/7"'
refuse vendor_first "result skipped vendor_first" 'mkdir -p "$T/vf"; printf "#!/bin/sh\ncase \"\$2\" in *-wal) exec /bin/ln \"\$@\" ;; esac\nexit 1\n" >"$T/vf/ln"; chmod 755 "$T/vf/ln"; export PATH="$T/vf:$PATH"'
PATH=$(echo "$PATH" | sed "s|$T/vf:||")
# the vendor creates its database between the check and the link: its file stays, ours goes, the log goes too
world
mkdb "$T/w/stock/xgimidisp.db" "picture rows"
mkdb "$T/w/stock/xgimidisp.db-wal" "wal frames"
stock save >/dev/null
mkdir -p "$T/race"
printf '#!/bin/sh\nfor a; do d=$a; done\ncase "$d" in *.db) printf vendor >"$d" ;; esac\nexec /bin/ln "$@"\n' >"$T/race/ln"
chmod 755 "$T/race/ln"
r=$(PATH="$T/race:$PATH" live load)
check load_never_replaces '[ "$r" = "result skipped vendor_first" ] && [ "$(cat "$T/w/live/xgimidisp.db")" = vendor ] && [ ! -e "$T/w/live/xgimidisp.db-wal" ] && ! ls -a "$T/w/live" | grep -q "^\.lumen_carry"'
# an own database (or only its log) of this system is kept
world
mkdb "$T/w/stock/xgimidisp.db" "x"
stock save >/dev/null
printf 'own log' >"$T/w/live/xgimidisp.db-wal"
check load_kept_own_log '[ "$(live load)" = "result kept own_database" ] && [ ! -e "$T/w/live/xgimidisp.db" ] && [ "$(cat "$T/w/live/xgimidisp.db-wal")" = "own log" ]'
# a database without a log: only the database
world
mkdb "$T/w/stock/xgimidisp.db" "x"
stock save >/dev/null
check load_db_only '[ "$(live load)" = "result imported G0111" ] && [ -f "$T/w/live/xgimidisp.db" ] && [ ! -e "$T/w/live/xgimidisp.db-wal" ] && [ ! -e "$T/w/live/lumen_carry/settings.pending" ]'
# an empty folder without carry.conf goes away and is no copy
world
mkdir -p "$T/w/meta/lumen_carry"
check load_empty_folder '[ "$(live load)" = "result none no_copy" ] && [ ! -e "$T/w/meta/lumen_carry" ]'

# ---- choice: the statistics choice for the system that starts now (lumen-privacy Choice)
# a misc of 64 KiB with a choice block at 48 KiB: the text, NUL padded to 64 bytes
misc() {  # value [garbage]
  dd if=/dev/zero of="$T/w/misc" bs=1024 count=64 2>/dev/null
  [ -z "$1" ] && return 0
  { printf 'LUMEN-CHOICE-V1\nstats=%s\n%s' "$1" "${2:-}"; dd if=/dev/zero bs=1 count=40 2>/dev/null; } | dd of="$T/w/misc" bs=1 seek=49152 count=64 conv=notrunc 2>/dev/null
  printf 'BCB' | dd of="$T/w/misc" bs=1 seek=0 conv=notrunc 2>/dev/null
  printf 'VAB' | dd of="$T/w/misc" bs=1 seek=32768 conv=notrunc 2>/dev/null
}
block() { dd if="$T/w/misc" bs=64 skip=768 count=1 2>/dev/null | od -An -v -c | tr -d ' \n'; }
zero_block() { [ "$(dd if="$T/w/misc" bs=64 skip=768 count=1 2>/dev/null | od -An -v -tx1 | tr -d ' \n')" = "$(printf '%0128d' 0)" ]; }
others_kept() { [ "$(dd if="$T/w/misc" bs=1 count=3 2>/dev/null)" = BCB ] && [ "$(dd if="$T/w/misc" bs=1 skip=32768 count=3 2>/dev/null)" = VAB ]; }
inst() { export LC_DATA=$T/w/live LC_MISC=$T/w/misc LCT_SETTINGS=$T/w/set_live; sh "$SCRIPT" choice >"$T/w/out" 2>&1; tail -n 1 "$T/w/out"; }
for v in 0 1; do
  world; misc "$v"
  check "choice_misc_$v" '[ "$(inst)" = "result chosen '$v'" ] && grep -qx "persist.lumen.choice.stats='$v'" "$T/w/setprop" && zero_block && others_kept'
  check "choice_misc_once_$v" '[ "$(inst)" = "result none" ] && [ "$(wc -l <"$T/w/setprop")" -eq 1 ]'
done
# the installed system: misc wins over a file Lumen OS Live left, and the file is removed
world; misc 0; printf 'LUMEN-CHOICE-V1\nstats=1\n' >"$T/w/meta/lumen_choice"
check choice_misc_wins '[ "$(inst)" = "result chosen 0" ] && [ ! -e "$T/w/meta/lumen_choice" ] && zero_block'
# no block in misc: the file
world; misc ""; printf 'LUMEN-CHOICE-V1\nstats=0\n' >"$T/w/meta/lumen_choice"
check choice_file_installed '[ "$(inst)" = "result chosen 0" ] && [ ! -e "$T/w/meta/lumen_choice" ] && grep -qx "persist.lumen.choice.stats=0" "$T/w/setprop"'
# Lumen OS Live: only the file of the XGIMI side, misc is never read nor written
for v in 0 1; do
  world; misc 1; printf 'ro.gsid.image_running=1\n' >>"$T/w/props"; printf 'LUMEN-CHOICE-V1\nstats=%s\n' "$v" >"$T/w/meta/lumen_choice"
  cp "$T/w/misc" "$T/w/misc0"
  check "choice_live_$v" '[ "$(inst)" = "result chosen '$v'" ] && [ ! -e "$T/w/meta/lumen_choice" ] && same "$T/w/misc" "$T/w/misc0" && grep -qx "persist.lumen.choice.stats='$v'" "$T/w/setprop"'
done
world; misc 1; printf 'ro.gsid.image_running=1\n' >>"$T/w/props"; cp "$T/w/misc" "$T/w/misc0"
check choice_live_no_file '[ "$(inst)" = "result none" ] && same "$T/w/misc" "$T/w/misc0" && [ ! -s "$T/w/setprop" ]'
# anything else is no choice: a foreign block stays as it is, a foreign file goes
world; misc 2; cp "$T/w/misc" "$T/w/misc0"
check choice_bad_value '[ "$(inst)" = "result none" ] && same "$T/w/misc" "$T/w/misc0" && [ ! -s "$T/w/setprop" ]'
world; misc 0 "x"; cp "$T/w/misc" "$T/w/misc0"
check choice_trailing_bytes '[ "$(inst)" = "result none" ] && same "$T/w/misc" "$T/w/misc0"'
world; misc ""; printf 'LUMEN-CHOICE-V2\nstats=0\n' >"$T/w/meta/lumen_choice"
check choice_bad_magic '[ "$(inst)" = "result none" ] && [ ! -e "$T/w/meta/lumen_choice" ] && [ ! -s "$T/w/setprop" ]'
world; export LC_MISC=$T/w/none
check choice_nothing '[ "$(export LC_DATA=$T/w/live; sh "$SCRIPT" choice 2>&1 | tail -n 1)" = "result none" ]'

check usage '! sh "$SCRIPT" >/dev/null 2>&1 && ! sh "$SCRIPT" wipe >/dev/null 2>&1'

echo "lumen_carry: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
