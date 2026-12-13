#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Auto 3D module host test (apps/modules/auto3d): its row, detection and state machine, and the driver end to end on
# Lumen Core's stereo capability (test/Auto3dTest.java).
#   sh apps/modules/auto3d/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/auto3d.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
C=$G/apps/core/lumen-core/src/org/lumen/core
M=$G/apps/core/lumen-module-api/src/org/lumen/moduleapi
S=$HERE/src/org/lumen/module/auto3d
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$C/CoreCalls.java" "$C/CoreEvents.java" \
  "$C/StereoCap.java" "$G/apps/core/lumen-netapi/src/org/lumen/netapi/Projector.java" "$M/CoreProtocol.java" \
  "$M/CorePort.java" "$M/ModuleLink.java" "$M/ModuleRows.java" "$S/Stereo.java" "$S/Mode3d.java" \
  "$S/FramePackTiming.java" "$S/Detection.java" "$S/Auto3d.java" "$S/Driver.java" "$S/CoreReads.java" \
  "$HERE/test/Auto3dTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.module.auto3d.Auto3dTest "$HERE/assets/lumen_module/rows.tsv"
