#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the saved state move of the round 2 rename (platform/image/lumen_migrate.sh, lumen_migrate.rc, the
# table platform/image/lumen_legacy_names.tsv; tools/rename/README.md "Compatibility"). POSIX sh, any host:
#   sh platform/image/test/migrate_test.sh
# Each case: a fake root (LUMEN_ROOT: data/, metadata/) and stub getprop / setprop / log on PATH over a props file,
# the script run as init runs it, then the saved state checked:
#   1. persistent properties of an older image move to their new names and the old ones are emptied; a value under
#      the old name wins over the image's default of the new name (persist.*.firstrun 1 from build.prop);
#   2. the /data and /metadata folders of the migrate rows move; into a folder the new image made already, each entry
#      it lacks moves and the old folder goes;
#   3. the one-time reset markers stay where they are (lumen_first_boot.rc keeps the old one for a rollback);
#   4. once per build: a second run with the same build id changes nothing, a new build id runs again;
#   5. no table: nothing happens, no output;
#   6. every migrate prop and path row of names.tsv is in the table the images carry (kt rename compat --write ran),
#      every image recipe places the three files (build.py MIGRATE), lumen_first_boot.rc makes the new reset markers
#      through the old ones and the boot rescue and the interface resolution lane move their own early state.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
IMG=$(cd "$HERE/.." && pwd)
G=$(cd "$IMG/../.." && pwd)
TABLE=$IMG/lumen_legacy_names.tsv
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_migrate.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
BIN=$W/bin
mkdir -p "$BIN"
cat > "$BIN/getprop" <<'EOF'
#!/bin/sh
awk -v k="$1" 'index($0, k "=") == 1 { v = substr($0, length(k) + 2) } END { printf "%s\n", v }' "$LUMEN_T/props"
EOF
cat > "$BIN/setprop" <<'EOF'
#!/bin/sh
awk -v k="$1" 'index($0, k "=") != 1' "$LUMEN_T/props" > "$LUMEN_T/props.tmp"
[ -n "$2" ] && printf '%s=%s\n' "$1" "$2" >> "$LUMEN_T/props.tmp"
mv "$LUMEN_T/props.tmp" "$LUMEN_T/props"
echo "$1=$2" >> "$LUMEN_T/setprop.log"
EOF
cat > "$BIN/log" <<'EOF'
#!/bin/sh
shift 2; echo "$*" >> "$LUMEN_T/log"
EOF
chmod 755 "$BIN/getprop" "$BIN/setprop" "$BIN/log"
PASS=0; FAIL=0; CFAIL=0; CASE=; T=; R=

begin() {
  CASE=$1; CFAIL=0; T=$W/$1; R=$T/root
  mkdir -p "$R/data/system" "$R/data/misc" "$R/metadata"
  : > "$T/props"; : > "$T/setprop.log"; : > "$T/log"; : > "$T/out"
}
run() { env LUMEN_ROOT="$R" LUMEN_T="$T" LUMEN_LEGACY="${1:-$TABLE}" PATH="$BIN:$PATH" sh "$IMG/lumen_migrate.sh" >> "$T/out" 2>&1; }
prop() { LUMEN_T=$T "$BIN/getprop" "$1"; }
setp() { LUMEN_T=$T "$BIN/setprop" "$1" "$2"; }
fail() { echo "  FAIL [$CASE] $*"; CFAIL=1; }
eq() { [ "$2" = "$3" ] || fail "$1: got '$2', want '$3'"; }
end() {
  [ ! -s "$T/out" ] || fail "script output: $(head -3 "$T/out" | tr '\n' ' ')"
  if [ "$CFAIL" = 0 ]; then PASS=$((PASS + 1)); echo "ok   $CASE"; else FAIL=$((FAIL + 1)); echo "FAIL $CASE"; fi
}
# the table's rows of one kind and way: OLD<TAB>NEW per line
rows() { awk -F'\t' -v k="$1" -v h="$2" '$1 == k && $4 == h { print $2 "\t" $3 }' "$TABLE"; }
first_row() { rows "$1" "$2" | awk -F'\t' -v m="$3" 'index($1, m) == 1 { print; exit }'; }

if [ ! -f "$TABLE" ] || [ ! -f "$IMG/lumen_migrate.sh" ]; then
  echo "FAIL the move of the round 2 rename is missing (platform/image/lumen_migrate.sh, lumen_legacy_names.tsv)"
  exit 1
fi

begin props_move
setp ro.lumen.build_id lumen-2.0.0-20261211
n=0
rows prop migrate > "$T/rows"
while IFS='	' read -r old new; do n=$((n + 1)); setp "$old" "v$n"; done < "$T/rows"
[ "$n" -ge 10 ] || fail "only $n migrate prop rows in the table"
fr=$(rows prop migrate | awk -F'\t' '$2 ~ /\.firstrun$/ { print; exit }')
fo=${fr%%	*}; fn=${fr#*	}
[ -n "$fr" ] && { setp "$fo" 0; setp "$fn" 1; }   # the saved choice of an older image, the image's default
run
n=0
while IFS='	' read -r old new; do
  n=$((n + 1))
  [ "$old" = "$fo" ] && continue
  eq "$new" "$(prop "$new")" "v$n"; eq "$old" "$(prop "$old")" ""
done < "$T/rows"
[ -n "$fr" ] && { eq "$fn (saved 0 beats the default 1)" "$(prop "$fn")" 0; eq "$fo" "$(prop "$fo")" ""; }
eq persist.lumen.migrated "$(prop persist.lumen.migrated)" lumen-2.0.0-20261211
end

begin paths_move
setp ro.lumen.build_id b1
rows path migrate | awk -F'\t' '$1 ~ /^\/(data|metadata)\//' > "$T/rows"
[ -s "$T/rows" ] || fail "no /data or /metadata migrate path rows"
while IFS='	' read -r old new; do mkdir -p "$R$old"; echo "state of $old" > "$R$old/count"; done < "$T/rows"
# one new folder made already by the new image (a service started before): merge
m=$(head -1 "$T/rows"); mo=${m%%	*}; mn=${m#*	}
mkdir -p "$R$mn"; echo new > "$R$mn/count"; echo off > "$R$mo/off"
run
while IFS='	' read -r old new; do
  [ ! -e "$R$old" ] || fail "$old is still there"
  [ -d "$R$new" ] || fail "$new missing"
  [ "$old" = "$mo" ] && continue
  eq "$new/count" "$(cat "$R$new/count" 2>/dev/null)" "state of $old"
done < "$T/rows"
eq "$mn/count (the new one stays)" "$(cat "$R$mn/count")" new
eq "$mn/off (moved in)" "$(cat "$R$mn/off" 2>/dev/null)" off
end

begin markers_stay
setp ro.lumen.build_id b1
rows marker migrate > "$T/rows"
[ "$(wc -l < "$T/rows")" -ge 2 ] || fail "the two reset markers are not marker rows"
while IFS='	' read -r old new; do mkdir -p "$R$old"; done < "$T/rows"
run
while IFS='	' read -r old new; do [ -d "$R$old" ] || fail "marker $old moved"; [ ! -e "$R$new" ] || fail "$new made by the script"; done < "$T/rows"
end

begin once_per_build
r=$(rows prop migrate | head -1); o=${r%%	*}; nw=${r#*	}
setp ro.lumen.build_id b1
setp "$o" 1
run
eq "$nw first run" "$(prop "$nw")" 1
setp "$o" 2          # an older image wrote it again after a rollback; the same build does not run again
: > "$T/setprop.log"
run
eq "$nw same build" "$(prop "$nw")" 1
[ ! -s "$T/setprop.log" ] || fail "the same build wrote: $(cat "$T/setprop.log")"
setp ro.lumen.build_id b2   # the update again: a new build
run
eq "$nw new build" "$(prop "$nw")" 2
eq "$o new build" "$(prop "$o")" ""
end

begin no_table
setp ro.lumen.build_id b1
run "$T/none.tsv"
eq persist.lumen.migrated "$(prop persist.lumen.migrated)" ""
: > "$T/out"         # the one log line goes to logcat, nothing to stdout
end

begin tree_wiring
# every migrate prop/path row of names.tsv is in the table (kt rename compat --write ran after the last row)
awk -F'\t' '$1 == "compat" && $5 == "migrate" { print $2 "\t" $3 "\t" $4 }' "$G/tools/rename/names.tsv" | sort > "$T/want"
awk -F'\t' '$4 == "migrate" { print $1 "\t" $2 "\t" $3 }' "$TABLE" | sort > "$T/have"
comm -23 "$T/want" "$T/have" > "$T/missing"
[ ! -s "$T/missing" ] || fail "names.tsv migrate rows not in the table (run kt rename compat --write): $(head -3 "$T/missing" | tr '\n' ' ')"
# every image recipe: a model's own steps (devices/<code>/image/steps.tsv) and a line's (vendors/<vendor>/lines/<line>)
n=0
for f in "$G"/devices/*/image/steps.tsv "$G"/vendors/*/lines/*/image/steps.tsv; do
  [ -f "$f" ] || continue
  n=$((n + 1))
  for x in etc/init/lumen_migrate.rc etc/lumen/lumen_migrate.sh etc/lumen/legacy_names.tsv; do
    grep -q "{sys}/$x" "$f" || fail "${f#$G/} places no $x"
  done
done
[ "$n" -ge 6 ] || fail "only $n image recipes found"
FB=
for f in "$G"/vendors/*/image/first_boot.rc; do [ -f "$f" ] && FB=$f; done
[ -n "$FB" ] || fail "no first_boot.rc of a vendor layer"
rows marker migrate > "$T/rows"
while IFS='	' read -r old new; do
  grep -q "^    mkdir $old/\.\./${new##*/} 0700 system system .*lumen-compat" "$FB" || fail "first_boot.rc makes no ${new##*/} through $old"
done < "$T/rows"
for s in release/ota/image/lumen_rescue.sh devices/g0082/image/lumen_uires/lumen_uires.sh; do
  [ -f "$G/$s" ] || continue
  grep -q 'mv "$R/metadata/[a-z0-9_]*" "$D" .*lumen-compat' "$G/$s" || fail "$s does not move its own early state"
done
end

echo "passed $PASS, failed $FAIL"
[ "$FAIL" = 0 ]
