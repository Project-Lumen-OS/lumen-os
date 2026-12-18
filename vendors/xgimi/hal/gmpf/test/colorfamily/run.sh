#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Core's colour space control of the gmpf families (panel/FamilyColorSpace, Core API 12, the Auto colour space
# module; the Z9X, every RS 20 and the three HB): the token table (plain Java: ColorSpaceTokens) against the vendor's
# numbering and the menu's gamut tokens, and the wiring (the control writes through the family's refusal rules and reads
# the page's own calls, the family hands it to Core, no toast). In the repository it reads both families' Family.java and
# the core's ProPicture, in an assembled app (tools/devices/test_build.sh) the app's own.
#   sh vendors/xgimi/hal/gmpf/test/colorfamily/run.sh
set -eu
T=$(cd "$(dirname "$0")" && pwd)
P=$(cd "$T/../.." && pwd)/src/org/lumen/projector
if [ -f "$P/Family.java" ]; then
  PRO=$P/panel/ProPicture.java; FAMILIES=$P/Family.java
else
  G=${LUMEN_GSI:-$(cd "$T/../../../../../.." && pwd)}
  PRO=$G/apps/LumenProjector/core/src/org/lumen/projector/panel/ProPicture.java
  FAMILIES="$G/vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/Family.java $G/vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/Family.java"
fi
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/colorfam.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$P/hal/ColorSpace.java" "$P/panel/ColorSpaceTokens.java" "$T/ColorSpaceTokensTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.panel.ColorSpaceTokensTest
C=$P/panel/FamilyColorSpace.java
M=$P/GmpfModules.java
bad=0
chk() { # what, file, text
  grep -qF -- "$3" "$2" || { echo "FAIL $1"; bad=1; }
}
# the page's order is the table's order (the module's tokens and the page's rows are the same five)
chk "ProPicture order starts with Native" "$PRO" "ColorSpace.NATIVE,"
chk "ProPicture reads 111 with the source and the picture mode" "$PRO" "g.getColorSpaceRaw(source, mode)"
chk "FamilyColorSpace reads 111 with the page's source rule" "$C" "g.getColorSpaceRaw(source(src), pm)"
chk "FamilyColorSpace asks the family's refusal rules before 112" "$C" "Family.proColorSpaceRefusal(g, g2, g.getPictureModeRaw())"
chk "FamilyColorSpace keeps the dynamic black the page keeps after 112" "$C" "Family.afterColorSpace(g, g2);"
chk "Core switchability uses the stock Boost-step rule" "$C" "return Hal.readNow((g, g2) -> !boostRefused(g2));"
chk "the shared rule skips the lens read where stock has no Boost step" "$C" 'BoostRules.refusesColorSpace(step ? g2.isBoost() : null, step)'
chk "the family hands Core the control before LumenCore.start" "$M" "org.lumen.projector.panel.FamilyColorSpace.install()"
for f in $FAMILIES; do
  chk "$f: the stock Boost-step capability" "$f" "GmpfFeatureList.boostStepForModel(sModel)"
  # Match the Core method alone, not the manual method above it.
  sed -n '/public static String proColorSpaceRefusal(/,/^    }/p' "$f" > "$OUT/refusal"
  chk "$f: the Core write uses the shared Boost rule" "$OUT/refusal" 'FamilyColorSpace.boostRefused(g2)'
  sed -n '/public static void proColorSpace(/,/^    }/p' "$f" > "$OUT/manual"
  chk "$f: the manual write uses the shared Boost rule" "$OUT/manual" 'FamilyColorSpace.boostRefused(g2)'
  chk "$f: the refusal rules" "$f" "public static String proColorSpaceRefusal("
  chk "$f: the dynamic black after 112" "$f" "public static void afterColorSpace("
  chk "$f: the receiver's pace" "$f" "public static final long COLOR_SPACE_RECEIVER_MS"
done
if grep -n 'Notify.show\|RuleNotes.show' "$C"; then echo "FAIL FamilyColorSpace shows a toast (a module's write is silent)"; bad=1; fi
[ "$bad" = 0 ] && echo "ok   colour space control wiring"
exit $bad
