#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# HDMI-CEC wake replay (cec/WakeRules, EarcRules, lumen-cec NightGuard, lumen-hdmi HdmiLink, the CEC defaults table): sh test/cecwake/run.sh [TABLE]
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
# the repository root: LUMEN_GSI when set (the assembled tree of a recipe, tools/devices/test_build.sh), else the
# folder above apps/LumenProjector/core
G=${LUMEN_GSI:-$(cd "$HERE/../../.." && pwd)}
TABLE=${1:-$G/devices/_image/cec_defaults.tsv}
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/cecwake.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
C=$HERE/src/org/lumen/projector/cec
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$C/WakeRules.java" "$C/EarcRules.java" "$C/EarcStep.java" \
  "$G/apps/core/lumen-cec/src/org/lumen/projector/cec/NightGuard.java" \
  "$G/apps/core/lumen-hdmi/src/org/lumen/hdmi/HdmiLink.java" "$HERE/test/cecwake/WakeReplayTest.java"
# the second argument: the wake lines of evleo790's LR-9MEQZP journal (night guard replay); the third: the repository
# root (the wake reason helper's real init file)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.cec.WakeReplayTest "$TABLE" "$HERE/test/cecwake/lr_9meqzp_wake.txt" "$G"
# CecPolicy needs Android, so its use of WakeRules around a wake is checked by its lines: the wake reason only from the
# helper's answer, nothing asked or held when the image has no helper
P=$C/CecPolicy.java
for w in 'String now = helper ? queryPmWakeName() : null;' \
         'String src = WakeRules.cecWake(sArmedAtSleep, before, now);' \
         'sPmNameAtOff = wakeHelper() ? queryPmWakeName() : null;' \
         'if (lampOn == null || !sArmedAtSleep || !wakeHelper()) return false;' \
         'h = WakeRules.wakeHelperInImage("");'; do
  grep -qF "$w" "$P" || { echo "FAIL CecPolicy wiring, missing: $w"; exit 1; }
done
if grep -q 'did not answer)"' "$P"; then echo "FAIL CecPolicy: a silent wake reason helper makes a CEC wake again"; exit 1; fi
# stock: nothing puts the projector back to sleep after a CEC wake (no unattended return, no storm limit); the only
# sleep CecPolicy starts is the night guard's veto, and the lamp waits for a verdict only while the night guard is on
for w in 'if (NightGuard.off(CecSettings.nightChoice(sApp))) return false;' \
         'StandbyController.enter(sApp, "cec_veto: " + block)'; do
  grep -qF "$w" "$P" || { echo "FAIL CecPolicy stock wiring, missing: $w"; exit 1; }
done
if [ "$(grep -c 'StandbyController.enter(sApp' "$P")" -ne 1 ]; then echo "FAIL CecPolicy: a sleep path other than the night guard veto"; exit 1; fi
if grep -qE 'cec_unattended|Storm|stormPaused|UNATTENDED' "$P" "$C/WakeRules.java"; then echo "FAIL CecPolicy: the unattended return or the storm limit is back"; exit 1; fi
F=$C/CecFrameworkWake.java
if grep -qE 'takeWakeSlot|MAX_WAKES|WINDOW_MS' "$F"; then echo "FAIL CecFrameworkWake: the Play 6 wake limit is back"; exit 1; fi
echo "cec wake wiring: ok"
