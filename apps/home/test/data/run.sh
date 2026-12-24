#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The rules of Home that need its resources by name: the picture behind the top row, which links it opens, the tiles, the ports, the posters
# (org.lumen.home.data), the one-time choice of the screensaver and the size of the sky's bitmaps (org.lumen.home.sky).
# Plain Java on the sources as the recipe of Home puts them together. The Android SDK gives the class R and android.jar.
#   sh apps/home/test/data/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
SDK=${ANDROID_HOME:?the Android SDK, ./gradlew sdk brings it}
HJ=${HEADERS_JAR:?the header jar, ./gradlew fetchInputs -Pinputs=framework-headers brings it}
AJ=$SDK/platforms/android-34/android.jar
J=${JAVA_HOME:?a JDK 21}/bin
OUT=$(mktemp -d "${TMPDIR:-/tmp}/home_data.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
T=$OUT/tree
sh "$G/tools/apps/app" tree - LumenHome "$T"
mkdir -p "$OUT/gen" "$OUT/c"
"$SDK/build-tools/36.0.0/aapt2" compile --dir "$T/res" -o "$OUT/res.zip"
"$SDK/build-tools/36.0.0/aapt2" link -o "$OUT/base.apk" -I "$AJ" --manifest "$T/AndroidManifest.xml" --java "$OUT/gen" \
  --min-sdk-version 34 --target-sdk-version 34 --extra-packages "$(grep -v '^#' "$T/R_EXTRA_PACKAGES" | grep . | tr '\n' ':' | sed 's/:$//')" "$OUT/res.zip"
"$J/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/c" -cp "$HJ:$AJ" -sourcepath "$T/src:$OUT/gen" \
  "$HERE"/org/lumen/home/data/*.java "$HERE"/org/lumen/home/sky/*.java > "$OUT/javac.log" 2>&1 || { grep -v "^Note:" "$OUT/javac.log"; exit 1; }
"$J/java" -Dhome.dir="$HERE/.." -cp "$OUT/c:$AJ:$HJ" org.lumen.home.data.AllTests
"$J/java" -cp "$OUT/c:$HJ:$AJ" org.lumen.home.sky.DreamDefaultTest
# android.jar first: SkyRenderer loads classes of android.graphics, which the header jar has without code
"$J/java" -cp "$OUT/c:$AJ:$HJ" org.lumen.home.sky.SkySizeTest
