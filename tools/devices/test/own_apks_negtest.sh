#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# own_apks_negtest.sh OUT_DIR VARIANT_DIR RECIPE: the image check's own-apks guard (build-logic/image/verify.py: every
# APK of Lumen's own packages is this tree's build) end to end on a REAL staged tree, run as root on the build host
# after a compose --stage-only of a model of the MT9681 or RS 20 recipe:
#   sudo bash own_apks_negtest.sh /fast/work/<x>/kd11cn-out kd11cn-1.0.10-beta3-netadb verify.tsv
# OUT_DIR is the compose's image dir (in/ the staged inputs, base/ the base image), VARIANT_DIR its variant folder
# (root/ the staged tree), RECIPE the staged name of the recipe's verify table in in/. Each case is a hard-link copy of root/ (cp -al: the staged tree is never changed) and of
# in/, with one change, checked by the staged verify.py with only the rows scan + own-apks of RECIPE (the guard alone):
#   unchanged     no change: OK, every Lumen APK counted as this tree's build or a prebuilt pin
#   base_home     the base's re-signed 1.0.9 Lumen Home (stage/base_signed) in place of the staged one: refused
#   bridge_back   the base's org.z9x.home bridge back at system/app/LumenBridgeHome: refused
#   kept_ok       base_home with a kept_apks.tsv row for its path and model: allowed, named as a kept base copy
#   kept_stale    a kept_apks.tsv row for this model that matches no base copy: refused (the table only shrinks)
#   not_lumen     a foreign package's APK (com.android.*) from the base at a new path: not this guard's business, OK
# Exit 0 when every case gives its expected verdict.
set -u
O=${1:?OUT_DIR}; V=${2:?VARIANT_DIR}; RECIPE=${3:?RECIPE}
[ "$(id -u)" = 0 ] || { echo "own_apks_negtest: run as root (sudo)"; exit 2; }
IN=$O/in; ROOT=$O/$V/root; T=$(mktemp -d "$O/own_apks_negtest.XXXXXX")
trap 'umount "$T/mb" 2>/dev/null; rm -rf "$T"' EXIT
CODENAME=$(sed -n 's/^codename=//p' "$O/$V/STAGE_INFO.txt" 2>/dev/null | head -1)
[ -n "$CODENAME" ] || CODENAME=$(tr '\t' '\n' < "$O/$V/STAGE_INFO.txt" | sed -n 's/^codename=//p' | head -1)
[ -n "$CODENAME" ] || { echo "own_apks_negtest: no codename in $O/$V/STAGE_INFO.txt"; exit 2; }
# the guard alone: the scan and own-apks rows of the recipe
grep -P '^\*\t(scan|own-apks)\t' "$IN/$RECIPE" > "$T/guard.tsv"
[ "$(grep -c own-apks "$T/guard.tsv")" = 1 ] || { echo "own_apks_negtest: $RECIPE has no own-apks row"; exit 2; }
pass=0; fail=0
HOMEP=system/priv-app/LumenHome/LumenHome.apk
BASEHOME=$(find "$IN/stage/base_signed" -name LumenHome.apk | head -1)
[ -f "$BASEHOME" ] || { echo "own_apks_negtest: no re-signed base Lumen Home in $IN/stage/base_signed"; exit 2; }
mkdir -p "$T/mb"; mount -o ro,loop "$(ls "$O"/base/*.img | head -1)" "$T/mb" || { echo "own_apks_negtest: base mount"; exit 2; }
case_() {  # NAME EXPECT(ok|refused) GREP_TEXT SETUP
  local n=$1 want=$2 text=$3; local C=$T/$n
  cp -al "$ROOT" "$C.root"; cp -a "$IN" "$C.in"
  eval "$4"
  python3 -I "$C.in/verify.py" "$T/guard.tsv" base="$T/mb" new="$C.root" in="$C.in" codename="$CODENAME" > "$C.log" 2>&1
  local rc=$? got=ok; [ $rc = 0 ] || got=refused
  if [ "$got" = "$want" ] && { [ -z "$text" ] || grep -q -- "$text" "$C.log"; }; then
    pass=$((pass + 1)); echo "ok   $n ($got): $(grep -m1 -E 'own apks|ERROR' "$C.log" | cut -c1-160)"
  else
    fail=$((fail + 1)); echo "FAIL $n: want $want${text:+ with '$text'}, got $got"; sed 's/^/     /' "$C.log" | head -8
  fi
  rm -rf "$C.root" "$C.in"
}
case_ unchanged ok "own apks:" ":"
case_ base_home refused "$HOMEP (org.lumen.home" 'rm -f "$C.root/$HOMEP"; cp "$BASEHOME" "$C.root/$HOMEP"'
case_ bridge_back refused "system/app/LumenBridgeHome/LumenBridgeHome.apk (org.z9x.home" \
  'mkdir -p "$C.root/system/app/LumenBridgeHome"; cp "$T/mb/system/app/LumenBridgeHome/LumenBridgeHome.apk" "$C.root/system/app/LumenBridgeHome/"'
case_ kept_ok ok "kept $HOMEP" \
  'rm -f "$C.root/$HOMEP"; cp "$BASEHOME" "$C.root/$HOMEP"; printf "%s\t%s\tnegtest\n" "$HOMEP" "$CODENAME" >> "$C.in/kept_apks.tsv"'
case_ kept_stale refused "matches no base copy" \
  'printf "system/app/Nothing/Nothing.apk\t%s\tnegtest\n" "$CODENAME" >> "$C.in/kept_apks.tsv"'
OTHER=$(find "$T/mb/system/app" -name "*.apk" | grep -vE '/(Z9x|Lumen|X50|Hb)[^/]*$' | sort | head -1)
[ -f "$OTHER" ] || { echo "own_apks_negtest: no foreign APK in the base's system/app"; exit 2; }
case_ not_lumen ok "own apks:" 'mkdir -p "$C.root/system/app/Other"; cp "$OTHER" "$C.root/system/app/Other/Other.apk"'
echo "own_apks_negtest $CODENAME: $pass passed, $fail failed"
[ $fail = 0 ]
