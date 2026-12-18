#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# build.sh: build LumenDsuInstall.apk (the app + the root engine RootMain, one APK).
#   sh apps/live-installer/build.sh [OUT_APK]        default: apps/live-installer/build/LumenDsuInstall.apk
# Signed by apps/build_apk.sh with its default key (the public AOSP platform test key of apps/sdk), like the other
# image apps' dev builds; a release image signs it with the image's own platform key. It is a priv-app of the image
# (image/INTEGRATION.md); for the first HB test it is only pushed to /data/local/tmp and run under app_process.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
GSI=$(cd "$HERE/../.." && pwd)
OUT=${1:-$HERE/build/LumenDsuInstall.apk}
sh -n "$HERE/image/lumen_dsu_install.sh"
# the app tree: the lumen-snapshot module + this app (app.layers, tools/devices/assemble_app.py), into build/tree
python3 -B "$GSI/tools/devices/assemble_app.py" --quiet "$HERE/app.layers" --out "$HERE/build/tree" \
  || { echo "build.sh: app.layers does not assemble" >&2; exit 1; }
BUILD_DIR=$HERE/build/out sh "$GSI/apps/build_apk.sh" "$HERE/build/tree" "$OUT"
echo "build.sh: $OUT"
