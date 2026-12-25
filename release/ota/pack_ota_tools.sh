#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# pack_ota_tools.sh BUILD OUT: the input `ota-tools` of inputs.lock, and its row there. It has the two programs of Android that make and read an update
# package, delta_generator and ota_extractor, with the libraries that they load. ota_tools.py takes them out of the store of the build.
#   ./gradlew buildBase -Pbase=arm64 -PbaseTargets=delta_generator,ota_extractor -PbaseSources=/big/android -PbaseOut=/big/ota-tools
#   bash release/ota/pack_ota_tools.sh /big/ota-tools/host/linux-x86 OUT
# BUILD is a directory with bin/ and lib64/ as the Android build leaves them. The same programs give the same archive. No key is anywhere near it.
# Needs readelf, tar and zstd.
set -euo pipefail
BUILD=$(cd "${1:?BUILD}" && pwd); OUT=${2:?OUT}
mkdir -p "$OUT"
W=$(mktemp -d "${TMPDIR:-/tmp}/ota_tools.XXXXXX"); trap 'rm -rf "$W"' EXIT
mkdir -p "$W/tree/bin" "$W/tree/lib64"
todo=(bin/delta_generator bin/ota_extractor)
while [ ${#todo[@]} -gt 0 ]; do
  file=${todo[0]}; todo=("${todo[@]:1}")
  [ ! -e "$W/tree/$file" ] || continue
  [ -f "$BUILD/$file" ] || { echo "pack_ota_tools: no $BUILD/$file"; exit 1; }
  install -m 755 "$BUILD/$file" "$W/tree/$file"
  # What it loads and the build does not have comes from the system: the C library
  for library in $(readelf --dynamic --wide "$BUILD/$file" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p'); do
    if [ -f "$BUILD/lib64/$library" ]; then todo+=("lib64/$library"); fi
  done
done
tar --create --file "$W/tools.tar" --directory "$W/tree" --format=ustar --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner bin lib64
sum() { sha256sum < "$1" | cut -c1-64; }
size() { stat --format=%s "$1"; }
content=$(sum "$W/tools.tar"); name=ota-tools-${content:0:12}.tar.zst
zstd -19 --quiet --force "$W/tools.tar" -o "$OUT/$name"
printf 'ota-tools\t%s\t%s\t%s\t%s\t%s\n' "$name" "$(size "$OUT/$name")" "$(sum "$OUT/$name")" "$(size "$W/tools.tar")" "$content"
