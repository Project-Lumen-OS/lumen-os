#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Remote keys given a professional picture setting on an EMULATOR (never a projector): builds the walk APK of a model
# whose professional page is built from its profile (test/ui/build.sh, WALK=ProKeysWalkActivity), the host test's
# table of its rows (test/ProKeyRuleTest), installs and runs test/ui/prokeys_walk.py.
#   sh apps/core/lumen-menu/test/ui/run_prokeys.sh SERIAL [OUT [SHOTS [RENDERS]]]
# MODELS="codename:App ..." (default the TITAN h0063 and the X50 Ultra g0111); TREE_PATCH as build.sh (a film frame:
# a script that copies a JPEG to TREE/assets/walk_bg.jpg). DEVICE_MODELS="codename:App:pages ..." (default Z9X
# horse_popular, HB goat_elegant: family, Play 6 dragon_healthy: play6): the models whose professional page their own
# code builds, walked with --pages over the walk's HAL stand-in, in the family's overlay window (SYSTEM_ALERT_WINDOW).
set -eu
SERIAL=${1:?serial}
OUT=${2:-$(mktemp -d)}
SHOTS=${3:-$OUT/shots}
RENDERS=${4:-}
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
M=$(cd "$HERE/../.." && pwd)
G=$(cd "$M/../../.." && pwd)
mkdir -p "$OUT/table"
VIEW=$(python3 -B "$G/tools/devices/menu_layers.py" --view "$G" "$OUT/table/menu_view")
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/table" "$M"/src/org/lumen/menu/*.java \
  "$M"/src/org/lumen/menu/utils/*.java "$M/test/ProKeyRuleTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/table" org.lumen.menu.ProKeyRuleTest "$VIEW" "$OUT/table.tsv" > "$OUT/table.log"
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null
bad=0
first=1
for pr in ${MODELS:-h0063:X50Projector g0111:X50Projector}; do
  d=${pr%%:*} a=${pr#*:}
  WALK=ProKeysWalkActivity bash "$HERE/build.sh" "$OUT/$d" "$d" "$a" >/dev/null
  pkg=$(cat "$OUT/$d/package")
  "$ADB" -s "$SERIAL" install -r -g "$OUT/$d/walk.apk" >/dev/null
  echo "== $d ($a, $pkg)"
  r=""
  [ -n "$RENDERS" ] && [ $first = 1 ] && r="--renders $RENDERS/$d"
  python3 "$HERE/prokeys_walk.py" "$SERIAL" "$pkg" --expect "$OUT/table.tsv" "$d" --shots "$SHOTS/$d" $r || bad=1
  "$ADB" -s "$SERIAL" uninstall "$pkg" >/dev/null 2>&1 || true
  first=0
done
for pr in ${DEVICE_MODELS:-horse_popular:Z9xProjector:family goat_elegant:HbProjector:family dragon_healthy:Play6Projector:play6}; do
  d=${pr%%:*} r=${pr#*:}; a=${r%%:*} pg=${r#*:}
  # the walk reaches the family's menu and HAL front by reflection: their sources go into the APK by name
  case $pg in
    family) x="org/lumen/projector/HalController.java org/lumen/projector/panel/ProjectorMenu.java org/lumen/projector/hal/HalCodes.java" ;;
    *) x="org/lumen/projector/Hal.java org/lumen/projector/panel/Play6Menu.java org/lumen/projector/hal/HalCodes.java" ;;
  esac
  EXTRA_SRC=$x EXTRA_PERMS=android.permission.SYSTEM_ALERT_WINDOW WALK=ProKeysWalkActivity bash "$HERE/build.sh" "$OUT/$d" "$d" "$a" >/dev/null
  pkg=$(cat "$OUT/$d/package")
  "$ADB" -s "$SERIAL" install -r -g "$OUT/$d/walk.apk" >/dev/null
  echo "== $d ($a, $pkg, $pg pages)"
  python3 "$HERE/prokeys_walk.py" "$SERIAL" "$pkg" --pages "$pg" --shots "$SHOTS/$d" || bad=1
  "$ADB" -s "$SERIAL" uninstall "$pkg" >/dev/null 2>&1 || true
done
"$ADB" -s "$SERIAL" shell settings put global lumen_walk_pages "''" >/dev/null
exit $bad
