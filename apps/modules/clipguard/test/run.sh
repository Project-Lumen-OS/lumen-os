#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# ClipGuard module host test (apps/modules/clipguard): the DBLE model and the loop without Android.
#   sh apps/modules/clipguard/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/clipguard.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
S=$HERE/src/org/lumen/module/clipguard
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$S/DbleModel.java" "$S/SceneRules.java" "$S/Guard.java" "$HERE/test/ClipGuardTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.module.clipguard.ClipGuardTest
