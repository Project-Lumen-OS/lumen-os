#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# LumenTvInput host tests: BackKey (BACK on the viewer leaves the input as stock unless the HDMI option "Exit HDMI with
# the Back button" is off, only at the UP of a press the viewer saw), HdmiFocus (the stock player's audio focus), PlugSwitch (no automatic switch while an HDMI
# picture is on screen, stock XRMService), PlugTip (the stock switch tip: 3 s, Back / HOME / signal out cancel), Route (one routing call per session that becomes main, replay of a user report), ExitSelect (when the TV takes the active source back after an HDMI session: at once when
# the session ends because the projector goes to sleep, as stock) and BootWindow (when the source chosen for power-on
# opens after a boot, the settle window of the plug and CEC switches) over recorded boots (test/boot_*.tsv), PortRule
# (the one HDMI port state and name every app shows: +5V, a CEC device on the port with an ARC soundbar, or a picture;
# a tester's X50 and HB ports as read on 2026-11-30), plus the wiring of HdmiSession, HdmiWatcher and PortState:
#   sh apps/tvinput/test/run.sh
# Targeted mutants of the boot window: python3 apps/tvinput/test/mutate.py
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../.." && pwd)
S=$HERE/../src/org/lumen/tvinput
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/tvinput.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$S/ExitSelect.java" "$HERE/ExitSelectTest.java" \
  "$S/BootWindow.java" "$HERE/BootWindowTest.java" "$S/Route.java" "$HERE/RouteTest.java" \
  "$S/HdmiFocus.java" "$HERE/HdmiFocusTest.java" "$S/PlugSwitch.java" "$HERE/PlugSwitchTest.java" \
  "$S/PlugTip.java" "$HERE/PlugTipTest.java" "$S/BackKey.java" "$HERE/BackKeyTest.java" "$S/PortRule.java" "$HERE/PortRuleTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.tvinput.ExitSelectTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.tvinput.RouteTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.tvinput.HdmiFocusTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.tvinput.PlugSwitchTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.tvinput.PlugTipTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.tvinput.BackKeyTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.tvinput.BootWindowTest "$HERE"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.tvinput.PortRuleTest
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE"/stubs/android/content/*.java "$HERE/stubs/org/lumen/tvinput/HdmiInputs.java" \
  "$S/Prefs.java" "$S/BootSource.java" "$HERE/BootSourceTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.tvinput.BootSourceTest
# wiring: the session asks ExitSelect, with the power state
grep -qF 'ExitSelect.delayMs(interactive, Prefs.get(mContext, Prefs.CEC_CONTROL),' "$S/HdmiSession.java" || { echo "FAIL wiring: HdmiSession does not ask ExitSelect"; exit 1; }
grep -qF 'isInteractive()' "$S/HdmiSession.java" || { echo "FAIL wiring: HdmiSession does not read the power state"; exit 1; }
echo "ExitSelect wiring: OK"
# wiring of HdmiWatcher: each line FILE<TAB>TEXT must be found (fixed string) in FILE; FILE<TAB>!TEXT must not be in FILE
fail=0
while IFS='	' read -r f t; do
  case "$f" in ''|'#'*) continue ;; esac
  case "$t" in
    !*) if grep -qF -- "${t#!}" "$G/$f"; then echo "FAIL wiring: $f still has: ${t#!}"; fail=1; fi ;;
    *) if ! grep -qF -- "$t" "$G/$f"; then echo "FAIL wiring: $f lacks: $t"; fail=1; fi ;;
  esac
done < "$HERE/wiring.tsv"
[ "$fail" = 0 ] || exit 1
echo "BootWindow wiring: OK"
