#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the MT9681 side of Lumen HDR (vendors/<vendor>/modules/lumen-hdr-mt9681):
#  1. SupportRowsTest: assets/lumen_hdr/support.rows read by the Store module's own parser
#     (apps/modules/lumen-hdr Support.java) against real unit readings, every row's kernel module present with its hash;
#  2. guard_test.sh: the root guard on a fake root.
#   sh vendors/xgimi/modules/lumen-hdr-mt9681/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=$(cd "$HERE/../../../.." && pwd)
J=${JAVA_HOME:-}
[ -z "$J" ] && [ -x /usr/libexec/java_home ] && J=$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)
JAVAC=javac
JAVA=java
[ -n "$J" ] && JAVAC=$J/bin/javac && JAVA=$J/bin/java
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_hdr_rows.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
"$JAVAC" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$GSI/apps/modules/lumen-hdr/src/org/lumen/module/hdr/Support.java" \
  "$HERE/test/SupportRowsTest.java"
bad=0
"$JAVA" -cp "$OUT" org.lumen.module.hdr.SupportRowsTest "$HERE/assets/lumen_hdr" || bad=1
sh "$HERE/test/guard_test.sh" || bad=1
exit $bad
