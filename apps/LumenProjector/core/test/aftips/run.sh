#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The projector's autofocus tips (focus event 336): AfTips against stock (their wiring in the MT9681 app: the family's
# test/aftips/check_wiring.py, run by the activity host's test/run.sh).
#   bash apps/LumenProjector/core/test/aftips/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/AfTips.java" "$HERE/test/aftips/AfTipsTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.AfTipsTest
