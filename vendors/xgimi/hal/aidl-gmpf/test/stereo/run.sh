#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# RuntimeStereo host check (display/RuntimeStereo is plain Java over its Vendor interface): the family's runtime 3D for Lumen
# Core's capability stereo against a fake vendor that behaves as the live G0130 did (test/stereo/RuntimeStereoTest.java),
# with Lumen Core's StereoCap (apps/core/lumen-core) on top. Runs in the aidl-gmpf adapter folder (the core sources
# from the tree, LUMEN_GSI overrides it).
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
G=${LUMEN_GSI:-$(cd "$HERE/../../../.." && pwd)}
C=$G/apps/core/lumen-core/src/org/lumen/core
[ -f "$C/StereoCap.java" ] || { echo "RuntimeStereoTest: skipped (no Lumen Core sources at $G)"; exit 0; }
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/stereo3d.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/display/RuntimeStereo.java" "$C/StereoCap.java" "$C/CoreCalls.java" "$C/CoreEvents.java" \
  "$G/apps/core/lumen-module-api/src/org/lumen/moduleapi/CoreProtocol.java" \
  "$G/apps/core/lumen-netapi/src/org/lumen/netapi/Projector.java" "$HERE/test/stereo/RuntimeStereoTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.display.RuntimeStereoTest
