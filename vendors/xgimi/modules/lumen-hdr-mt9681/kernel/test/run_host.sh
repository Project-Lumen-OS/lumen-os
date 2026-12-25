#!/bin/sh
# SPDX-License-Identifier: GPL-2.0
# Host test of the Lumen HDR engine in one call: generates lumen_hdr_tables.h, builds lh_host from the exact C file the
# module builds, runs the meta test (highlight options and the original-engine digests), both with the module's build
# tools `kt lumen-hdr` (tools/kt/src/main/kotlin/org/lumen/kt/hdr: the tree's tools/kt/kt, else a kotlinc build of
# those files alone). With LH_CLIP and LH_INI then host_test.py on this clip (test/make_clip.py makes one) and this stock HDR.ini, which no
# repository has. That part needs a python with numpy + imageio_ffmpeg (LH_PY, default python3).
#   [LH_CLIP=... LH_INI=... [LH_PY=...]] sh kernel/test/run_host.sh (in the module folder)
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=$(cd "$HERE/../../../../.." && pwd)
PY=${LH_PY:-python3}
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
[ -n "${LH_CLIP:-}" ] && [ -n "${LH_INI:-}" ] || { echo "ok, the frames of a clip were not asked (LH_CLIP, LH_INI)"; exit 0; }
"$PY" -c 'import numpy, imageio_ffmpeg' || { echo "FAIL $PY has no numpy or no imageio_ffmpeg (LH_PY)"; exit 1; }
for f in "$LH_CLIP" "$LH_INI"; do [ -f "$f" ] || { echo "FAIL no $f"; exit 1; }; done
"$PY" "$T/test/host_test.py" "$T/lh_host" "$LH_CLIP" "$LH_INI" "$T/out"
