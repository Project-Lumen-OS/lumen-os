#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The vendor's own "turn on with an HDMI device" flag (org.lumen.cec.CecWakeFlag through CecSettings, every family):
# the rule, the rows writing it, the one-time sync, the power-off hold, the replay of evleo790's LR-ETTRBV
# "Alice, turn off" (and LR-9MEQZP), then the wiring of every family by its lines. sh test/wakeflag/run.sh
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
M=$(cd "$HERE/../.." && pwd)
G=$(cd "$M/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/cecwakeflag.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
P=$M/test/parity
stubs=$(find "$P/stubs" -name '*.java' ! -path '*/stubs/policy/*' ! -path '*/stubs/x50/*')
# shellcheck disable=SC2086
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" $stubs "$P/World.java" \
  "$M/src/org/lumen/cec/CecWakeFlag.java" "$M/src/org/lumen/cec/CecRow.java" \
  "$M/src/org/lumen/projector/cec/CecSettings.java" "$M/src/org/lumen/projector/cec/NightGuard.java" \
  "$HERE/WakeFlagTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" parity.WakeFlagTest "$HERE/lr_ettrbv_standby.txt" \
  "$G/apps/LumenProjector/core/test/cecwake/lr_9meqzp_wake.txt"

# the wiring, by its lines (the app classes need Android)
fail=0
need() { # FILE TEXT...
  f=$1; shift
  for w in "$@"; do grep -qF "$w" "$G/$f" || { echo "FAIL wiring $f, missing: $w"; fail=1; }; done
}
S=apps/core/lumen-cec/src/org/lumen/projector/cec/CecSettings.java
need "$S" 'followVendor(c, "HDMI-CEC " + (on ? "on" : "off"));' \
  'followVendor(c, "turn on with an HDMI device " + (on ? "on" : "off"));'
[ "$(grep -c 'followVendor(c, ' "$G/$S")" -eq 2 ] || { echo "FAIL $S: followVendor must follow exactly the two power switches"; fail=1; }
P2=apps/LumenProjector/core/src/org/lumen/projector/cec/CecPolicy.java
need "$P2" 'CecSettings.useVendorWake(org.lumen.projector.Family.cecVendorWake());' \
  'CecSettings.releaseVendorWake(sApp);' 'CecSettings.holdVendorWakeOff(sApp);'
[ "$(grep -c 'CecSettings.syncVendorWakeOnce(sApp);' "$G/$P2")" -eq 2 ] || { echo "FAIL $P2: the one-time sync at the start and at every sleep until done"; fail=1; }
# the apps without CecPolicy (Play 6, the X50 line): lumen-cec CecVendorWake on its own thread
V=apps/core/lumen-cec/src/org/lumen/projector/cec/CecVendorWake.java
need "$V" 'if (w == Writer.PAGE) CecSettings.usePageVendorWake(v);' 'else CecSettings.useVendorWake(v);' \
  'if (i == null || !Intent.ACTION_SHUTDOWN.equals(i.getAction())) return;' 'sShutdown = true;' \
  'CecSettings.holdVendorWakeOff(sApp);' \
  'sApp.registerReceiver(r, new IntentFilter(Intent.ACTION_SHUTDOWN), null, sWorker, Context.RECEIVER_EXPORTED);' \
  'if (w == Writer.FRAMEWORK) {' 'if (m != null) m.addHdmiCecEnabledChangeListener(sWorker::post, name -> {' \
  'if (!sShutdown) CecSettings.followVendor(sApp, "HDMI-CEC switch changed");' 'if (sShutdown || sStarted) return;' \
  'boolean done = CecSettings.vendorWakeHeld(sApp) ? CecSettings.releaseVendorWake(sApp)' \
  ': sWriter == Writer.PAGE || CecSettings.followVendor(sApp, "start, the framework' \
  'else if (sTries++ < RETRIES) sWorker.postDelayed(CecVendorWake::start, RETRY_MS);'
F=apps/LumenProjector/core/src/org/lumen/projector/cec/CecFrameworkWake.java
need "$F" 'CecVendorWake.install(ctx, Family.cecVendorWake(), CecVendorWake.Writer.FRAMEWORK, "p6-cec");' \
  'Hal.addConnectedListener(CecVendorWake::again);'
need apps/LumenProjector/host/activity/src/org/lumen/x50/projector/App.java \
  'org.lumen.projector.cec.CecVendorWake.install(this, X50Cec.vendorWake(), org.lumen.projector.cec.CecVendorWake.Writer.PAGE,'
need apps/LumenProjector/core/src/org/lumen/projector/Play6App.java \
  'step("CecFrameworkWake.install", () -> org.lumen.projector.cec.CecFrameworkWake.install(app));'
for fam in hidl-gmpf aidl-gmpf; do
  need "apps/LumenProjector/vendor/xgimi/$fam/src/org/lumen/projector/Family.java" 'return org.lumen.projector.cec.GmpfCecWake.INSTANCE;'
done
need apps/LumenProjector/vendor/xgimi/play6-hidl/src/org/lumen/projector/Family.java 'return org.lumen.projector.cec.Play6CecWake.INSTANCE;'
# the stock code of every family's flag (by method, the stock table of each row is proven by tools/hal/check_codes.py)
need devices/horse_popular/hal/codes.tsv "$(printf 'GMPF_GET_CEC_WAKE_UP_STATE\t645\tgetCecWakeUpState')" "$(printf 'GMPF_SET_CEC_WAKE_UP\t646\tsetCecWakeUp')"
need devices/dragon_healthy/hal/codes.tsv "$(printf 'GMPF_GET_CEC_WAKE_UP_STATE\t645\tgetCecWakeUpState')" "$(printf 'GMPF_SET_CEC_WAKE_UP\t646\tsetCecWakeUp')"
need devices/goat_elegant/hal/codes.tsv "$(printf 'TV_SET_CEC_WAKE_UP\t52\tsetCecWakeUp')" "$(printf 'TV_GET_CEC_WAKE_UP_STATE\t53\tgetCecWakeUpState')"
need devices/goat_elegant/research/allowed.tsv "$(printf 'GmTvManager\t52\tsetCecWakeUp')" "$(printf 'GmTvManager\t53\tgetCecWakeUpState')"
for r in rs20-hal312 rs20-hal330; do
  need "devices/_family/$r/hal/codes.tsv" "$(printf 'GMPF_SET_CEC_WAKE_UP\t646\tsetCecWakeUp')"
done
# the X50 family writes it itself through its stock sequences (CecSequences): no second writer there, only the hold
X=apps/LumenProjector/vendor/xgimi/mt9681-aidl/src/org/lumen/x50/projector/X50Cec.java
if grep -q 'useVendorWake' "$G/$X"; then echo "FAIL $X: the X50 driver writes TV 52 itself, it registers no vendor wake"; fail=1; fi
need "$X" 'return CecSequences.vendor(new Gmpf());'
[ $fail = 0 ] || exit 1
echo "cec wake flag wiring: ok"
