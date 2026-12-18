#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-aipq host tests: sh vendors/xgimi/modules/lumen-aipq/test/run.sh
#  1. AiPqTest: the stock AI picture quality (XRMService AIPQ) on a recording vendor, every path with its writes;
#     PictureHoldTest: the user's option Same contrast and DBLE everywhere (PictureHold), every path with its writes;
#  2. AiPqDriver (Android): every AiPq call under the one lock with the Android reads, the stock properties and broadcasts;
#  3. the projector apps carry the module and hand their own picture mode writes to it.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_aipq.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
bad=0
S=$HERE/src/org/lumen/aipq
# the vendor-neutral light rules and their tuning (apps/core/lumen-light-rules), OptionStore for PictureHold
L=$G/apps/core/lumen-light-rules/src/org/lumen/aipq
LA=$G/apps/core/lumen-light-rules/assets/lumen_aipq
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$S/AiPq.java" "$S/AiPqVendor.java" "$HERE/test/AiPqTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.aipq.AiPqTest || bad=1
# 1b. PictureHoldTest: the option Same contrast and DBLE everywhere (one engine for every family) on a recording vendor
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$L/OptionStore.java" "$S/PictureHold.java" "$HERE/test/PictureHoldTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.aipq.PictureHoldTest || bad=1
# 1c. ThreeDBlackTest: the option Turn off DBLE in 3D (one engine for every family) on a vendor that keeps DBLE per key,
#     with Same contrast and DBLE everywhere next to it
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$L/OptionStore.java" "$S/PictureHold.java" "$S/ThreeDBlack.java" "$HERE/test/ThreeDBlackTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.aipq.ThreeDBlackTest || bad=1
# 1d. ThreeDOriginalFrameTest: the option Turn off Original frame rate in 3D (one engine for every family) on a recording
#     row (a switch and the motion list) and a store that outlives the engine
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$L/OptionStore.java" "$S/PictureHold.java" "$S/ThreeDOriginalFrame.java" \
  "$HERE/test/ThreeDOriginalFrameTest.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.aipq.ThreeDOriginalFrameTest || bad=1
# 1e. GameOriginalFrameTest: the option Allow original frame rate in game mode (one engine for every family) on a
#     vendor that keeps the Original frame rate per picture key (the user's picture, the game picture of each input and
#     HDR type) and a store that outlives the engine
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$L/OptionStore.java" "$S/PictureHold.java" "$S/ThreeDOriginalFrame.java" \
  "$S/GameOriginalFrame.java" "$HERE/test/GameOriginalFrameTest.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.aipq.GameOriginalFrameTest || bad=1
# 1f. BlackFrameTest: the option Full frame to black (beta): the rule, the session on a recording light and frame
#     source, the stock frame capture wire (VssWire) and the tuning data file the app reads
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$L/OptionStore.java" "$S/PictureHold.java" "$L/BlackFrame.java" \
  "$L/BlackFrameRun.java" "$S/VssWire.java" "$HERE/test/BlackFrameTest.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.aipq.BlackFrameTest "$LA/black_frame.tsv" || bad=1
# 1g. DynamicLightTest: the option Dynamic laser (beta): the frame stats, the preset curves, the scene lock, the log
#     transitions, the session on a recording light (runtime-only writes, the journal, every way the light comes back)
#     and the tuning data file the app reads
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$L/OptionStore.java" "$S/PictureHold.java" "$L/BlackFrame.java" \
  "$L/BlackFrameRun.java" "$L/FrameStats.java" "$L/DynamicLight.java" "$L/DynamicLightRun.java" \
  "$HERE/test/DynamicLightTest.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.aipq.DynamicLightTest "$LA/dynamic_light.tsv" || bad=1
# 1h. FrameScanTest: the one pass of Lumen Core's capture thread (FrameStats.scan): the dynamic black model's peak and
#     white count, Dynamic laser's stats and the lit pixels as before on random frames, and its CPU (a host benchmark)
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$L/OptionStore.java" "$L/BlackFrame.java" "$L/FrameStats.java" "$S/VssWire.java" \
  "$HERE/test/FrameScanTest.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.aipq.FrameScanTest || bad=1
cat > "$OUT/locked.exp" <<'EXP'
    private void locked(String what, AiPqVendor v, AiPqTask t) {
        synchronized (aipq) {
            try {
                t.run(new AndroidSide(v));
            } catch (Throwable e) {
                Log.w(tag, what + ": " + e);
            }
        }
    }
EXP
D=$S/AiPqDriver.java
sed -n '/^    private void locked(String what, AiPqVendor v, AiPqTask t) {$/,/^    }$/p' "$D" > "$OUT/locked.got"
if cmp -s "$OUT/locked.exp" "$OUT/locked.got" && grep -q '^        hal.run(v -> locked(what, v, t));$' "$D" \
  && grep -q 'locked("own write " + mode, v, x -> aipq.onTvEvent(x, AiPq.EVENT_PICTURE_MODE' "$D" \
  && grep -q 'PROP_RO = "ro.xgimi.default.aipq", PROP_PERSIST = "persist.xgimi.default.aipq"' "$D" \
  && grep -q 'PROP_MULTIWINDOW = "sys.mw.enable"' "$D" \
  && grep -q 'f.addAction(ACTION_YOUKU_BLURAY)' "$D" && grep -q 'ACTION_AI = "com.xgimi.ai.NOTIFICATION"' "$D"; then
  echo "ok   AiPqDriver: one lock over every AiPq call with the Android reads, the stock properties and broadcasts"
else
  echo "FAIL AiPqDriver: the lock, the Android reads, a stock property or a broadcast changed"
  diff "$OUT/locked.exp" "$OUT/locked.got" | head; bad=1
fi
# the projector apps: the module in every recipe, the own writes handed over (the files exist in a full tree only)
if [ -d "$G/devices/g0082" ]; then
  for r in devices/g0082/app/LumenProjector vendors/xgimi/lines/hb/app/LumenProjector devices/g0058/app/LumenProjector \
      vendors/xgimi/platforms/mt9681/app/LumenProjector; do
    grep -q '^module *lumen-aipq$' "$G/$r.layers" || { echo "FAIL recipe $r.layers does not name lumen-aipq"; bad=1; }
  done
  for f in vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/panel/Z9xPictureRows.java \
      vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/panel/HbPictureRows.java \
      vendors/xgimi/hal/play6-hidl/src/org/lumen/projector/panel/Play6PictureRows.java; do
    grep -q 'org.lumen.projector.AiScenePolicy.afterOwnWrite(g, ' "$G/$f" || { echo "FAIL $f writes a picture mode past the AI picture quality"; bad=1; }
  done
  [ $bad = 0 ] && echo "ok   the projector apps carry lumen-aipq and hand their picture mode writes to it"
fi
[ $bad = 0 ] && echo "lumen-aipq: all green"
exit $bad
