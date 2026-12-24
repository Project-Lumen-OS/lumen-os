#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutants of the CEC wake (cec/WakeRules, CecPolicy's wiring, lumen-cec CecWakeFlag, the image files, PowerPolicy's lamp,
# the Play 6 wake): every one must make test/cecwake/run.sh fail. sh test/cecwake/mutate.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
T=$(mktemp -d "${TMPDIR:-/tmp}/cecwakemut.XXXXXX")
: "${T:?}"
# the vendor layer's files, found by what they hold (L1: this generic test names no vendor)
VW=$(cd "$G" && grep -l 'getWakeUpSource' vendors/*/hal/*/src/org/lumen/projector/cec/*CecWake.java)
VI=$(cd "$G" && ls vendors/*/image/arm64_layer_verify.tsv)
VD=${VI%/arm64_layer_verify.tsv}
VN=$(basename "$(dirname "$VD")")
FILES="apps/LumenProjector/core/src/org/lumen/projector/cec/WakeRules.java
apps/LumenProjector/core/src/org/lumen/projector/cec/CecPolicy.java
apps/LumenProjector/core/src/org/lumen/projector/cec/CecFrameworkWake.java
apps/LumenProjector/core/src/org/lumen/projector/power/PowerPolicy.java
apps/core/lumen-cec/src/org/lumen/cec/CecWakeFlag.java
$VW
devices/g0082/image/v1/lumen_power.rc
$VI
devices/g0130/image/verify.tsv"
i=0
for f in $FILES; do i=$((i + 1)); cp "$G/$f" "$T/$i"; done
restore() { i=0; for f in $FILES; do i=$((i + 1)); cp "$T/$i" "$G/$f"; done; rm -f "$G/$VD/lumen_power_cec.rc"; }
trap 'restore; rm -rf "$T"' EXIT
sh "$HERE/test/cecwake/run.sh" >/dev/null 2>&1 || { echo "test/cecwake/run.sh is red without a mutant"; exit 2; }
killed=0; alive=0
mutant() { # FILE OLD NEW NAME
    restore
    python3 - "$G/$1" "$2" "$3" <<'EOF'
import sys
p, old, new = sys.argv[1:]
t = open(p).read()
assert t.count(old) == 1, "mutant anchor not unique: " + old
open(p, "w").write(t.replace(old, new))
EOF
    if sh "$HERE/test/cecwake/run.sh" >/dev/null 2>&1; then alive=$((alive + 1)); echo "ALIVE $4"; else killed=$((killed + 1)); fi
}
W=apps/LumenProjector/core/src/org/lumen/projector/cec/WakeRules.java
mutant $W 'return !androidWoke;' 'return true;' "app request after every wake"
mutant $W 'return !androidWoke;' 'return false;' "no app request after the standby exit"
mutant $W 'if (!Boolean.TRUE.equals(master)) return master == null ? "HDMI-CEC not available" : "HDMI-CEC off";' '' "HDMI-CEC off still lets devices wake it"
mutant $W 'if (!Boolean.TRUE.equals(wake)) return "turn on with an HDMI device is off";' '' "the wake switch off still lets devices wake it"
mutant $W 'if (!Boolean.TRUE.equals(wake)) return' 'if (Boolean.FALSE.equals(wake)) return' "an unreadable wake switch counts as on"
mutant $W 'if (!Boolean.TRUE.equals(wake)) return "turn on with an HDMI device is off";' 'if (!Boolean.TRUE.equals(wake)) return "turn on with an HDMI device is off"; if (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) >= 0) return "night guard";' "an hour rule is back"
mutant $W 'return suspended && vendorSource != null && vendorSource == CEC_WAKE_SOURCE;' 'return vendorSource != null && vendorSource == CEC_WAKE_SOURCE;' "a stale cec0 id without a suspend counts"
mutant $W 'return suspended && vendorSource != null && vendorSource == CEC_WAKE_SOURCE;' 'return suspended && (vendorSource == null || vendorSource == CEC_WAKE_SOURCE);' "an unknown wake source is a CEC wake"
mutant $W 'return suspended && vendorSource != null && vendorSource == CEC_WAKE_SOURCE;' 'return suspended && vendorSource != null;' "every named wake is a CEC wake"
mutant $W 'public static final int CEC_WAKE_SOURCE = 4;' 'public static final int CEC_WAKE_SOURCE = 0x2C;' "the wrong wake source id"
mutant $W 'public static final long SUSPENDED_MIN_MS = 1_000;' 'public static final long SUSPENDED_MIN_MS = 60_000;' "a short STR sleep is not seen"
R=apps/core/lumen-cec/src/org/lumen/cec/CecWakeFlag.java
mutant $R 'if (m.held()) return release(v, m, master, wake, log);
        return follow(v, master, wake, why, log);' 'if (m.held()) return release(v, m, master, wake, log);
        return true;' "the start writes the flag only after a power off (the old once-per-unit sync)"
mutant $R 'if (m.held()) return release(v, m, master, wake, log);' '' "the start after a power off leaves the hold"
mutant $R 'return master && wake;' 'return wake;' "HDMI-CEC off leaves the flag on"
mutant $R '            v.write(false);' '            v.write(true);' "the power off leaves the CEC wake armed (Q13)"
P=apps/LumenProjector/core/src/org/lumen/projector/cec/CecPolicy.java
mutant $P 'sStarted = CecSettings.startVendorWake(sApp, "start of the projector app");' 'sStarted = true;' "no flag write at the start"
mutant $P 'if (!sStarted && sStartTries++ < START_RETRIES) sWorker.postDelayed(CecPolicy::startVendorWake, START_RETRY_MS);' '' "a start with the vendor service down is never retried"
mutant $P '            startVendorWake();                              // only until' '            // only until' "a sleep does not retry the start write"
mutant $P '            CecSettings.holdVendorWakeOff(sApp);' '' "the power off does not hold the flag off (Q13)"
mutant $P 'boolean suspended = atOff >= 0 && now - atOff >= WakeRules.SUSPENDED_MIN_MS;' 'boolean suspended = true;' "the suspend is not checked"
mutant $P 'Integer source = suspended ? CecSettings.vendorWakeSource() : null;' 'Integer source = WakeRules.CEC_WAKE_SOURCE;' "the vendor is not asked"
mutant $P 'return WakeRules.wakeBlock(CecSettings.masterOn(sApp), CecSettings.wakeOn(sApp));' 'if (!org.lumen.projector.KeyReceiver.isSetupComplete(sApp)) return "setup not complete"; return WakeRules.wakeBlock(CecSettings.masterOn(sApp), CecSettings.wakeOn(sApp));' "the setup check is back"
mutant $P '            sWakeAllowedAtSleep = wakeBlock() == null;' '            sWakeAllowedAtSleep = wakeBlock() == null; android.os.SystemProperties.set("sys.lumen.cec_arm", "1");' "the per-sleep arm is back"
mutant $P '            restoreOtp("start");' '' "the wake switch is not restored after a power off"
mutant $P 'Log.i(TAG, "wake cec_as " + what + " ignored: " + block);' 'Log.i(TAG, "wake cec_as " + what + " ignored: " + block); CecSettings.setWake(sApp, false);' "a refused wake turns the wake switch off"
mutant $P '                    restoreOtp("wake");' '                    restoreOtp("wake"); if (!interactive()) StandbyController.enter(sApp, "cec_veto: night");' "a veto is back"
mutant $P '    private static long sLastUserKeyAt;' '    private static long sLastUserKeyAt; static final long RECHECK_MS = 60_000;' "the asleep re-check is back"
PP=apps/LumenProjector/core/src/org/lumen/projector/power/PowerPolicy.java
mutant $PP '        LampControl.lampOn("screen on", () -> {' '        Runnable lampOn = () -> LampControl.lampOn("screen on", () -> {' "the lamp waits for a verdict again"
mutant $PP '        startSleep(false, deadlineWall);
    }' '        startSleep(false, deadlineWall);
        try { org.lumen.projector.cec.CecPolicy.onSleepResumed(sApp); } catch (Throwable t) { }
    }' "a per-sleep CEC decision after a restart is back"
mutant "$VW" 'return Hal.readNow((g, g2) -> g.getWakeUpSource());' 'return null;' "the HAL families never name a wake source"
mutant devices/g0082/image/v1/lumen_power.rc '    write /sys/mtk_pm/wakeup_source/cast 0

on property:sys.boot_completed=1' '    write /sys/mtk_pm/wakeup_source/cast 0
    write /sys/mtk_pm/wakeup_source/cec0 0

on property:sys.boot_completed=1' "the boot write of cec0 = 0 is back (it would undo the vendor's start write)"
mutant devices/g0082/image/v1/lumen_power.rc '# ---- 2) STR allowed' 'on property:persist.lumen.cec_wake=1 && property:sys.boot_completed=1
    write /sys/mtk_pm/wakeup_source/cec0 1

# ---- 2) STR allowed' "the persist boot mirror of cec0 is back"
mutant "$VI" "$(printf 'system/etc/init/lumen_power_cec.rc	system/etc/%s/lumen_power_wake.sh' "$VN")" "system/etc/$VN/lumen_power_wake.sh" "the image check lets the CEC rc back"
mutant devices/g0130/image/verify.tsv '*	absent	the removed CEC wake file @0@ is in the image' '#' "the HB image check lets the CEC files back"
restore
printf 'on property:sys.lumen.cec_arm=1\n    write /sys/mtk_pm/wakeup_source/cec0 1\n' >"$G/$VD/lumen_power_cec.rc"
if sh "$HERE/test/cecwake/run.sh" >/dev/null 2>&1; then alive=$((alive + 1)); echo "ALIVE the CEC rc is back"; else killed=$((killed + 1)); fi
mutant apps/LumenProjector/core/src/org/lumen/projector/cec/CecFrameworkWake.java 'LampStandby.shutdownInFlight() ? "power-off in progress" : null;' 'LampStandby.shutdownInFlight() ? "power-off in progress" : !takeWakeSlot() ? "storm" : null;' "the Play 6 wake limit is back"
echo "cec wake mutants: $killed killed, $alive alive"
[ "$alive" -eq 0 ]
