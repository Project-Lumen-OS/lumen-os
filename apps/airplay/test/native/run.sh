#!/bin/sh
# Lumen AirPlay native host checks: the audio timeline simulation (timeline_sim.cpp) against
# jni/glue/pcm_timeline.h and the video feed pacing simulation (pacing_sim.cpp) against
# jni/glue/video_pacing.h, the same headers the receiver library is built from; then UxPlay's NTP client
# (ntp_sync_test.c) as jni/build_native.sh patches it, when the UxPlay sources are on this host
# (submodules in apps/third_party; AIRPLAY_THIRD_PARTY = another folder with UxPlay/ and libplist/).
# sh test/native/run.sh ; exit 0 = all passed.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
CXX=${CXX:-$(command -v clang++ || command -v g++)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/airplay_sim.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
"$CXX" -std=c++17 -O2 -Wall -Wextra -Werror -o "$OUT/timeline_sim" "$HERE/timeline_sim.cpp"
"$OUT/timeline_sim" -q
"$CXX" -std=c++17 -O2 -Wall -Wextra -Werror -o "$OUT/pacing_sim" "$HERE/pacing_sim.cpp"
"$OUT/pacing_sim" -q
TP=${AIRPLAY_THIRD_PARTY:-$(cd "$HERE/../../.." && pwd)/third_party}
if [ -f "$TP/UxPlay/lib/raop_ntp.c" ] && [ -d "$TP/libplist/include" ]; then
  L="$OUT/uxplay-lib"
  cp -R "$TP/UxPlay/lib" "$L"
  for p in "$HERE"/../../jni/patches/uxplay/*.patch; do
    (cd "$L" && patch -p1 --forward --fuzz=0 --no-backup-if-mismatch -s < "$p") || { echo "FAIL ntp: patch $p"; exit 1; }
  done
  CC=${CC:-$(command -v clang || command -v gcc)}
  "$CC" -std=gnu11 -O1 -w -I"$L" -I"$TP/libplist/include" -o "$OUT/ntp_sync_test" "$HERE/ntp_sync_test.c" \
    "$L/raop_ntp.c" "$L/byteutils.c" "$L/netutils.c" "$L/utils.c" "$L/logger.c" -lpthread
  "$OUT/ntp_sync_test"
else
  echo "SKIP ntp: no UxPlay sources at $TP: git submodule update --init --depth 1 apps/third_party/UxPlay apps/third_party/libplist"
fi
