#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutants of the vendor wake flag (CecWakeFlag, CecSettings, the wiring of every family): each must make
# test/wakeflag/run.sh fail. sh test/wakeflag/mutate.sh
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../../../.." && pwd)
T=$(mktemp -d "${TMPDIR:-/tmp}/cecwakeflagmut.XXXXXX")
: "${T:?}"
FILES="apps/core/lumen-cec/src/org/lumen/cec/CecWakeFlag.java
apps/core/lumen-cec/src/org/lumen/projector/cec/CecSettings.java
apps/LumenProjector/core/src/org/lumen/projector/cec/CecPolicy.java
apps/core/lumen-cec/src/org/lumen/projector/cec/CecVendorWake.java
apps/LumenProjector/core/src/org/lumen/projector/cec/CecFrameworkWake.java
apps/LumenProjector/core/src/org/lumen/projector/Play6App.java
apps/LumenProjector/host/activity/src/org/lumen/x50/projector/App.java
vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/Family.java
vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/Family.java
vendors/xgimi/hal/play6-hidl/src/org/lumen/projector/Family.java
vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50Cec.java
devices/g0130/hal/codes.tsv
devices/g0130/research/allowed.tsv
devices/g0082/hal/codes.tsv
devices/g0058/hal/codes.tsv"
i=0
for f in $FILES; do i=$((i + 1)); cp "$G/$f" "$T/$i"; done
restore() { i=0; for f in $FILES; do i=$((i + 1)); cp "$T/$i" "$G/$f"; done; }
trap 'restore; rm -rf "$T"' EXIT
sh "$HERE/run.sh" >/dev/null 2>&1 || { echo "test/wakeflag/run.sh is red without a mutant"; exit 2; }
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
    if sh "$HERE/run.sh" >/dev/null 2>&1; then alive=$((alive + 1)); echo "ALIVE $4"; else killed=$((killed + 1)); fi
}
R=apps/core/lumen-cec/src/org/lumen/cec/CecWakeFlag.java
mutant $R 'return master && wake;' 'return wake;' "HDMI-CEC off leaves the flag on (stock setCEC(false) writes off)"
mutant $R 'return master && wake;' 'return master;' "the wake row does not write the flag"
mutant $R 'if (master == null || wake == null) {' 'if (master == null) {' "an unknown wake row writes a guess"
mutant $R '            v.write(on);' '            v.write(true);' "follow always writes on"
mutant $R '        if (m.held()) return release(v, m, master, wake, log);
        return follow(v, master, wake, why, log);' '        if (m.held()) return release(v, m, master, wake, log);
        return false;' "the start writes nothing without a power off (the old once-per-unit sync)"
mutant $R '        if (m.held()) return release(v, m, master, wake, log);
        return follow' '        return follow' "the start leaves a power-off hold set"
mutant $R '        return follow(v, master, wake, why, log);
    }' '        follow(v, master, wake, why, log);
        return true;
    }' "a failed start write is not retried"
mutant $R '    public static boolean atStart(Vendor v, Marks m, Boolean master, Boolean wake, String why, List<String> log) {
        if (v == null) return false;' '    public static boolean atStart(Vendor v, Marks m, Boolean master, Boolean wake, String why, List<String> log) {
        if (v == null) return true;' "no vendor flag counts as written"
mutant $R '            v.write(false);' '            v.write(true);' "power off leaves the CEC wake armed (Q13)"
mutant $R '        m.setHeld(true);' '' "power off is not held (the start never puts the flag back)"
mutant $R 'if (v == null || !m.held()) return false;
        if (!follow(v, master, wake, "start after a power off", log)) return false;' 'if (v == null) return false;
        if (!follow(v, master, wake, "start after a power off", log)) return false;' "every start writes the flag (release without a hold)"
mutant $R '        m.setHeld(false);
        return true;
    }

    /*' '        return true;
    }

    /*' "the hold is never released"
mutant $R '        m.setHeld(false);
        m.setKept(null);' '        m.setKept(null);' "a page family's hold is never released"
mutant $R 'if (!follow(v, master, wake, "start after a power off", log)) return false;' 'follow(v, master, wake, "start after a power off", log);' "a failed release clears the hold"
mutant $R '            m.setKept(before);' '' "a page family's power off keeps no value"
mutant $R '        if (!m.held()) {
            Boolean before = null;' '        if (true) {
            Boolean before = null;' "a second shutdown broadcast keeps the held off"
mutant $R 'if (kept == null) return release(v, m, master, wake, log);' 'if (kept == null) return false;' "an unknown kept value is never released"
mutant $R '            v.write(kept);' '            v.write(true);' "a page family's off is lost over a power off"
mutant $R '        m.setKept(null);' '' "the kept value stays after its release"
mutant $R 'if (v == null || !m.held()) return false;
        Boolean kept = m.kept();' 'if (v == null) return false;
        Boolean kept = m.kept();' "a page family's start writes without a hold"
S=apps/core/lumen-cec/src/org/lumen/projector/cec/CecSettings.java
mutant $S '            followVendor(c, "HDMI-CEC " + (on ? "on" : "off"));' '' "the HDMI-CEC row does not write the flag"
mutant $S '            followVendor(c, "turn on with an HDMI device " + (on ? "on" : "off"));' '' "the wake row does not write the flag"
mutant $S 'CecWakeFlag.follow(v, masterOn(c), wakeOn(c), why, log);' 'CecWakeFlag.follow(v, true, wakeOn(c), why, log);' "follow ignores HDMI-CEC"
mutant $S 'done = CecWakeFlag.atStart(v, marks(c), masterOn(c), wakeOn(c), why, log);' 'done = CecWakeFlag.atStart(v, marks(c), true, true, why, log);' "the start ignores the rows"
mutant $S 'done = CecWakeFlag.atStart(v, marks(c), masterOn(c), wakeOn(c), why, log);' 'done = true;' "the start writes nothing"
mutant $S 'if (v == null) return true;
        if (sVendorByPage)' 'if (v == null) return false;
        if (sVendorByPage)' "no vendor flag is retried for ever"
mutant $S 'if (sVendorByPage) return !vendorWakeHeld(c) || releaseVendorWake(c);' '' "the page family is written from the switches at the start"
mutant $S 'if (sVendorByPage) return !vendorWakeHeld(c) || releaseVendorWake(c);' 'if (sVendorByPage) return true;' "the page family is not released at the start"
mutant $S 'CecWakeFlag.holdOff(v, marks(c), log);' '' "the power-off hold does nothing"
mutant $S 'CecWakeFlag.release(v, marks(c), masterOn(c), wakeOn(c), log);' '' "the release does nothing"
mutant $S '@Override public boolean held() { return p.getBoolean(K_VENDOR_HELD, false); }' '@Override public boolean held() { return false; }' "the hold mark is not read"
mutant $S 'if (v == null || sVendorByPage) return false;' 'if (v == null) return false;' "the page family gets a second writer (the switches)"
mutant $S 'if (sVendorByPage) CecWakeFlag.holdOffKeeping(v, marks(c), log);' 'if (false) CecWakeFlag.holdOffKeeping(v, marks(c), log);' "the page family's power off keeps no value"
mutant $S 'done = sVendorByPage ? CecWakeFlag.releaseKept(' 'done = false ? CecWakeFlag.releaseKept(' "the page family is released from the framework switches"
mutant $S '        sVendorByPage = true;' '        sVendorByPage = false;' "usePageVendorWake registers a follower"
mutant $S 'return k < 0 ? null : k == 1;' 'return null;' "the kept value is not read"
mutant $S 'return sVendor != null && marks(c).held();' 'return false;' "the hold is not seen at the start"
P=apps/LumenProjector/core/src/org/lumen/projector/cec/CecPolicy.java
mutant $P '        CecSettings.useVendorWake(org.lumen.projector.Family.cecVendorWake());' '' "Z9X / RS 20 / HB register no vendor flag"
mutant $P '            CecSettings.holdVendorWakeOff(sApp);' '' "Z9X / RS 20 / HB power off keeps the vendor flag (Q13)"
mutant $P 'sStarted = CecSettings.startVendorWake(sApp, "start of the projector app");' 'sStarted = true;' "Z9X / RS 20 / HB write no flag at the start (nor put it back after a power off)"
mutant $P '            startVendorWake();                              // only until' '            // only until' "no retry of the start write at a sleep"
V=apps/core/lumen-cec/src/org/lumen/projector/cec/CecVendorWake.java
mutant $V '                    CecSettings.holdVendorWakeOff(sApp);' '                    Log.i(TAG, "shutdown");' "Play 6 / X50 line power off keeps the vendor flag (Q13)"
mutant $V '                    sShutdown = true;' '' "a start retry undoes the power-off hold"
mutant $V 'if (sShutdown || sStarted) return;' 'if (sStarted) return;' "a start retry runs during the power off"
mutant $V 'if (w == Writer.PAGE) CecSettings.usePageVendorWake(v);' 'if (false) CecSettings.usePageVendorWake(v);' "the X50 line registered as a follower"
mutant $V 'if (m != null) m.addHdmiCecEnabledChangeListener(' 'if (false) m.addHdmiCecEnabledChangeListener(' "Play 6 does not follow the HDMI-CEC switch"
mutant $V 'boolean done = CecSettings.startVendorWake(sApp, "start, the framework' 'boolean done = true || CecSettings.startVendorWake(sApp, "start, the framework' "Play 6 does not follow the switches at a start"
mutant $V 'else if (sTries++ < RETRIES) sWorker.postDelayed(CecVendorWake::start, RETRY_MS);' '' "no retry while the vendor service is not up"
F=apps/LumenProjector/core/src/org/lumen/projector/cec/CecFrameworkWake.java
mutant $F 'Hal.addConnectedListener(CecVendorWake::again);' '' "Play 6: no retry after a reconnect"
mutant $F 'CecVendorWake.Writer.FRAMEWORK, "p6-cec"' 'CecVendorWake.Writer.PAGE, "p6-cec"' "Play 6 does not follow the framework switches"
mutant apps/LumenProjector/host/activity/src/org/lumen/x50/projector/App.java 'CecVendorWake.Writer.PAGE,' 'CecVendorWake.Writer.FRAMEWORK,' "the X50 line gets a second writer next to its stock page"
mutant vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50Cec.java 'return CecSequences.vendor(new Gmpf());' 'return null;' "the X50 line has no flag for the hold"
mutant apps/LumenProjector/core/src/org/lumen/projector/Play6App.java 'step("CecFrameworkWake.install", () -> org.lumen.projector.cec.CecFrameworkWake.install(app));' '' "Play 6 never installs the vendor flag"
mutant vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/Family.java 'return org.lumen.projector.cec.GmpfCecWake.INSTANCE;' 'return null;' "Z9X / RS 20 without the vendor flag"
mutant vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/Family.java 'return org.lumen.projector.cec.GmpfCecWake.INSTANCE;' 'return null;' "HB without the vendor flag"
mutant vendors/xgimi/hal/play6-hidl/src/org/lumen/projector/Family.java 'return org.lumen.projector.cec.Play6CecWake.INSTANCE;' 'return null;' "Play 6 without the vendor flag"
mutant vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50Cec.java '    @Override public void install(Context app) { }' '    @Override public void install(Context app) { org.lumen.projector.cec.CecSettings.useVendorWake(null); }' "the X50 driver registers a second writer"
mutant devices/g0130/hal/codes.tsv "$(printf 'TV_SET_CEC_WAKE_UP\t52\t')" "$(printf 'TV_SET_CEC_WAKE_UP\t51\t')" "HB writes another code"
mutant devices/g0130/research/allowed.tsv "$(printf 'GmTvManager\t52\tsetCecWakeUp')" "$(printf 'GmTvManager\t51\tsetCecWakeUp')" "HB allow row of another code"
mutant devices/g0082/hal/codes.tsv "$(printf 'GMPF_SET_CEC_WAKE_UP\t646\t')" "$(printf 'GMPF_SET_CEC_WAKE_UP\t644\t')" "Z9X writes another code"
mutant devices/g0058/hal/codes.tsv "$(printf 'GMPF_SET_CEC_WAKE_UP\t646\t')" "$(printf 'GMPF_SET_CEC_WAKE_UP\t644\t')" "Play 6 writes another code"
echo "cec wake flag mutants: $killed killed, $alive alive"
[ "$alive" = 0 ]
