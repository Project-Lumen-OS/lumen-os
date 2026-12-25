#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The vendor's own "turn on with an HDMI device" flag (org.lumen.cec.CecWakeFlag through CecSettings, every family):
# the rule, the rows writing it, every start, the power-off hold, the replay of a tester's report
# "Alice, turn off" (and a user report). sh test/wakeflag/run.sh
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
M=$(cd "$HERE/../.." && pwd)
G=$(cd "$M/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/cecwakeflag.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
P=$M/test/parity
stubs=$(find "$P/stubs" -name '*.java' ! -path '*/stubs/policy/*' ! -path '*/stubs/x50/*')
# shellcheck disable=SC2086
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" $stubs "$P/World.java" \
  "$M/src/org/lumen/cec/CecWakeFlag.java" "$M/src/org/lumen/cec/CecRow.java" \
  "$M/src/org/lumen/projector/cec/CecSettings.java" "$HERE/WakeFlagTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" parity.WakeFlagTest "$HERE/report_standby.txt" \
  "$G/apps/LumenProjector/core/test/cecwake/report_wake.txt"
