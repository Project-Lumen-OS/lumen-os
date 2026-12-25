#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the laser table copy (vendors/xgimi/hal/mt9681-aidl/image/lumen_wbtable.sh) on a fake
# root with made-up tables under the names of an X50 Ultra, a stub getprop in PATH.
#   bash apps/LumenProjector/host/activity/test/wbtable_test.sh [--mutants]
# Proves: only the THREE_SEG tables, the model's aperture.ini and its WbOtaElectric.json are copied, byte for byte, with
# "done" last; the vendor files stay as they were; no "done" for a missing or odd model, no aperture.ini, no tables, a
# link, a file too big or too many tables; an old copy is gone after a run; the script names no write into the vendor.
# --mutants: each mutant of the script (a guard dropped, a wrong copy) must turn this test red.
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../../.." && pwd)
SCRIPT="${WBTABLE_SCRIPT:-$G/vendors/xgimi/hal/mt9681-aidl/image/lumen_wbtable.sh}"
RC="$G/vendors/xgimi/hal/mt9681-aidl/image/lumen_wbtable.rc"
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_wbtable.XXXXXX") && [ -d "$W" ] || { echo "FAIL cannot create a temp dir" >&2; exit 2; }
: "${W:?}"
trap 'rm -rf "$W"' EXIT
UNIT=$W/unit
mkdir "$UNIT"
for t in 0_iris1LvL0_iris2LvL48 0_iris1LvL4_iris2LvL39 1000_iris1LvL0_iris2LvL33 1000_iris1LvL4_iris2LvL25 1200_iris1LvL0_iris2LvL27 \
  1200_iris1LvL4_iris2LvL25 1500_iris1LvL0_iris2LvL24 1500_iris1LvL4_iris2LvL22 1800_iris1LvL0_iris2LvL17 1800_iris1LvL4_iris2LvL15; do
  echo "{\"made up\": \"$t\"}" > "$UNIT/wbElecsEN_LENS_THREE_SEG_iris0LvL$t.json"
done
echo '[aperture]' > "$UNIT/aperture.ini"
echo ok > "$UNIT/done"
fails=0 oks=0
check() { if eval "$2"; then oks=$((oks + 1)); else fails=$((fails + 1)); echo "FAIL $1"; fi; }

mkdir -p "$W/bin"
cat > "$W/bin/getprop" <<'X'
#!/bin/sh
cat "$LUMEN_WB_ROOT/props/$1" 2>/dev/null
X
chmod +x "$W/bin/getprop"

setup() {   # setup NAME [MODEL]
  R="$W/$1"
  mkdir -p "$R/props" "$R/mnt/vendor/xgimisps/whitebalance" "$R/mnt/vendor/xgimiconfig/G0111/aperture" \
    "$R/mnt/vendor/xgimiconfig/G0111/whitebalance"
  printf '%s' "${2-G0111}" > "$R/props/ro.boot.xgimi.modelname"
  cp "$UNIT"/wbElecs*.json "$R/mnt/vendor/xgimisps/whitebalance/"
  echo '{"samples": []}' > "$R/mnt/vendor/xgimisps/whitebalance/wbSamples.json"
  echo '{"electricTablesMap": {}}' > "$R/mnt/vendor/xgimisps/whitebalance/wbElecsEN_LENS_FIVE_SEG_iris0LvL0_iris1LvL34_iris2LvL0.json"
  cp "$UNIT/aperture.ini" "$R/mnt/vendor/xgimiconfig/G0111/aperture/aperture.ini"
}
run() { LUMEN_WB_ROOT="$R" PATH="$W/bin:$PATH" sh "$SCRIPT"; }
sums() { (cd "$R/mnt" && find . -type f -exec cksum {} + | sort); }
out() { ls "$R/dev/lumen_wb" 2>/dev/null | sort | tr '\n' ' '; }

setup full
before=$(sums)
run
check "full: done written" '[ "$(cat "$R/dev/lumen_wb/done" 2>/dev/null)" = ok ]'
check "full: the 10 THREE_SEG tables, aperture.ini and done, nothing else ($(out))" \
  '[ "$(out)" = "$(cd "$UNIT" && ls | sort | tr "\n" " ")" ]'
same=1
for f in "$UNIT"/*.json "$UNIT/aperture.ini"; do cmp -s "$f" "$R/dev/lumen_wb/${f##*/}" || same=0; done
check "full: every copy byte for byte" '[ $same = 1 ]'
check "full: the vendor files as they were" '[ "$(sums)" = "$before" ]'
mode() { stat -c %a "$1" 2>/dev/null || stat -f %Lp "$1"; }
check "full: the folder 0750, the copies 0640" '[ "$(mode "$R/dev/lumen_wb")" = 750 ] && [ "$(mode "$R/dev/lumen_wb/done")" = 640 ] \
  && [ "$(mode "$R/dev/lumen_wb/aperture.ini")" = 640 ]'

setup ota
echo '[{"key": "EN_LENS_FIVE_SEG+EN_LUMENS_MOVIE"}]' > "$R/mnt/vendor/xgimiconfig/G0111/whitebalance/WbOtaElectric.json"
run
check "ota: the model's WbOtaElectric.json copied too" 'cmp -s "$R/mnt/vendor/xgimiconfig/G0111/whitebalance/WbOtaElectric.json" "$R/dev/lumen_wb/WbOtaElectric.json" && [ -f "$R/dev/lumen_wb/done" ]'

setup again
mkdir -p "$R/dev/lumen_wb" && echo stale > "$R/dev/lumen_wb/wbElecsEN_LENS_THREE_SEG_old.json" && echo ok > "$R/dev/lumen_wb/done"
rm "$R/mnt/vendor/xgimiconfig/G0111/aperture/aperture.ini"
run
check "again: an old copy is gone, no aperture.ini: no done" '[ ! -e "$R/dev/lumen_wb/done" ] && [ ! -e "$R/dev/lumen_wb/wbElecsEN_LENS_THREE_SEG_old.json" ]'

for m in "" "../G0111" "g0111" "G0111 x"; do
  setup "model$(echo "$m" | tr -c 'A-Za-z0-9' _)" "$m"
  # the files a model name like this would reach if it were taken: a guard, not a missing folder, must stop it
  for d in "$R/mnt/vendor/xgimiconfig/$m" "$R/mnt/vendor/xgimiconfig/$(echo "$m" | cut -d' ' -f1)"; do
    case "$d" in */xgimiconfig/) continue ;; esac
    mkdir -p "$d/aperture" 2>/dev/null && cp "$UNIT/aperture.ini" "$d/aperture/aperture.ini" 2>/dev/null
  done
  run
  check "model '$m': no done" '[ ! -e "$R/dev/lumen_wb/done" ]'
done

setup notables
rm "$R"/mnt/vendor/xgimisps/whitebalance/wbElecsEN_LENS_THREE_SEG_*.json
run
check "no THREE_SEG tables: no done" '[ ! -e "$R/dev/lumen_wb/done" ]'

setup link
f=$(ls "$R"/mnt/vendor/xgimisps/whitebalance/wbElecsEN_LENS_THREE_SEG_*.json | head -1)
rm "$f" && ln -s /etc/hosts "$f"
run
check "a table that is a link: no done" '[ ! -e "$R/dev/lumen_wb/done" ]'

setup big
head -c 1048577 /dev/zero > "$R/mnt/vendor/xgimisps/whitebalance/wbElecsEN_LENS_THREE_SEG_iris0LvL0_iris1LvL1_iris2LvL1.json"
run
check "a table above 1 MiB: no done" '[ ! -e "$R/dev/lumen_wb/done" ]'

setup many
i=0
while [ $i -lt 191 ]; do echo '{}' > "$R/mnt/vendor/xgimisps/whitebalance/wbElecsEN_LENS_THREE_SEG_iris0LvL9_iris1LvL$i.json"; i=$((i + 1)); done
run
check "more than 200 tables: no done" '[ ! -e "$R/dev/lumen_wb/done" ]'

# the script itself: it writes only under $OUT, and the rc runs it once at post-fs-data as root
check "script: every redirection and copy target is under \$OUT" \
  '! grep -vE "^ *#" "$SCRIPT" | grep -E ">[^&]" | grep -v "\$OUT" | grep -v "/dev/null" | grep -q .'
check "script: no vendor write tool (cp, mv, dd, echo into the vendor, setprop)" '! grep -nE "(^|[ ;|])(cp|mv|dd|setprop|tee|sed -i|truncate) " "$SCRIPT" | grep -q .'
check "rc: one exec at post-fs-data as root in su" 'grep -q "^on post-fs-data$" "$RC" && [ "$(grep -c "^    exec " "$RC")" = 1 ] \
  && grep -q "^    exec u:r:su:s0 root root -- /system/bin/sh /system/etc/lumen/lumen_wbtable.sh$" "$RC"'

echo "wbtable_test: $oks passed, $fails failed"
[ "$fails" = 0 ] || exit 1
[ "${1:-}" = --mutants ] || exit 0
ORIG="$G/vendors/xgimi/hal/mt9681-aidl/image/lumen_wbtable.sh"
killed=0 total=0
while IFS='|' read -r name from to; do
  [ -n "$name" ] || continue
  total=$((total + 1))
  M="$W/mutant_$total.sh"
  python3 -c 'import sys; s=open(sys.argv[1]).read(); assert sys.argv[2] in s, sys.argv[2]; open(sys.argv[4], "w").write(s.replace(sys.argv[2], sys.argv[3], 1))' \
    "$ORIG" "$from" "$to" "$M" || { echo "FAIL mutant $name: pattern not found"; fails=$((fails + 1)); continue; }
  if WBTABLE_SCRIPT="$M" bash "$0" >/dev/null 2>&1; then echo "FAIL mutant survived: $name"; fails=$((fails + 1));
  else killed=$((killed + 1)); echo "ok   mutant killed: $name"; fi
done <<'X'
no link guard|[ -f "$1" ] && [ ! -L "$1" ] || return 1|[ -e "$1" ] || return 1
no size guard|-le "$MAX" ] || return 1|-le "$MAX" ] || true
no model check|*[!A-Z0-9]*) exit 0 ;;|*[!A-Z0-9./]*) exit 0 ;;
no aperture check|[ -f "$CFG/aperture/aperture.ini" ] || exit 0|true
no table count limit|[ "$n" -le "$MAX_FILES" ] || exit 0|true
done without tables|[ "$n" -gt 0 ] || exit 0|true
old copy kept|rm -rf "$OUT"|true
every lens copied|"$SRC"/wbElecsEN_LENS_THREE_SEG_*.json|"$SRC"/wbElecs*.json
folder open to all|chmod 0750 "$OUT"|chmod 0755 "$OUT"
copy not complete|put "$f" "${f##*/}" || exit 0|put "$f" "${f##*/}" || true
X
echo "wbtable mutants: $killed/$total killed"
[ "$fails" = 0 ] && [ "$killed" = "$total" ]
