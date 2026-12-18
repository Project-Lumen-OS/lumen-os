#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# ClipGuard module host test (apps/modules/clipguard): the DBLE model and the loop without Android.
#   sh apps/modules/clipguard/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/clipguard.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
S=$HERE/src/org/lumen/module/clipguard
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$S/DbleModel.java" "$S/SceneRules.java" "$S/Guard.java" "$HERE/test/ClipGuardTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.module.clipguard.ClipGuardTest
# the Android side the host cannot run, read from the sources: once a second the loop reads the signal's frame rate and
# the projector's DBLE strength again; on a per-frame Core it waits for Core's next frame instead of a 16 ms sleep; the
# screen scrolls; the help says the module switches DBLE and does not change the picture
B=$(sed -n '/now - loaded >= RELOAD_MS) {/,/loaded = now;/p' "$S/GuardService.java")
bad=0
printf '%s\n' "$B" | grep -q 'g.signal(core.refreshHz());' || { echo "FAIL GuardService: the frame rate is not read again every second"; bad=1; }
printf '%s\n' "$B" | grep -q 'g.strength(core.dbleLevel());' || { echo "FAIL GuardService: the DBLE strength is not read again every second"; bad=1; }
grep -q 'if (!g.fresh()) Thread.sleep(FRAME_TICK_MS);' "$S/GuardService.java" || { echo "FAIL GuardService: the per-frame loop sleeps instead of waiting for Core's frame"; bad=1; }
grep -q 'scroll.addView(col);' "$S/SettingsActivity.java" && grep -q 'setContentView(scroll);' "$S/SettingsActivity.java" \
  || { echo "FAIL SettingsActivity: the column is not in a ScrollView"; bad=1; }
grep -q 'does not change the picture' "$HERE/res/values/strings.xml" && grep -q 'Картинку он не меняет' "$HERE/res/values-ru/strings.xml" \
  || { echo "FAIL strings: the help does not say that ClipGuard leaves the picture alone"; bad=1; }
grep -q 'GuardService.switchTo(this, checked)' "$S/SettingsActivity.java" && grep -q 'adv.setVisibility(View.GONE);' "$S/SettingsActivity.java" \
  || { echo "FAIL SettingsActivity: no one switch to start, or Advanced settings shown from the start"; bad=1; }
grep -q 'if (!on) e.putBoolean(GATE, false).putBoolean(HOLD, false);' "$S/GuardService.java" \
  || { echo "FAIL GuardService: the switch off leaves a scene rule running"; bad=1; }
grep -q 'ClipGuard needs DBLE on\|needs DBLE on' "$HERE/res/values/strings.xml" \
  || { echo "FAIL strings: the screen does not say ClipGuard needs DBLE on"; bad=1; }
[ $bad = 0 ] && echo "ok   ClipGuard Android side: signal and DBLE strength every second, frame waits, scrolling screen, one switch, honest help"
exit $bad
