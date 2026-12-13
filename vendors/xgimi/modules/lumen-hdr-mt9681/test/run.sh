#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the MT9681 side of Lumen HDR (vendors/<vendor>/modules/lumen-hdr-mt9681):
#  1. SupportRowsTest: assets/lumen_hdr/support.rows read by the Store module's own parser
#     (apps/modules/lumen-hdr Support.java) against real unit readings, every row's kernel module present with its hash;
#  2. KmodRowsTest: assets/lumen_kmod/kmod.rows against the Store module's KmodLoader (the module it names, its file and
#     sha256, the parameters KmodLoader asks Core to set in the same order, the hub's stage and API);
#  3. kernel/test/client_test.sh: the kernel hub client's handler as the hub's picture binding calls it;
#  4. guard_test.sh: the root guard of the legacy path on a fake root.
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
S=$GSI/apps/modules/lumen-hdr/src/org/lumen/module/hdr
API=$GSI/apps/core/lumen-module-api/src/org/lumen/moduleapi
"$JAVAC" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$S/Support.java" "$S/LoadPath.java" "$S/KmodLoader.java" \
  "$API/CoreProtocol.java" "$API/CorePort.java" "$HERE/test/SupportRowsTest.java" "$HERE/test/KmodRowsTest.java"
bad=0
"$JAVA" -cp "$OUT" org.lumen.module.hdr.SupportRowsTest "$HERE/assets/lumen_hdr" || bad=1
"$JAVA" -cp "$OUT" org.lumen.module.hdr.KmodRowsTest "$HERE/assets" || bad=1
sh "$HERE/kernel/test/client_test.sh" || bad=1
sh "$HERE/test/guard_test.sh" || bad=1
exit $bad
