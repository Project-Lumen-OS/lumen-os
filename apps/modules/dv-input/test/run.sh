#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Dolby Vision on this input, host test (apps/modules/dv-input): its rows, places and rules on Lumen Core's rows,
# settings, events, hdmi_dv and dv_black capabilities (test/DvInputsTest.java over a fake unit with Dolby inputs,
# test/DvBlackRowTest.java over a fake unit whose vendor writes and reads its Dolby Vision user files).
#   sh apps/modules/dv-input/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/dvinput.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
C=$G/apps/core/lumen-core/src/org/lumen/core
M=$G/apps/core/lumen-module-api/src/org/lumen/moduleapi
S=$HERE/src/org/lumen/module/dvinput
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$C/CoreCalls.java" "$C/CoreEvents.java" \
  "$C/HdmiAudioCap.java" "$C/EdidAudio.java" "$C/EdidDolby.java" "$C/ModuleRowValues.java" "$C/ModuleSettings.java" \
  "$C/DvBlackCap.java" "$C/DvTarget.java" \
  "$G/apps/core/lumen-netapi/src/org/lumen/netapi/Projector.java" "$M/CoreProtocol.java" "$M/CorePort.java" \
  "$M/ModuleLink.java" "$M/ModuleRows.java" "$S/DvInputs.java" "$S/DvBlackRow.java" \
  "$HERE/test/DvInputsTest.java" "$HERE/test/DvBlackRowTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.module.dvinput.DvInputsTest "$HERE/assets/lumen_module/rows.tsv" \
  "$HERE/assets/lumen_module/places.tsv"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.module.dvinput.DvBlackRowTest "$HERE/assets/lumen_module/rows.tsv" \
  "$HERE/assets/lumen_module/places.tsv"
