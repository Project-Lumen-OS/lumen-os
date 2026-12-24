#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutants of the wiring of the stock video format behaviour into the families (check_wiring.sh here): each edit runs
# that check in a copy of the files it reads and must turn it red. sh vendors/xgimi/hal/mt9681-aidl/test/video/mutate.sh
set -eu
R=$(cd "$(dirname "$0")/../../../../../.." && pwd)
X=vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector
T=vendors/xgimi/hal/mt9681-aidl/test/video
FILES="$T $X/X50AiPq.java $X/VideoFormatAdapter.java $X/Gmpf.java vendors/xgimi/platforms/mt9681/app/LumenProjector.core
vendors/xgimi/hal/gmpf/src/org/lumen/projector/GmpfModules.java apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java"
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT
killed=0; total=0; bad=0
mut() {   # mut NAME FILE OLD NEW
  total=$((total + 1))
  rm -rf "$W/t"; mkdir -p "$W/t"
  (cd "$R" && tar cf - $FILES) | (cd "$W/t" && tar xf -)
  if ! grep -qF -- "$3" "$W/t/$2"; then echo "BROKEN $1 (0 matches)"; bad=1; return; fi
  OLD="$3" NEW="$4" perl -0pi -e 's/\Q$ENV{OLD}\E/$ENV{NEW}/' "$W/t/$2"
  if LUMEN_GSI="$W/t" sh "$W/t/$T/check_wiring.sh" >"$W/out" 2>&1; then echo "SURVIVED $1"; bad=1; else killed=$((killed + 1)); fi
}
rm -rf "$W/t"; mkdir -p "$W/t"; (cd "$R" && tar cf - $FILES) | (cd "$W/t" && tar xf -)
LUMEN_GSI="$W/t" sh "$W/t/$T/check_wiring.sh" >"$W/out" 2>&1 || { cat "$W/out"; echo "the copy is red without a mutant"; exit 2; }
mut wire_install "$X/X50AiPq.java" 'VideoFormatAdapter.install(ctx);' ''
mut wire_events "$X/X50AiPq.java" 'org.lumen.projector.video.VideoFormat.onTvEvent(type, msg);' ''
mut wire_mode_set "$X/Gmpf.java" 'if (mode != 0 && mode != 1) throw' 'if (mode > 1) throw'
mut wire_gmpf "vendors/xgimi/hal/gmpf/src/org/lumen/projector/GmpfModules.java" 'AiScenePolicy.addTvEventSink(org.lumen.projector.video.VideoFormat::onTvEvent);' ''
mut wire_list "vendors/xgimi/platforms/mt9681/app/LumenProjector.core" 'src/org/lumen/projector/video/VideoCards.java' ''
mut wire_rowpage "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java" 'startsWith(MenuRequest.ROW_PAGE)) { showRowPage(' 'startsWith(MenuRequest.ROW_PAGE)) { showRow('
mut wire_feature "$X/VideoFormatAdapter.java" 'X50SwitchScreen.featureXml(App.bootModel())' 'null'
mut wire_read "$X/Gmpf.java" 'call(GmpfCall.GET_DOLBY_DEFAULT_MODE, null, Parcel::readInt)' 'call(GmpfCall.GET_DOLBY_DEFAULT_MODE, null, Parcel::readByte)'
mut wire_gmpf_model "vendors/xgimi/hal/gmpf/src/org/lumen/projector/GmpfModules.java" 'VideoFormatRules.Model.parse(null)' 'VideoFormatRules.Model.parse("")'
echo "video wiring mutants: $killed/$total killed"
[ $bad = 0 ] && [ $killed = $total ] || exit 1
