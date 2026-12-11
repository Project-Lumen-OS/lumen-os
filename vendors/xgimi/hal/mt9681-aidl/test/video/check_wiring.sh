#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The wiring of the stock video format behaviour (core video/VideoFormat) into every family whose stock has it: the
# MT9681 family (X50AiPq: install and the TV events; VideoFormatAdapter: the unit's feature file, the HAL calls; its core
# list), the gmpf families (GmpfModules: the Dolby logos only) and the menu's row page the tip's OK opens. Repository
# only (apps/LumenProjector/host/activity/test/run.sh); mutants: sh vendors/xgimi/hal/mt9681-aidl/test/video/mutate.sh
set -eu
R=${LUMEN_GSI:-$(cd "$(dirname "$0")/../../../../../.." && pwd)}
fail=0
has() {   # has FILE TEXT WHAT
  if grep -qF -- "$2" "$R/$1"; then :; else echo "FAIL $3 ($1 lacks: $2)"; fail=1; fi
}
X=vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector
has $X/X50AiPq.java "VideoFormatAdapter.install(ctx);" "MT9681: installed at app start"
has $X/X50AiPq.java "org.lumen.projector.video.VideoFormat.onTvEvent(type, msg);" "MT9681: every TV event"
has $X/VideoFormatAdapter.java "VideoFormatRules.Model.parse(X50SwitchScreen.featureXml(App.bootModel()))" "MT9681: the unit's own feature file"
has $X/VideoFormatAdapter.java "g.dolbyDefaultModeSet(mode)" "MT9681: the Dolby default mode write"
has $X/VideoFormatAdapter.java "return g.dolbyDefaultMode();" "MT9681: the Dolby default mode read"
has $X/VideoFormatAdapter.java "return g.hdrType();" "MT9681: getHdrType"
has $X/VideoFormatAdapter.java "return g.audioOutputRead();" "MT9681: getAudioOutput"
has $X/VideoFormatAdapter.java "return g.soundProcess();" "MT9681: getSoundProcessType"
has $X/Gmpf.java "call(GmpfCall.SET_DOLBY_DEFAULT_MODE, p -> p.writeInt(mode), Parcel::readBoolean)" "MT9681: 138 sends its int"
has $X/Gmpf.java "if (mode != 0 && mode != 1) throw" "MT9681: 138 only with 0 or 1"
has $X/Gmpf.java "call(GmpfCall.GET_DOLBY_DEFAULT_MODE, null, Parcel::readInt)" "MT9681: 139 reads an int"
for f in VideoFormatRules VideoFormat VideoCards; do
  has vendors/xgimi/platforms/mt9681/app/LumenProjector.core "src/org/lumen/projector/video/$f.java" "MT9681 core list: $f"
done
has vendors/xgimi/platforms/mt9681/app/LumenProjector.core "res/values-ru/strings_video.xml" "MT9681 core list: the texts"
has vendors/xgimi/hal/gmpf/src/org/lumen/projector/GmpfModules.java "AiScenePolicy.addTvEventSink(org.lumen.projector.video.VideoFormat::onTvEvent);" "gmpf families: every TV event"
has vendors/xgimi/hal/gmpf/src/org/lumen/projector/GmpfModules.java "VideoFormatRules.Model.parse(null)" "gmpf families: no tip, no Dolby mode (their stock lacks them)"
has apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java "startsWith(MenuRequest.ROW_PAGE)) { showRowPage(" "menu: the row page place"
has apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java "openSection(sec, row, above);" "menu: the page above its row"
[ $fail = 0 ] && echo "video wiring (families): OK" || exit 1
