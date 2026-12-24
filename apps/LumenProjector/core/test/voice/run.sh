#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The assistant's offline parts (voice/Commands, voice/AppMatcher) with a plain JDK, no Android classes.
set -eu
H=$(cd "$(dirname "$0")/../.." && pwd)     # apps/LumenProjector/core
O=$(mktemp -d); trap 'rm -rf "$O"' EXIT
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
"$JAVA_HOME/bin/javac" -encoding UTF-8 -d "$O" "$H/src/org/lumen/projector/voice/Commands.java" \
  "$H/src/org/lumen/projector/voice/CommandKind.java" \
  "$H/src/org/lumen/projector/voice/AppMatcher.java" "$H/test/voice/VoiceTest.java"
"$JAVA_HOME/bin/java" -cp "$O" org.lumen.projector.voice.VoiceTest
