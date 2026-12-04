#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-ui host tests: sh apps/core/lumen-ui/test/run.sh
#  gen_theme --check: Theme.java, Curves.java, Palette.java and apps/core/lumen-ui/share/tokens.xml are what
#  tools/theme/tokens.json gives;
#  tools/theme/test/theme_test.py: the generator, the raw value scanner and the ratchet check (their mutants:
#  tools/theme/test/mutate.py).
#  ThemeApiTest: the theme API is plain Java, every token of its kind and range, text roles, the alpha ladders, text
#  that follows the user's text size (Ui.textSp, and the screens that sized text in sp before the theme use it).
#  ThemeTest: the theme choice (Светлая default, Тёмная, Авто by sunrise and sunset), WCAG AA (4.5:1) of every text
#  pair, colour helpers.
#  ThemeFadeTest: the live theme cross fade (ThemeFollow rules with a recording screen) and the wiring of every screen
#  that follows the theme through ThemeFade.
#  ToastRuleTest: where a notice is drawn (the system's toast or the overlay card of an app that is not the system
#  uid), its time and window, the wiring of TvFocus.toast and ToastCard, and the system window of the power curtain
#  (Overlays.system). Mutants: test/mutate.py.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=$(cd "$HERE/../../.." && pwd)
if [ -z "${JAVA_HOME:-}" ]; then JAVA_HOME=$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17); fi
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_ui.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
S="$HERE/src/org/lumen/ui"
python3 "$GSI/tools/theme/gen_theme.py" --check --root "$GSI"
python3 -B "$GSI/tools/theme/test/theme_test.py" > "$OUT/theme_test.log" 2>&1 || { cat "$OUT/theme_test.log"; exit 1; }
tail -1 "$OUT/theme_test.log"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$S/SolarCalc.java" "$S/ThemeMode.java" "$S/ThemeRule.java" "$S/Palette.java" "$HERE/test/ThemeTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.ui.ThemeTest "$GSI/apps/core/lumen-ui/share/tokens.xml"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" -cp "$OUT" \
  "$S/ThemeFollow.java" "$GSI/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java" "$HERE/test/ThemeFadeTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.ui.ThemeFadeTest "$GSI"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" -cp "$OUT" "$S/ToastRule.java" "$S/theme/OverlayRule.java" \
  "$HERE/test/ToastRuleTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.ui.ToastRuleTest "$GSI"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" -cp "$OUT" "$S/Grid.java" "$S/theme/"Theme*.java \
  "$S/theme/TextStyle.java" "$HERE/test/ThemeApiTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.ui.theme.ThemeApiTest "$GSI"
