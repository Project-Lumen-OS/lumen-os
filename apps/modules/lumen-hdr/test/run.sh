#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen HDR Store module host test (apps/modules/lumen-hdr): AppTest, the pure-Java part (adb wire format and key, the
# client against a scripted adbd, the support table grammar, the guard files, the loader's steps on a scripted unit).
# The real table and the guard are tested by the vendor module that gives them (assemble_app.py --modules of the
# recipe names it). JDK 17+ (JAVA_HOME, else java_home on a Mac, else javac on PATH).
#   sh apps/modules/lumen-hdr/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
J=${JAVA_HOME:-}
[ -z "$J" ] && [ -x /usr/libexec/java_home ] && J=$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)
JAVAC=javac
JAVA=java
[ -n "$J" ] && JAVAC=$J/bin/javac && JAVA=$J/bin/java
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_hdr_app.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
S=$HERE/src/org/lumen/module/hdr
"$JAVAC" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$S/AdbProtocol.java" "$S/AdbKey.java" "$S/AdbClient.java" \
  "$S/Support.java" "$S/GuardLink.java" "$S/Loader.java" "$HERE/test/AppTest.java"
"$JAVA" -cp "$OUT" org.lumen.module.hdr.AppTest "$HERE/test/fixtures"
