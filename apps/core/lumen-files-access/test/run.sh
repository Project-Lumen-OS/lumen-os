#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-files-access host tests: sh apps/core/lumen-files-access/test/run.sh
# FilesAccessPolicyTest: who gets all files access and when.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_files_access.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/filesaccess/FilesAccessPolicy.java" "$HERE/test/FilesAccessPolicyTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.filesaccess.FilesAccessPolicyTest
echo "lumen-files-access: all green"
