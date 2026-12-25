#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-source host tests: bash apps/core/lumen-source/test/run.sh
# SourceTest: the stock cycle per model (devices/*/source.tsv), quick presses, the card's text, bad data.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17 2>/dev/null || dirname "$(dirname "$(readlink -f "$(which javac)")")")}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_source.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
S="$HERE/src/org/lumen/source"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$S/SourceRule.java" "$S/SourceCycle.java" "$S/SourceStep.java" "$S/SourcePress.java" "$S/OsdText.java" \
  "$HERE/test/SourceTest.java"
"$JAVA_HOME/bin/java" -Dgsi="$GSI" -cp "$OUT" org.lumen.source.SourceTest
echo "ok   lumen-source: all green"
