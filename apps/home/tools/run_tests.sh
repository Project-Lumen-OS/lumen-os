#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Home JVM tests (SPEC T12 IntentGuard; 1.0.1: hero art layout,
# UI modes 1080p / 2K / 4K; the files code moved to apps/files with its tests)
# on the Mac JDK; android.jar only to link.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
AJ=${ANDROID_SDK:-$HOME/Library/Android/sdk}/platforms/android-34/android.jar
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
HJ=$HERE/../sdk/framework-full-headers.jar
[ -f "$HERE/build/gen/org/lumen/home/R.java" ] || { echo "build the APK first (needs build/gen/R.java)"; exit 2; }
# -sourcepath pulls in only what the tested classes reference; runtime never calls an android.jar stub
# the sources as Home's recipe assembles them (apps/home/app.layers: its modules and shared files), so a test
# links against exactly what the APK is built from
(cd "$HERE/../.." && python3 -B tools/devices/assemble_app.py apps/home/app.layers --out "$OUT/tree" --quiet)
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" -cp "$HJ:$AJ" \
  -sourcepath "$OUT/tree/src:$HERE/build/gen" "$HERE"/test/org/lumen/home/data/*.java \
  "$HERE"/test/org/lumen/home/sky/*.java > "$OUT/javac.log" 2>&1 || { grep -v "^Note:" "$OUT/javac.log"; exit 1; }
rm -rf "$OUT/tree"
"$JAVA_HOME/bin/java" -Dhome.dir="$HERE" -cp "$OUT:$AJ:$HJ" org.lumen.home.data.AllTests
# screensaver one-shot decisions (1.0.1)
"$JAVA_HOME/bin/java" -cp "$OUT:$HJ:$AJ" org.lumen.home.sky.DreamDefaultTest
# the sky's bitmaps at 1080p / 2K / 4K (1.0.1); android.jar first: verifying SkyRenderer loads
# android.graphics classes, which the header jar has without code
"$JAVA_HOME/bin/java" -cp "$OUT:$AJ:$HJ" org.lumen.home.sky.SkySizeTest
# living sky (org.lumen.home.sky: SolarCalc + SkyLook, plain JDK, no R.java)
sh "$HERE/test/sky/run.sh"
# Home 2.0 rules (rows, Continue texts, app order, D-pad map; plain JDK)
sh "$HERE/test/home2/run.sh"
# the showcase: watchable titles only, which app Смотреть opens, search relevance (plain JDK, no R.java)
sh "$HERE/test/watch/run.sh"
# the Lumen OS installer's final install: Home takes no key and hands the screen back (InstallGuard; plain JDK, no R.java)
sh "$HERE/test/install/run.sh"
# the tabs (Home, Apps on every model, no Projector tab) and the Apps tab (each app once; plain JDK, no R.java)
# Google Play without a Google account: the Google sign-in first (PlayGate; plain JDK, no R.java)
sh "$HERE/test/play/run.sh"
# Home's own requests under "No contact with Lumen servers": the Gallery's photos and the art of every card go over the one
# request of apps/core/lumen-download, a redirect is followed by hand and the switch is asked before every hop (plain JDK)
sh "$HERE/test/net/run.sh"
# Customize Home's side panel: whose OK press it is, the focus kept by tag, the fix's wiring (plain JDK, no R.java)
sh "$HERE/test/panel/run.sh"
bash "$HERE/../../tools/gradle/run_module.sh" home     # the photo screensavers (JUnit 5, test/build.gradle.kts)
# the key walk on an emulator (test/ui: Customize Home, folders, hidden apps, held OK), when one is given
if [ -n "${HOME_UI_SERIAL:-}" ] && [ -n "${HOME_UI_APK:-}" ]; then sh "$HERE/test/ui/run.sh" "$HOME_UI_SERIAL" "$HOME_UI_APK"
else echo "SKIP test/ui: set HOME_UI_SERIAL (an emulator) and HOME_UI_APK (the built Home APK) to run the key walk"; fi
# the weather city search: Latin and Cyrillic names on any UI language, no IP location (CitySearch; plain JDK, no R.java)
sh "$HERE/test/weather/run.sh"
# mouse and touch: a tap focuses the item under it and presses OK (TapGesture, Hit; plain JDK, no R.java)
