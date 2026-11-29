#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutants of cec/WakeRules against the wake replay: every one must make test/cecwake/run.sh fail.
# sh test/cecwake/mutate.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
W=$HERE/src/org/lumen/projector/cec/WakeRules.java
T=$(mktemp -d "${TMPDIR:-/tmp}/cecwakemut.XXXXXX")
: "${T:?}"
cp "$W" "$T/WakeRules.java.orig"
trap 'cp "$T/WakeRules.java.orig" "$W"; rm -rf "$T"' EXIT
killed=0; alive=0
mutant() {
    cp "$T/WakeRules.java.orig" "$W"
    python3 - "$W" "$1" "$2" <<'EOF'
import sys
p, old, new = sys.argv[1:]
t = open(p).read()
assert t.count(old) == 1, "mutant anchor not unique: " + old
open(p, "w").write(t.replace(old, new))
EOF
    if sh "$HERE/test/cecwake/run.sh" >/dev/null 2>&1; then alive=$((alive + 1)); echo "ALIVE $3"; else killed=$((killed + 1)); fi
}
mutant 'return !androidWoke;' 'return true;' "app request after every wake"
mutant 'return !androidWoke;' 'return false;' "no app request after the standby exit"
# the wake reason (HB beta30: a silent helper made every remote wake a CEC wake)
mutant 'if (!armed || now == null || !now.toLowerCase(Locale.ROOT).contains("cec")) return null;' \
       'if (now == null) return armed ? "PM51 unknown (wake reason helper did not answer)" : null; if (!armed || !now.toLowerCase(Locale.ROOT).contains("cec")) return null;' \
       "a silent helper after an armed sleep is a CEC wake (the HB beta30 bug)"
mutant 'if (!armed || now == null ||' 'if (now == null ||' "an unarmed sleep ends in a CEC wake"
mutant '.contains("cec")) return null;' '.contains("")) return null;' "every named wake is a CEC wake"
mutant 'return "PM51 " + now + (now.equals(before)' 'if (now.equals(before)) return null; return "PM51 " + now + (now.equals(before)' "a second CEC wake in a row is the user's"
mutant 'if (!rc.isFile()) return false;' 'if (!rc.isFile()) return true;' "no init file counts as a helper"
mutant 'return script != null && new File(root + script).isFile();' 'return script != null;' "the script path the rc runs is not checked"
mutant 'WAKE_HELPER_SERVICE.equals(w[1]) &&' '' "any sh service is the helper"
mutant '"/system/bin/sh".equals(w[2])' 'true' "the service shape is not checked"
# CecPolicy's wiring around WakeRules (run.sh checks its lines)
P=$HERE/src/org/lumen/projector/cec/CecPolicy.java
cp "$P" "$T/CecPolicy.java.orig"
trap 'cp "$T/WakeRules.java.orig" "$W"; cp "$T/CecPolicy.java.orig" "$P"; rm -rf "$T"' EXIT
cp "$T/WakeRules.java.orig" "$W"
pmutant() {
    cp "$T/CecPolicy.java.orig" "$P"
    python3 - "$P" "$1" "$2" <<'EOF'
import sys
p, old, new = sys.argv[1:]
t = open(p).read()
assert t.count(old) == 1, "mutant anchor not unique: " + old
open(p, "w").write(t.replace(old, new))
EOF
    if sh "$HERE/test/cecwake/run.sh" >/dev/null 2>&1; then alive=$((alive + 1)); echo "ALIVE $3"; else killed=$((killed + 1)); fi
    cp "$T/CecPolicy.java.orig" "$P"
}
pmutant 'String now = helper ? queryPmWakeName() : null;' 'String now = queryPmWakeName();' "the helper is asked although the image has none"
pmutant 'sPmNameAtOff = wakeHelper() ? queryPmWakeName() : null;' 'sPmNameAtOff = queryPmWakeName();' "the sleep waits for a helper the image lacks"
pmutant 'if (lampOn == null || !sArmedAtSleep || !wakeHelper()) return false;' 'if (lampOn == null || !sArmedAtSleep) return false;' "the lamp waits for a verdict nothing can give"
pmutant 'String src = WakeRules.cecWake(sArmedAtSleep, before, now);' 'String src = now == null && sArmedAtSleep ? "PM51 unknown (wake reason helper did not answer)" : WakeRules.cecWake(sArmedAtSleep, before, now);' "CecPolicy turns a silent helper into a CEC wake"
pmutant 'if (NightGuard.off(CecSettings.nightChoice(sApp))) return false;   // stock: the lamp at once' '' "the lamp waits for a verdict with the night guard off"
pmutant 'if (!Boolean.TRUE.equals(CecSettings.wakeOn(sApp))) return "turn on with an HDMI device is off";' 'if (!Boolean.TRUE.equals(CecSettings.wakeOn(sApp))) return "turn on with an HDMI device is off"; if (sCecWakeAt > 0) StandbyController.enter(sApp, "cec_unattended");' "an automatic sleep after a CEC wake is back"
# the night guard (lumen-cec NightGuard): the same replay must fail
N=$HERE/../../core/lumen-cec/src/org/lumen/projector/cec/NightGuard.java
cp "$N" "$T/NightGuard.java.orig"
trap 'cp "$T/WakeRules.java.orig" "$W"; cp "$T/CecPolicy.java.orig" "$P"; cp "$T/NightGuard.java.orig" "$N"; rm -rf "$T"' EXIT
nmutant() {
    cp "$T/NightGuard.java.orig" "$N"
    python3 - "$N" "$1" "$2" <<'EOF'
import sys
p, old, new = sys.argv[1:]
t = open(p).read()
assert t.count(old) == 1, "mutant anchor not unique: " + old
open(p, "w").write(t.replace(old, new))
EOF
    if sh "$HERE/test/cecwake/run.sh" >/dev/null 2>&1; then alive=$((alive + 1)); echo "ALIVE $3"; else killed=$((killed + 1)); fi
    cp "$T/NightGuard.java.orig" "$N"
}
nmutant 'public static final int DEFAULT = 0;' 'public static final int DEFAULT = 4;' "old default 01:00-07:00"
nmutant 'return stored != null && stored >= 0 && stored < CHOICES.length ? stored : DEFAULT;' 'return DEFAULT;' "a stored choice ignored"
nmutant 'if (r[0] < 0) return false;' '' "off refuses"
nmutant 'return CHOICES[choice(i)][0] < 0;' 'return false;' "the night guard never reads as off"
nmutant 'return CHOICES[choice(i)][0] < 0;' 'return CHOICES[i < 0 ? 0 : i % CHOICES.length][0] < 0 && i < CHOICES.length;' "a nonsense choice is not clamped"
nmutant '(hourOfDay >= r[0] && hourOfDay < r[1])' '(hourOfDay >= r[0] && hourOfDay <= r[1])' "end hour included"
nmutant '(hourOfDay >= r[0] || hourOfDay < r[1])' '(hourOfDay >= r[0] && hourOfDay < r[1])' "midnight span"
F=$HERE/src/org/lumen/projector/cec/CecFrameworkWake.java
cp "$F" "$T/CecFrameworkWake.java.orig"
trap 'cp "$T/WakeRules.java.orig" "$W"; cp "$T/CecPolicy.java.orig" "$P"; cp "$T/NightGuard.java.orig" "$N"; cp "$T/CecFrameworkWake.java.orig" "$F"; rm -rf "$T"' EXIT
python3 -c '
import sys
p = sys.argv[1]
t = open(p).read()
old = "LampStandby.shutdownInFlight() ? \"power-off in progress\" : null;"
assert t.count(old) == 1
open(p, "w").write(t.replace(old, "LampStandby.shutdownInFlight() ? \"power-off in progress\" : !takeWakeSlot() ? \"storm\" : null;"))
' "$F"
if sh "$HERE/test/cecwake/run.sh" >/dev/null 2>&1; then alive=$((alive + 1)); echo "ALIVE the Play 6 wake limit is back"; else killed=$((killed + 1)); fi
cp "$T/CecFrameworkWake.java.orig" "$F"
echo "cec wake mutants: $killed killed, $alive alive"
[ "$alive" -eq 0 ]
