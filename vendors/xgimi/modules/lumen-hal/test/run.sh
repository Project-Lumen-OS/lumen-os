#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-hal host tests (plain Java on the recording android.os stubs of vendors/xgimi/modules/lumen-gmpf/test/wire): AidlTransportTest,
# no vendor call from the main thread (call, registerCallback, sendCallback refuse before the service lookup).
#   sh vendors/xgimi/modules/lumen-hal/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
. "$G/apps/core/lumen-testkit/javac_cache.sh"   # jc: javac, reused by the mutators (LUMEN_JAVAC_CACHE)
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_hal.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
{ find "$HERE/src" "$G/vendors/xgimi/modules/lumen-gmpf/test/wire/stubs" -name '*.java'
  echo "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java"
  echo "$HERE/test/org/lumen/hal/AidlTransportTest.java"; } | sed 's/.*/"&"/' > "$OUT/srcs"   # paths with spaces
jc "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/classes" @"$OUT/srcs"
"$JAVA_HOME/bin/java" -cp "$OUT/classes" org.lumen.hal.AidlTransportTest
