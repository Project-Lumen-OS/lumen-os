#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# HDMI-CEC wake replay (cec/WakeRules, EarcRules, lumen-cec CecWakeFlag, lumen-hdmi HdmiLink, the CEC defaults table)
# and the stock scenario table of the CEC power switches: sh test/cecwake/run.sh [TABLE]
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
# the repository root: LUMEN_GSI when set (the assembled tree of a recipe), else the
# folder above apps/LumenProjector/core
G=${LUMEN_GSI:-$(cd "$HERE/../../.." && pwd)}
TABLE=${1:-$G/devices/_image/cec_defaults.tsv}
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/cecwake.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
C=$HERE/src/org/lumen/projector/cec
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$C/WakeRules.java" "$C/EarcRules.java" "$C/EarcStep.java" \
  "$G/apps/core/lumen-cec/src/org/lumen/cec/CecWakeFlag.java" \
  "$G/apps/core/lumen-hdmi/src/org/lumen/hdmi/HdmiLink.java" "$HERE/test/cecwake/WakeReplayTest.java"
# the second argument: the wake lines of a tester's report journal
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.cec.WakeReplayTest "$TABLE" "$HERE/test/cecwake/report_wake.txt"

# CecPolicy needs Android, so its use of the rules is checked by its lines
fail=0
need() { # FILE TEXT...
  f=$1; shift
  for w in "$@"; do grep -qF "$w" "$f" || { echo "FAIL wiring ${f#"$G"/}, missing: $w"; fail=1; }; done
}
P=$C/CecPolicy.java
# the vendor flag: the family's, written at every start (retried while the vendor service is not up) and at every
# sleep until that went through, held off at a real power off (Q13)
need "$P" 'CecSettings.useVendorWake(org.lumen.projector.Family.cecVendorWake());' \
  'sStarted = CecSettings.startVendorWake(sApp, "start of the projector app");' \
  'if (!sStarted && sStartTries++ < START_RETRIES) sWorker.postDelayed(CecPolicy::startVendorWake, START_RETRY_MS);' \
  'startVendorWake();                              // only until the start' \
  'CecSettings.holdVendorWakeOff(sApp);' 'if (sStarted) return;'
[ "$(grep -c 'startVendorWake();' "$P")" -eq 2 ] || { echo "FAIL CecPolicy: the start write runs at the start and at a sleep until done"; fail=1; }
# who may wake it: the two switches only (stock); a CEC wake from STR is the one the vendor names, after a real suspend
need "$P" 'return WakeRules.wakeBlock(CecSettings.masterOn(sApp), CecSettings.wakeOn(sApp));' \
  'sSuspendedMsAtOff = suspendedMs();' 'final long now = suspendedMs();' \
  'boolean suspended = atOff >= 0 && now - atOff >= WakeRules.SUSPENDED_MIN_MS;' \
  'Integer source = suspended ? CecSettings.vendorWakeSource() : null;' \
  'if (WakeRules.wokeByHdmi(suspended, source)) {' \
  'return SystemClock.elapsedRealtime() - SystemClock.uptimeMillis();'
# the framework OTP wake is switched off only by a real power off (Q13) and back at the start (a per-sleep switch-off
# refused every wake of a user report)
[ "$(grep -c 'CecSettings.setWake(sApp, false)' "$P")" -eq 1 ] || { echo "FAIL CecPolicy: the wake switch is turned off outside the power off"; fail=1; }
need "$P" 'restoreOtp("start");'
# gone for good (stock has none of them): the per-sleep arm and its init properties, the root wake reason helper, the
# night guard, the setup check, the veto and the held lamp, any sleep CecPolicy starts itself
if grep -nE 'SystemProperties|sys\.lumen|persist\.lumen|wake_query|wake_now|cec_arm|NightGuard|night|isSetupComplete|KeyReceiver|cec_veto|holdLampOn|StandbyController\.enter\(|SleepSource|suspendOtp|RECHECK|VETO' "$P"; then
  echo "FAIL CecPolicy: a removed CEC wake guard is back (see the lines above)"; fail=1
fi
if grep -qE 'cec_unattended|Storm|stormPaused|UNATTENDED' "$P" "$C/WakeRules.java"; then echo "FAIL CecPolicy: the unattended return or the storm limit is back"; fail=1; fi
if grep -qE 'java\.io\.File|lumen_power_cec|wake_helper|WAKE_HELPER' "$C/WakeRules.java"; then echo "FAIL WakeRules: the wake reason helper is back"; fail=1; fi
# PowerPolicy lights the lamp at once after every wake (stock): nothing holds it for a CEC verdict
PP=$HERE/src/org/lumen/projector/power/PowerPolicy.java
need "$PP" '        LampControl.lampOn("screen on", () -> {'
if grep -qE 'holdLampOn|onSleepResumed' "$PP"; then echo "FAIL PowerPolicy: the lamp waits for a CEC verdict again"; fail=1; fi
# the vendor layer's files, found by what they hold (L1: this generic test names no vendor)
VW=$(cd "$G" && grep -l 'getWakeUpSource' vendors/*/hal/*/src/org/lumen/projector/cec/*CecWake.java)
VI=$(cd "$G" && ls vendors/*/image/arm64_layer_verify.tsv)
[ "$(echo "$VW" | wc -l)" -eq 1 ] && [ "$(echo "$VI" | wc -l)" -eq 1 ] || { echo "FAIL the vendor wake source or image check is not one file: $VW $VI"; exit 1; }
VD=${VI%/arm64_layer_verify.tsv}
VN=$(basename "$(dirname "$VD")")
ABSENT=$(printf '*\tabsent\tthe removed CEC wake file @0@ is in the image\tsystem/etc/init/lumen_power_cec.rc\tsystem/etc/%s/lumen_power_wake.sh' "$VN")
# the vendor HAL families' wake source: stock getWakeUpSource, no root
need "$G/$VW" 'return Hal.readNow((g, g2) -> g.getWakeUpSource());'
# nothing in the images writes the PM wake source cec0 or reads the wake reason as root: the vendor's alone (the files
# themselves and not the list of Git, because a copy of the tree has none)
hits=$(cd "$G" && find . \( -name .git -o -name .gradle -o -name build -o -name third_party \) -prune -o -type f \( -name '*.rc' -o -name '*.sh' \) -print \
  | grep -vE '(^|/)(test|research)/' | while read -r f; do grep -lE '^[^#]*(wakeup_source/cec0|cec_arm|wake_query)' "$f" 2>/dev/null || true; done)
if [ -n "$hits" ]; then echo "FAIL an image file writes cec0 or answers the wake query: $hits"; fail=1; fi
for f in "$VD/lumen_power_cec.rc" "$VD/lumen_power_wake.sh"; do
  [ ! -e "$G/$f" ] || { echo "FAIL $f is back"; fail=1; }
done
need "$G/$VI" "$ABSENT"
need "$G/devices/g0130/image/verify.tsv" "$ABSENT"
F=$C/CecFrameworkWake.java
if grep -qE 'takeWakeSlot|MAX_WAKES|WINDOW_MS' "$F"; then echo "FAIL CecFrameworkWake: the Play 6 wake limit is back"; fail=1; fi
[ $fail = 0 ] || exit 1
echo "cec wake wiring: ok"
