#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# AidlFeatures host check (hal/AidlFeatures is plain Java but for android.util.Log, android.os.SystemProperties and
# NotOnHbException, all stubbed here, android.content.Context for its asset): the table against the stock G0130 and G0148 feature.xml keys, the
# model rule (the model_features.tsv of every model of this adapter's line in the registry: G0148, every row as written,
# unknown model, no file), off wins, require(). Runs in the aidl-gmpf adapter folder and in the assembled app of any
# model of the line (its asset must then be the table of a registry model); a scratch app outside any tree (a mutator's copy)
# has only its own asset.
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
T=$HERE/test/features
# the registry: LUMEN_GSI when it is a tree, else the tree this folder lies in
reg() { [ -f "$1/tools/devices/layered.py" ] && [ -d "$1/devices" ]; }
G=
if [ -n "${LUMEN_GSI:-}" ] && reg "$LUMEN_GSI"; then G=$LUMEN_GSI; else
  d=$HERE
  while [ "$d" != / ]; do if reg "$d"; then G=$d; break; fi; d=$(dirname "$d"); done
fi
A=$HERE/assets/lumen_hal/model_features.tsv
set --
if [ -n "$G" ]; then
  # the line of this adapter: the one whose descriptor names hal_family aidl-gmpf
  L=$(grep -l "^hal_family = 'aidl-gmpf'" "$G"/vendors/*/lines/*/*.toml | head -1)
  [ -n "$L" ] || { echo "FAIL no line with hal_family aidl-gmpf"; exit 1; }
  for c in $(python3 -B "$G/tools/devices/layered.py" --members "$G" "$(basename "$(dirname "$L")")"); do
    t=$G/devices/$c/hal/model_features.tsv
    [ -f "$t" ] || { echo "FAIL $c: no hal/model_features.tsv"; exit 1; }
    set -- "$@" "$t"
  done
  if [ -f "$A" ]; then
    hit=
    for t in "$@"; do if cmp -s "$A" "$t"; then hit=1; fi; done
    [ -n "$hit" ] || { echo "FAIL the app's lumen_hal/model_features.tsv is the table of no model of the line in the registry"; exit 1; }
  fi
elif [ -f "$A" ]; then
  set -- "$A"
else
  echo "FAIL no model rows: no registry (LUMEN_GSI) and no lumen_hal/model_features.tsv asset"; exit 1
fi
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
# the model's picture tables the model data reader loads at start (panel/PictureTables over the menu's FeatureId)
MENU=$HERE/src/org/lumen/menu
[ -d "$MENU" ] || MENU=${LUMEN_GSI:-$HERE/../../../..}/apps/core/lumen-menu/src/org/lumen/menu
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/hal/AidlFeatures.java" \
  "$HERE/src/org/lumen/projector/panel/PictureTables.java" "$MENU/FeatureId.java" "$MENU/FeatureKind.java" \
  "$T/stubs/android/util/Log.java" "$T/stubs/android/os/RemoteException.java" \
  "$T/stubs/android/content/Context.java" "$T/stubs/android/content/res/AssetManager.java" \
  "$T/stubs/org/lumen/projector/hal/NotOnHbException.java" "$T/AidlFeaturesTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.hal.AidlFeaturesTest "$T/feature_g0130.xml" "$T/feature_g0148.xml" "$@"
