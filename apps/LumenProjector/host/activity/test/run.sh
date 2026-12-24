#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# LumenProjector host checks (plain Java, no android.jar): the stock call sequences with a fake HAL, the menu model, the
# eye-protection priority, static checks of src/, the manifest and the allow list (ProjectorTest); the HDMI / sound
# port (HdmiAudioTest); the shared game menu's X50 adapter (X50GameTest); the remote pairing
# merged from X50Remote (RemoteTest); the lumen-hal transport tests (no vendor call on the main thread); then
# tools/devices/check_aidl_hal.py on the sources and, with an APK (argument or
# $APK), on its dex: the Call list must equal devices/g0111/research/allowed_lumenprojector.tsv and match the X50 code
# table, none BANNED or REVIEW except the maintainer's per-app exceptions of devices/g0111/research/unbanned_lumenprojector.tsv
# (t20), each with the argument range the Call carries.
#   sh test/run.sh [APK]
set -eu
APK=${1:-${APK:-}}
HOST=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HOST/../../../.." && pwd)
sh "$G/vendors/xgimi/hal/mt9681-aidl/test/video/check_wiring.sh"   # the stock video format behaviour's family wiring
python3 -B "$G/vendors/xgimi/hal/mt9681-aidl/test/aftips/check_wiring.py" "$G"   # the autofocus tips (event 336) wiring
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
. "$G/apps/core/lumen-testkit/javac_cache.sh"   # jc: javac, reused by the mutators (LUMEN_JAVAC_CACHE)
trap 'rm -rf "$OUT"' EXIT
# the app as its recipe layers it: the activity host with the MT9681 HAL adapter's sources (both one package), at
# apps/LumenProjector of a linked copy of the tree (the tests find the tree and the modules next to the app folder)
HERE=$OUT/g/apps/LumenProjector
mkdir -p "$HERE" && cp -R "$HOST/." "$HERE/" && cp -R "$G/vendors/xgimi/hal/mt9681-aidl/src/." "$HERE/src/"
# the app folder now has the name of the source folder of the one app: its core, core.shared and the rest stay readable
for f in "$G"/apps/LumenProjector/*; do [ -e "$HERE/${f##*/}" ] || ln -s "$f" "$HERE/${f##*/}"; done
for f in "$G"/* "$G"/apps/*; do [ -e "$OUT/g/${f#"$G"/}" ] || ln -s "$f" "$OUT/g/${f#"$G"/}"; done
sh "$G/tools/apps/app" --root "$G" menu-view "$OUT/menu_view"; G=$OUT/menu_view   # the tree with the finished menu of each model
S=$HERE/src/org/lumen/x50/projector
# the main compile list: test/javac_main.txt, the one list of this suite and test/menu_mutate.py
python3 -B "$HOST/test/javac_list.py" "$HOST/test/javac_main.txt" A="$HERE" S="$S" G="$G" > "$OUT/main.txt"
jc "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" @"$OUT/main.txt"
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.ProjectorTest "$HERE" "$G"
# the remote pairing is the shared apps/core/lumen-remote module: its tests are apps/core/lumen-remote/test/run.sh
# x50-hdmi: HDMI / sound sequences, rules and the Android glue (stock analysis)
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.HdmiAudioTest "$HERE"
# Lumen Home's Projector tab requests (PanelReceiver -> HomePanel)
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.HomePanelTest
# the shared menu (apps/core/lumen-menu): the X50 adapter against every X50 family devices/<c>/menu.json
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.Mt9681FeaturesTest "$HERE" "$G"
# rs30-power: the stock light sequences of "Turn off screen" and the remote power key wiring (X50LightTest)
mkdir -p "$OUT/light"
jc "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/light" "$S/LightHal.java" "$S/LightSequences.java" \
  "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/HalTrace.java" "$HERE/test/org/lumen/x50/projector/X50LightTest.java"
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT/light" org.lumen.x50.projector.X50LightTest "$HERE"
# the vendor half of the stock sleep (xgimiPrepareSleep: goToSleep(0, 0), light off) and its wiring
mkdir -p "$OUT/sleep"
jc "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/sleep" "$S/SleepHal.java" "$S/SleepSequences.java" "$G/apps/LumenProjector/core/src/org/lumen/projector/power/StrPrepare.java" \
  "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/HalTrace.java" "$HERE/test/org/lumen/x50/projector/X50SleepTest.java"
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT/sleep" org.lumen.x50.projector.X50SleepTest "$HERE" "$G"
# rs30-menu: the RS30 Ultra Max's own picture rows and the screen displacement with its pan-tilt head
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.Rs30RowsTest
# rs30-parity-picture: the X50 family's stock picture rows (gamma, noise, local contrast, colour temperature, ...)
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.ProPictureTest
# rs30-parity-system: the stock sound page rows of the X50 family (strong effect, volume balance, key sounds)
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.SoundRowsTest "$G"
# rs30-parity-system2: colour vision, the system temperature and the sleep timer's stock warnings
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.SystemRowsTest "$G"
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.DynamicBlackTest "$G"
# x50-1338-menu2: the colour uniformity adjustment (ColorUniformity, ColorUniformityEditor, its firmware row and guards)
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.ColorUniformityTest "$G"
# IMAX Enhanced against the libxgimi model (33, event 18, 124), its own wire golden (RECORD=1 writes it)
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/imax_halt.txt" -cp "$OUT" org.lumen.x50.projector.ImaxAnswerTest "$HERE"
IGOLD=$HOST/test/golden/imax_answer_hal.txt
if [ "${RECORD:-0}" = 1 ]; then
  cp "$OUT/imax_halt.txt" "$IGOLD"; echo "imax answer wire: golden recorded ($(wc -l < "$IGOLD") calls)"
elif cmp -s "$OUT/imax_halt.txt" "$IGOLD"; then
  echo "imax answer wire: identical to the golden ($(wc -l < "$IGOLD") calls)"
else
  diff "$IGOLD" "$OUT/imax_halt.txt" | head -20; echo "imax answer wire: FAILED, the calls differ from test/golden/imax_answer_hal.txt"; exit 1
fi
# cec-core: the stock HDMI-CEC page of the X50 family (CecSequences over a fake vendor and framework, X50Cec, profiles)
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.CecRowsTest "$G"
# rs232-parental: the stock serial port control page, its console events and the reports to the port (SerialTest)
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.SerialTest "$G"
# rs232-keys: the serial key command's parameters on the keypad layout and the base patch that lets 272..281 through
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.projector.serialkeys.SerialKeysTest "$G"
# the stock UI refresh rate (120 Hz screens where the model's stock UI has them): the rule, the families, the wiring
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.projector.refresh.UiRateFamilyTest "$G" "$S/App.java"
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.TitanUxTest
# the option "Allow lowering brightness at F5.5 and F7" against the vendor's aperture chain and laser
# tables (IrisLight). The tables are files of the vendor and not in this repository, so its calls have a recording of
# their own, which is compared where the tables are
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/iris_halt.txt" -cp "$OUT" org.lumen.x50.projector.IrisLightTest
if [ -d "$HOST/test/fixtures/iris_light/g0111_tester" ]; then
  cmp "$OUT/iris_halt.txt" "$HOST/test/golden/iris_light_hal.txt" || { echo "iris light wire: FAILED"; exit 1; }
fi
# rs30-parity-projection: the corner and rotation window session, the stock game check, the rotation dial, the lens
# memory list and the ArgSpec float range / string words (GeometryTest); an earlier change: the lens memory's own restore without
# autofocus (LensSnapshot, the option per position) and the shift page's fine steps (GeometryTest.LensRecall)
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.GeometryTest "$HERE"
# rs30-parity-picture2: the colour and screen pages (white balance, colour correction, HDR / Dolby screen, style filter),
# the parcels byte for byte against the stock layouts, and the original frame
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT" org.lumen.x50.projector.ColorTest "$HERE"
# core-menu-x50game: the X50 side of the shared game menu (X50GameIo over GameSequences / GameHal, the module's GmModel)
# with a fake HAL held to the Gmpf argument ranges, on host stubs of android.* / GameMenu / GameBridge (test/game/stubs)
find "$HERE/test/game/stubs" -name '*.java' | sed 's/.*/"&"/' > "$OUT/game_stubs.txt"   # paths with spaces
mkdir -p "$OUT/game"
jc "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/game" @"$OUT/game_stubs.txt" \
  "$S/HdmiHal.java" "$G/apps/core/lumen-hdmi/src/org/lumen/hdmi/EdidModes.java" "$S/GameHal.java" "$S/PictureHal.java" "$S/GameSequences.java" "$S/Keep.java" "$S/PictureHolds.java" "$G/apps/core/lumen-light-rules/src/org/lumen/aipq/OptionStore.java" "$G/vendors/xgimi/modules/lumen-aipq/src/org/lumen/aipq/PictureHold.java" "$G/vendors/xgimi/modules/lumen-aipq/src/org/lumen/aipq/ThreeDBlack.java" "$G/vendors/xgimi/modules/lumen-aipq/src/org/lumen/aipq/ThreeDOriginalFrame.java" "$G/vendors/xgimi/modules/lumen-aipq/src/org/lumen/aipq/GameOriginalFrame.java" "$G/apps/core/lumen-menu/src/org/lumen/menu/FeatureId.java" "$G/apps/core/lumen-menu/src/org/lumen/menu/FeatureKind.java" "$HERE/src/org/lumen/projector/panel/X50GameIo.java" \
  "$G/apps/LumenProjector/core/src/org/lumen/projector/game/GameHdr.java" \
  "$G/apps/LumenProjector/core/src/org/lumen/projector/game/GamePicture.java" \
  "$G/apps/core/lumen-menu/src/org/lumen/projector/panel/GmModel.java" "$G/vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/ArgSpec.java" \
  "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/HalTrace.java" "$HERE/test/org/lumen/projector/panel/X50GameTest.java" \
  "$HERE/test/org/lumen/x50/projector/PictureHoldsAccess.java"
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT/game" org.lumen.projector.panel.X50GameTest "$HERE" "$G"
# the eARC link of the MT9681 family sends the stored audio format again: the core cec/EarcLink, the adapter's Family
# and AudioPath as the recipe takes them, over a fake vendor and host stubs of the Android classes (the adapter's
# test/earc: EarcFormatTest)
find "$G/vendors/xgimi/hal/mt9681-aidl/test/earc" -name '*.java' | sed 's/.*/"&"/' > "$OUT/earc_files.txt"   # paths with spaces
mkdir -p "$OUT/earc"
jc "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/earc" @"$OUT/earc_files.txt" \
  "$G/apps/LumenProjector/core/src/org/lumen/projector/cec/EarcLink.java" "$G/apps/LumenProjector/core/src/org/lumen/projector/cec/EarcRules.java" \
  "$G/apps/LumenProjector/core/src/org/lumen/projector/cec/EarcStep.java" "$HERE/src/org/lumen/projector/Family.java" \
  "$G/apps/LumenProjector/core/src/org/lumen/projector/power/SleepRule.java" \
  "$S/AudioPath.java" "$S/HalOutput.java" "$S/HdmiHal.java" "$S/AudioRules.java" "$G/apps/core/lumen-hdmi/src/org/lumen/hdmi/EdidModes.java" \
  "$G/apps/core/lumen-audio/src/org/lumen/audio/VendorAudio.java" "$G/apps/core/lumen-audio/src/org/lumen/audio/VendorCall.java" \
  "$G/apps/core/lumen-audio/src/org/lumen/audio/VendorOutput.java" "$G/apps/core/lumen-audio/src/org/lumen/audio/SoundbarMode.java" \
  "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/HalTrace.java"
"$JAVA_HOME/bin/java" -Dlumen.gsi="$G" -Dlumen.halt="$OUT/halt.txt" -cp "$OUT/earc" org.lumen.x50.projector.EarcFormatTest
# the shared transport this app sends through: no vendor call from the main thread
sh "$G/vendors/xgimi/modules/lumen-hal/test/run.sh"
set -- python3 -B "$G/tools/devices/check_aidl_hal.py" --app "$HERE" \
  --codes "$G/devices/g0111/research/aidl_codes.tsv" --codes "$G/devices/g0111/research/aidl_codes_v1254.tsv" \
  --codes "$G/devices/g0111/research/aidl_codes_v1338.tsv" --codes "$G/vendors/xgimi/lines/titan/research/aidl_codes_v1344.tsv" \
  --banned "$G/devices/g0130/research/banned.tsv" \
  --allowed "$G/devices/g0111/research/allowed_lumenprojector.tsv" --module "$G/vendors/xgimi/modules/lumen-hal" \
  --unbanned "$G/devices/g0111/research/unbanned_lumenprojector.tsv" \
  --codes-iface "$G/vendors/xgimi/hal-tables/mtk-vss-aidl/aidl_codes_vss_v1.tsv"
if [ -n "$APK" ]; then "$@" --dex "$APK"; else "$@"; echo "run.sh: no APK given, dex not checked"; fi
# the X50 wire golden: every call of the fake HALs of the tests above, in order (lumen-testkit HalTrace). Recorded only
# by a green run: RECORD=1 sh apps/LumenProjector/host/activity/test/run.sh APK
GOLD=$HOST/test/golden/x50_hal.txt
if [ "${RECORD:-0}" = 1 ]; then
  [ -n "$APK" ] || { echo "x50 wire: RECORD needs the APK (check_aidl_hal --dex first)"; exit 1; }
  mkdir -p "$(dirname "$GOLD")"; cp "$OUT/halt.txt" "$GOLD"; echo "x50 wire: golden recorded ($(wc -l < "$GOLD") calls)"
elif cmp -s "$OUT/halt.txt" "$GOLD"; then
  echo "x50 wire: identical to the golden ($(wc -l < "$GOLD") calls)"
else
  diff "$GOLD" "$OUT/halt.txt" | head -20
  echo "x50 wire: FAILED, the HAL calls differ from test/golden/x50_hal.txt ($(diff "$GOLD" "$OUT/halt.txt" | grep -c '^[<>]') lines)"
  exit 1
fi
