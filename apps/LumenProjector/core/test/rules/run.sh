#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Stock Z9X refusal rules and wire mappings of the quick panel (panel/PanelRules is plain Java) and the Z9X rows of
# the shared picture settings rule (HidlMenuRules over lumen-menu): sh test/rules/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/panel/PanelRules.java" "$HERE/src/org/lumen/projector/panel/RefusalReason.java" "$HERE/src/org/lumen/projector/panel/KstGameLock.java" \
  "$HERE/src/org/lumen/projector/panel/Lamp3d.java" "$HERE/test/rules/PanelRulesTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.panel.PanelRulesTest
# the rows of the stock picture settings pages through the shared PictureSettingsRule (HidlMenuRules.blocked)
# lumen-menu: merged into an assembled tree (src/org/lumen/menu), else the module next to this app
M="$HERE/src/org/lumen"
[ -d "$M/menu" ] || M="$HERE/../../core/lumen-menu/src/org/lumen"
P="$HERE/src/org/lumen/projector/panel"
mkdir -p "$OUT/z"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/z" "$M"/menu/*.java "$M"/menu/utils/*.java \
  "$HERE/../../../vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/panel/HidlMenuRules.java" "$HERE/src/org/lumen/projector/geometry/Placement.java" "$P/PanelRules.java" "$P/RefusalReason.java" "$P/ColorTempRule.java" "$P/Lamp3d.java" \
  "$P/KstGameLock.java" "$M/projector/panel/SoundState.java" "$HERE/test/rules/Z9xPictureSettingsTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/z" org.lumen.projector.panel.Z9xPictureSettingsTest
# the closed look of those rows (ProjectorFeatures.locked): the adapter hands the menu the same rule on its last read
# HidlFeatures lives in the XGIMI HIDL vendor layer (One projector app, step 1b), next to HidlMenuRules
V="$HERE/../../../vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/panel"
grep -qxF '    @Override public Note locked(FeatureId f, MenuState now) { return HidlMenuRules.locked(f, last); }' "$V/HidlFeatures.java" \
  || { echo "FAIL locked look: HidlFeatures does not draw the picture settings rows closed from HidlMenuRules.locked"; exit 1; }
echo "ok   locked look: HidlFeatures.locked = HidlMenuRules.locked on the last read"
