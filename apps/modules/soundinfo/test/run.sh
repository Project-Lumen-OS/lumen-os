#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Sound info module host test (apps/modules/soundinfo): the parsers on synthetic streams and fuzzed damaged ones, the
# level math, the room, the card against lumen-core OverlayCap's limits, Kodi and the rule (test/SoundInfoTest.java).
#   sh apps/modules/soundinfo/test/run.sh
# SOUNDINFO_REF_DIR=<dir of TrueHD files + FILE.ref.txt from the truehd crate> adds the reference check.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
# the tree of Lumen Core's sources (a mutation copy of the module lives elsewhere: test/mutate.sh sets it)
G=${SOUNDINFO_GSI:-$(cd "$HERE/../../.." && pwd)}
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/soundinfo.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
C=$G/apps/core/lumen-core/src/org/lumen/core
M=$G/apps/core/lumen-module-api/src/org/lumen/moduleapi
S=$HERE/src/org/lumen/module/soundinfo
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$C/CoreCalls.java" "$C/OverlayCap.java" \
  "$G/apps/core/lumen-netapi/src/org/lumen/netapi/Projector.java" \
  "$M/CoreProtocol.java" "$M/CorePort.java" "$M/ModuleRows.java" \
  "$S/Bits.java" "$S/Oamd.java" "$S/Emdf.java" "$S/TrueHd.java" "$S/Eac3.java" "$S/Dts.java" "$S/Pcm.java" \
  "$S/Levels.java" "$S/Mkv.java" "$S/Window.java" "$S/Analyzer.java" "$S/Room.java" "$S/SoundCard.java" \
  "$G/apps/core/lumen-scopes/src/org/lumen/scopes/Card.java" "$G/apps/core/lumen-scopes/src/org/lumen/scopes/Fmt.java" \
  "$G/apps/core/lumen-scopes/src/org/lumen/scopes/Plot.java" "$G/apps/core/lumen-audio/src/org/lumen/audio/CodecNames.java" \
  "$G/apps/core/lumen-control/src/org/lumen/control/vcontrol/Json.java" "$S/Kodi.java" "$S/KodiSocket.java" "$S/FileSource.java" "$S/SoundInfo.java" \
  "$HERE/test/SoundInfoTest.java"
"$JAVA_HOME/bin/java" -Xss4m -Dsoundinfo.fuzz="${SOUNDINFO_FUZZ:-3000}" -cp "$OUT" org.lumen.module.soundinfo.SoundInfoTest "$HERE"
