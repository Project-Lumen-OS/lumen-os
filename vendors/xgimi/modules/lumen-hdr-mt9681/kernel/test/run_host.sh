#!/bin/sh
# SPDX-License-Identifier: GPL-2.0
# Host test of the Lumen HDR engine in one call: generates lumen_hdr_tables.h, builds lh_host from the exact C file the
# module builds, runs the meta test (highlight options and the original-engine digests), both with the module's build
# tools `kt lumen-hdr` (tools/kt/src/main/kotlin/org/lumen/kt/hdr: the tree's tools/kt/kt, else a kotlinc build of
# those files alone), then host_test.py on the test clip and the stock HDR.ini. Exit 77 (a SKIP for
# tools/arch/suites.sh) with the reason when this host lacks an input of the second part: a python with numpy +
# imageio_ffmpeg (LH_PY, default python3), the clip (LH_CLIP, test/make_clip.py makes one) or the stock ini (LH_INI).
#   LH_PY=... LH_CLIP=... LH_INI=... sh kernel/test/run_host.sh (in the module folder)
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=$(cd "$HERE/../../../../.." && pwd)
PY=${LH_PY:-python3}
CLIP=${LH_CLIP:-$HERE/test/lumen_hdr_test.mp4}
INI=${LH_INI:-$HERE/test/HDR.ini}
command -v cc >/dev/null 2>&1 || { echo "SKIP no C compiler"; exit 77; }
T=$(mktemp -d "${TMPDIR:-/tmp}/lumen_hdr_host.XXXXXX")
: "${T:?}"
trap 'rm -rf "$T"' EXIT
if [ -f "$GSI/tools/kt/kt" ]; then
  hdr() { sh "$GSI/tools/kt/kt" lumen-hdr "$@"; }
elif command -v kotlinc >/dev/null 2>&1; then
  kotlinc "$GSI/tools/kt/src/main/kotlin/org/lumen/kt/hdr" -include-runtime -d "$T/lumen-hdr.jar" 2>/dev/null
  hdr() { java -cp "$T/lumen-hdr.jar" org.lumen.kt.hdr.LumenHdrKt "$@"; }
else
  echo "SKIP no tools/kt/kt and no kotlinc (the build tools of the module)"; exit 77
fi
cp "$HERE"/lumen_hdr_curve.c "$HERE"/lumen_hdr_curve.h "$T/"
mkdir "$T/test"
cp "$HERE"/test/lh_host.c "$HERE"/test/host_test.py "$T/test/"
hdr tables "$T/lumen_hdr_tables.h"
cc -O2 -Wall -Werror -o "$T/lh_host" "$T/test/lh_host.c" "$T/lumen_hdr_curve.c" -lm
hdr meta-test "$T/lh_host" "$HERE/test/legacy_golden.json"
[ -x "$PY" ] && "$PY" -c 'import numpy, imageio_ffmpeg' 2>/dev/null || { echo "SKIP no python with numpy + imageio_ffmpeg ($PY)"; exit 77; }
[ -f "$CLIP" ] || { echo "SKIP no test clip $CLIP"; exit 77; }
[ -f "$INI" ] || { echo "SKIP no stock HDR.ini $INI"; exit 77; }
"$PY" "$T/test/host_test.py" "$T/lh_host" "$CLIP" "$INI" "$T/out"
