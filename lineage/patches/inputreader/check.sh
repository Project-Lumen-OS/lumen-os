#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The input reader patches apply to the pinned frameworks/native revision exactly, as ./gradlew basePatches lays
# them (in name order, no fuzz, never reversed):
#   sh lineage/patches/inputreader/check.sh                  the touched files of the pinned revision, fetched read-only
#   LINEAGE=TREE sh lineage/patches/inputreader/check.sh     the touched files of a synced tree (./gradlew baseSources)
# exit 0 = every patch applies
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
REV=$(sed -n 's#.*name="LineageOS/android_frameworks_native".*revision="\([0-9a-f]*\)".*#\1#p' "$HERE/../../manifests/lumen-lineage-21.xml")
[ -n "$REV" ] || { echo "FAIL no pinned frameworks/native revision in the manifest"; exit 1; }
W=$(mktemp -d "${TMPDIR:-/tmp}/inputreader.XXXXXX")
trap 'rm -rf "$W"' EXIT
n=0
for p in "$HERE"/*.patch; do
  [ -f "$p" ] || continue
  for f in $(sed -n 's#^+++ b/\([^[:space:]]*\).*#\1#p' "$p"); do
    case $f in frameworks/native/*) ;; *) echo "FAIL ${p##*/}: $f is outside frameworks/native"; exit 1 ;; esac
    [ ! -f "$W/$f" ] || continue
    mkdir -p "$W/$(dirname "$f")"
    if [ -n "${LINEAGE:-}" ]; then
      cp "$LINEAGE/$f" "$W/$f"
    else
      curl -fsSL --retry 8 --retry-all-errors -o "$W/$f" "https://raw.githubusercontent.com/LineageOS/android_frameworks_native/$REV/${f#frameworks/native/}"
    fi
  done
  (cd "$W" && patch -p1 --forward --fuzz=0 --no-backup-if-mismatch -s < "$p") \
    || { echo "FAIL ${p##*/} does not apply to $REV"; exit 1; }
  echo "ok   ${p##*/} applies to $REV${LINEAGE:+ (tree $LINEAGE)}"
  n=$((n + 1))
done
[ "$n" -gt 0 ] || { echo "FAIL no patch in $HERE"; exit 1; }
