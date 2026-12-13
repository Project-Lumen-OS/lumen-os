#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# 3D module host test (apps/modules/modes3d): its row and rule on Lumen Core's rows and stereo capabilities
# (test/Modes3dTest.java over a fake unit).
#   sh apps/modules/modes3d/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/modes3d.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
C=$G/apps/core/lumen-core/src/org/lumen/core
M=$G/apps/core/lumen-module-api/src/org/lumen/moduleapi
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$C/CoreCalls.java" "$C/CoreEvents.java" \
  "$C/StereoCap.java" "$C/ModuleRowValues.java" "$C/ModuleSettings.java" \
  "$G/apps/core/lumen-netapi/src/org/lumen/netapi/Projector.java" "$M/CoreProtocol.java" "$M/CorePort.java" \
  "$M/ModuleLink.java" "$M/ModuleRows.java" "$HERE/src/org/lumen/module/modes3d/Modes3d.java" "$HERE/test/Modes3dTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.module.modes3d.Modes3dTest "$HERE/assets/lumen_module/rows.tsv"
