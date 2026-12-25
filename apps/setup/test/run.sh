#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Setup fast host tests (no device, no emulator): the 2.0 flow (test/flow: step order, step counter, the remote
# step's 60 s not found, Wi-Fi list states and the row each state focuses, the language order, the QR grid, the kept
# wrong password, the install offer gate, icons and colours from the shared modules).
#   sh apps/setup/test/run.sh        (JAVA_HOME, ANDROID_SDK)
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}
AJ=${ANDROID_SDK:-${ANDROID_HOME:?the Android SDK, ./gradlew sdk brings it}}/platforms/android-34/android.jar
HJ=${HEADERS_JAR:-$G/apps/sdk/framework-full-headers.jar}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
RC=0
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" -cp "$HJ:$AJ" \
  "$HERE/src/org/lumen/setup/Progress.java" "$HERE/src/org/lumen/setup/RemoteSearch.java" \
  "$HERE/src/org/lumen/setup/net/ListState.java" "$HERE/src/org/lumen/setup/InstallOffer.java" \
  "$HERE/src/org/lumen/setup/Langs.java" "$G/apps/core/lumen-qr/src/org/lumen/qr/QrCode.java" \
  "$HERE/src/org/lumen/setup/ThemeChoice.java" "$G/apps/core/lumen-ui/src/org/lumen/ui/ThemeMode.java" \
  "$G/apps/core/lumen-qr/src/org/lumen/qr/QrView.java" \
  "$HERE/test/flow/FlowTest.java" 2>&1 | grep -v "^Note:" || true
"$JAVA_HOME/bin/java" -Dsetup.dir="$HERE" -cp "$OUT:$AJ:$HJ" org.lumen.setup.FlowTest || RC=1
exit $RC
