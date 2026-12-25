#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Home while the Lumen OS installer writes its final install (2026-11-11): no key, the installer's locked
# screen comes back at once. sh test/install/run.sh (plain JDK, no R.java)
# InstallGuardTest: the rule and the hand-back gap.
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
AJ=${ANDROID_SDK:-$HOME/Library/Android/sdk}/platforms/android-34/android.jar
HJ=${HEADERS_JAR:-$ROOT/apps/sdk/framework-full-headers.jar}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -cp "$HJ:$AJ" -d "$OUT" \
  "$HERE/src/org/lumen/home/InstallGuard.java" "$HERE/test/install/InstallGuardTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT:$HJ:$AJ" org.lumen.home.InstallGuardTest
