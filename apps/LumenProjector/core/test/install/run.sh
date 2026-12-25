#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS installer, final install (2026-11-11): while it writes, KeyReceiver ignores every global key (quick
# panel, game menu, source chooser, assistant, screensaver, app keys, power), so nothing opens over the installer's
# locked screen. sh test/install/run.sh
# InstallGuardTest: the rule (a trial and the state "installing", nothing else).
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
HJ=${HEADERS_JAR:-$ROOT/apps/sdk/framework-full-headers.jar}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
SRC="$HERE/src/org/lumen/projector"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -cp "$HJ" -d "$OUT" \
  "$SRC/sys/InstallGuard.java" "$HERE/test/install/InstallGuardTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT:$HJ" org.lumen.projector.sys.InstallGuardTest
echo "install guard: ok"
