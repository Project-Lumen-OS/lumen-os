#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Home and Google Play without a Google account (PlayGate): Play's TV build crashes then on a projector that is
# not Play Protect certified ("GMS compliance not supported on this form factor"), so Home opens the Google sign-in
# first. sh test/play/run.sh (plain JDK, no R.java)
# PlayGateTest: the rule. That the manifest asks for the permission is a case of test/layout. The build of the image allows
# every privileged permission that a manifest of ours asks for.
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
AJ=${ANDROID_SDK:-$HOME/Library/Android/sdk}/platforms/android-34/android.jar
HJ=${HEADERS_JAR:-$ROOT/apps/sdk/framework-full-headers.jar}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -cp "$HJ:$AJ" -d "$OUT" \
  "$HERE/src/org/lumen/home/PlayGate.java" "$HERE/test/play/PlayGateTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT:$HJ:$AJ" org.lumen.home.PlayGateTest
echo "home play gate: ok"
