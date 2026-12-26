#!/bin/sh
# UxPlay's NTP client (ntp_sync_test.c) as jni/build_native.sh patches it. It needs the submodules UxPlay and libplist in apps/third_party:
#   git submodule update --init --depth 1 apps/third_party/UxPlay apps/third_party/libplist
# sh apps/airplay/test/native/ntp.sh ; exit 0 = passed, 77 = they are not there.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
TP=$(cd "$HERE/../../.." && pwd)/third_party
[ -f "$TP/UxPlay/lib/raop_ntp.c" ] && [ -d "$TP/libplist/include" ] || { echo "no sources of UxPlay and libplist in $TP"; exit 77; }
OUT=$(mktemp -d "${TMPDIR:-/tmp}/airplay_ntp.XXXXXX")
: "${OUT:?}"
trap 'rm -rf "$OUT"' EXIT
L="$OUT/uxplay-lib"
cp -R "$TP/UxPlay/lib" "$L"
for p in "$HERE"/../../jni/patches/uxplay/*.patch; do
  (cd "$L" && patch -p1 --forward --fuzz=0 --no-backup-if-mismatch -s < "$p") || { echo "FAIL ntp: patch $p"; exit 1; }
done
"${CC:-cc}" -std=gnu11 -O1 -w -I"$L" -I"$TP/libplist/include" -o "$OUT/ntp_sync_test" "$HERE/ntp_sync_test.c" \
  "$L/raop_ntp.c" "$L/byteutils.c" "$L/netutils.c" "$L/utils.c" "$L/logger.c" -lpthread
"$OUT/ntp_sync_test"
