#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Miracast core host checks (plain Java, no android.jar): RTSP framing, WFD parameters and
# formats, the sink session state machine, RTP reorder, MPEG-TS demux, audio payloads, the media
# pipeline, the source locator, and one end-to-end run against a scripted source over real
# localhost sockets; then the control API decisions (ControlTest). sh test/run.sh ; exit 0 = all passed.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -Xlint:all -Werror -proc:none -d "$OUT" \
  "$HERE"/src/org/lumen/miracast/core/*.java "$HERE"/test/org/lumen/miracast/core/*.java
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.miracast.core.CoreTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.miracast.core.SenderTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.miracast.core.DiagTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.miracast.core.ControlTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.miracast.core.CapabilityTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.miracast.core.HealthTest
