#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# classes.sh TREE OUT: compile the sources of an app for a test that looks at the finished classes. OUT is a new directory and gets classes.dex.
# A package comes from ./gradlew app, this is only for sources that a test has changed.
set -eu
T=$(cd "${1:?a directory with sources}" && pwd)
O=${2:?a new directory}
SDK=${ANDROID_HOME:?the Android SDK, ./gradlew sdk brings it}
HJ=${HEADERS_JAR:?the header jar, ./gradlew fetchInputs -Pinputs=framework-headers brings it}
J=${JAVA_HOME:?a JDK 21}/bin
BT=$SDK/build-tools/36.0.0
AJ=$SDK/platforms/android-34/android.jar
mkdir -p "$O/gen" "$O/classes" "$O/dex"
"$BT/aapt2" compile --dir "$T/res" -o "$O/res.zip"
XP=$(grep -v '^#' "$T/R_EXTRA_PACKAGES" 2>/dev/null | grep . | tr '\n' ':' | sed 's/:$//' || true)
"$BT/aapt2" link -o "$O/base.apk" -I "$AJ" --manifest "$T/AndroidManifest.xml" --java "$O/gen" --min-sdk-version 34 --target-sdk-version 34 \
  ${XP:+--extra-packages "$XP"} "$O/res.zip"
find "$T/src" "$O/gen" -name '*.java' | LC_ALL=C sort | sed 's/.*/"&"/' > "$O/sources.txt"
"$J/javac" -encoding UTF-8 -nowarn -proc:none -source 17 -target 17 -Xlint:-options -cp "$HJ:$AJ" -d "$O/classes" "@$O/sources.txt"
find "$O/classes" -name '*.class' | LC_ALL=C sort > "$O/classes.txt"
# the header jar has a name without an ending, which d8 does not take
ln -sf "$HJ" "$O/headers.jar"
"$J/java" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --min-api 34 --lib "$AJ" --classpath "$O/headers.jar" --output "$O/dex" "@$O/classes.txt"
mv "$O/dex/classes.dex" "$O/classes.dex"
