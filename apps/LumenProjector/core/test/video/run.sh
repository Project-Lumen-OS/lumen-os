#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Stock video format behaviour, host checks: VideoFormatRules (the screen tip once per format, the Dolby Vision start,
# the Dolby audio logos, the stock chain order) and the wiring of VideoFormat into every family (check_wiring.sh).
# sh test/video/run.sh (from apps/LumenProjector/core); mutants: sh test/video/mutate.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/video/VideoFormatRules.java" "$HERE/test/video/VideoFormatRulesTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.video.VideoFormatRulesTest
sh "$HERE/test/video/check_wiring.sh"
