#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# check.sh: the DSU patches of lineage/patches/dsu apply to the pinned LineageOS sources (offline: give the file).
#   sh lineage/patches/dsu/check.sh /path/to/fs_mgr/libfiemap/image_manager.cpp
# The file must be LineageOS/android_system_core ec299bf6 (lineage/manifests/lumen-lineage-21.xml); its sha256 is in
# the patch header. Get it with: curl -sO https://raw.githubusercontent.com/LineageOS/android_system_core/
# ec299bf6da55702b7b9675d60a0faf2815f0dc6d/fs_mgr/libfiemap/image_manager.cpp
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
SRC=${1:?usage: check.sh image_manager.cpp}
P=$HERE/0001-libfiemap-loop-fallback-for-dsu.patch
want=$(sed -n 's/^fs_mgr\/libfiemap\/image_manager.cpp sha256 \([0-9a-f]*\)\.$/\1/p' "$P")
got=$(shasum -a 256 "$SRC" | cut -c1-64)
[ "$got" = "$want" ] || { echo "check.sh: $SRC is not the pinned file ($got, want $want)"; exit 1; }
W=$(mktemp -d "${TMPDIR:-/tmp}/dsu_patch.XXXXXX"); trap 'rm -rf "$W"' EXIT
mkdir -p "$W/system/core/fs_mgr/libfiemap"
cp "$SRC" "$W/system/core/fs_mgr/libfiemap/image_manager.cpp"
(cd "$W" && patch -p1 --quiet < "$P")
F=$W/system/core/fs_mgr/libfiemap/image_manager.cpp
grep -q 'GetBoolProperty("ro.lumen.fiemap.loop_fallback", false)' "$F"
grep -q 'IsSubdir(data_dir_, "/data/gsi/dsu/")' "$F"
grep -q 'if (!mapped_with_loop && !MapWithDmLinear' "$F"
# the fallback sits inside the #ifndef __ANDROID_RAMDISK__ block (first-stage init keeps dm-linear only)
awk '/^#ifndef __ANDROID_RAMDISK__/ { on = 1 } /^#endif/ { on = 0 } /MapWithLoopDevice\(name, timeout_ms, path\)/ && /if/ { print on }' "$F" | grep -qx 1
echo "check.sh: the loop-fallback patch applies to ec299bf6 and stays out of the ramdisk path"
