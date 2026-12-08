#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# overlay.sh: our LineageOS source patches over a READ-ONLY tree, without touching it (the base builds of
# build-logic/base/base.sh; which sets a model takes: patches= of its [base] table in devices/<code>/model.toml).
#
#   build-logic/base/overlay.sh SRC OUT [SET...]
#
#   SRC  the synced LineageOS 21 tree (lineage/manifests/lumen-lineage-21.xml); only read
#   OUT  the build's out folder (/out in the container): OUT/overrides/<path> becomes the patched copy of SRC/<path>,
#        OUT/overrides.sha256 the sha256sum line of each ("<sha256>  <path>", sorted by path), which the build checks
#        against /src before it starts, so a run whose overrides are not mounted stops instead of building the
#        unpatched source
#   SET  a folder of lineage/patches (sf, tvinput, ...): its *.patch files in name order, the sets in the given order.
#        Every patch is relative to the tree root (a/<path> b/<path>, patch -p1). A file several patches change is
#        copied once and patched in turn.
#
# Kept between builds: a copy whose bytes did not change keeps its old modification time (ninja then rebuilds only
# what a changed patch touches; an out folder kept from the last build makes the next one incremental).
#
# Prints one docker option per patched file, "-v OUT/overrides/<path>:/src/<path>:ro ". A file a patch creates (its
# hunk starts at -0,0) cannot be a mount point inside the read-only tree: its folder is copied whole into the overrides
# (OUT/overrides.dirs lists such folders) and mounted as one, every file under it then comes from that copy. No SET: an
# empty overrides.sha256, nothing printed. A set without patches, a file SRC lacks that no patch creates, a new file in
# a folder SRC lacks or a patch that does not apply exactly (no fuzz, and an already applied one too): exit 1 and
# nothing printed (take the output into a variable first: inside $( ) on a docker line the exit code is lost).
set -euo pipefail
die() { echo "overlay: $*" >&2; exit 1; }
sha256() { if command -v sha256sum >/dev/null; then sha256sum "$@"; else shasum -a 256 "$@"; fi; }
[ $# -ge 2 ] || die "usage: overlay.sh SRC OUT [SET...]"
SRC=$1 OUT=$2; shift 2
PD=$(cd "$(dirname "$0")/../../lineage/patches" && pwd)
[ -d "$SRC" ] || die "no tree $SRC"
OVR=$OUT/overrides DIRS=$OUT/overrides.dirs NEW=$OUT/overrides.new
# the files patch $1 creates: the first hunk after their +++ line starts at -0,0
created() { awk '/^\+\+\+ b\//{f=$2; sub(/^b\//, "", f); n=1; next} n && /^@@ /{if ($2 == "-0,0") print f; n=0}' "$1"; }
mkdir -p "$OUT"
rm -rf "$NEW" "$OUT/overrides.sha256" "$DIRS"; mkdir -p "$NEW"; : > "$DIRS"
for set in "$@"; do
  [ -d "$PD/$set" ] || die "no patch set lineage/patches/$set"
  n=0
  for p in "$PD/$set"/*.patch; do
    [ -f "$p" ] || continue
    new=$(created "$p")
    for f in $(grep -E '^\+\+\+ b/' "$p" | sed -e 's#^+++ b/##' -e 's#[[:space:]].*##'); do
      [ -f "$NEW/$f" ] && continue
      if [ -f "$SRC/$f" ]; then
        mkdir -p "$NEW/$(dirname "$f")"; cp "$SRC/$f" "$NEW/$f"
      elif printf '%s\n' "$new" | grep -qxF -- "$f"; then
        d=$(dirname "$f")
        [ -d "$SRC/$d" ] || die "$set/${p##*/}: $f is new and its folder $d is not in $SRC"
        if ! grep -qxF -- "$d" "$DIRS"; then
          # the whole folder, then the copies earlier patches already changed over it (no cp -n: it fails on a skip)
          rm -rf "$OUT/dir.part"; mkdir -p "$OUT/dir.part" "$NEW/$d"; cp -R "$SRC/$d/." "$OUT/dir.part/"
          cp -R "$NEW/$d/." "$OUT/dir.part/"; rm -rf "${NEW:?}/$d"; mv "$OUT/dir.part" "$NEW/$d"; echo "$d" >> "$DIRS"
        fi
      else
        die "$set/${p##*/}: $f is not in $SRC"
      fi
    done
    # exact: no fuzz (GNU patch otherwise applies a hunk whose context differs), never reversed (an applied one stops)
    (cd "$NEW" && patch -p1 --forward --fuzz=0 --no-backup-if-mismatch --quiet < "$p" >&2) || die "$set/${p##*/} does not apply"
    n=$((n + 1))
  done
  [ "$n" -gt 0 ] || die "no patch in lineage/patches/$set"
done
# an unchanged copy keeps the time of the last build's copy (its bytes are equal), then the new copies replace the old
if [ -d "$OVR" ]; then
  (cd "$NEW" && find . -type f) | while read -r f; do
    if [ -f "$OVR/$f" ] && cmp -s "$NEW/$f" "$OVR/$f"; then touch -r "$OVR/$f" "$NEW/$f"; fi
  done
fi
rm -rf "$OVR"; mv "$NEW" "$OVR"
(cd "$OVR" && find . -type f | sed 's#^\./##' | LC_ALL=C sort | while read -r f; do sha256 "$f"; done) \
  > "$OUT/overrides.sha256.part"
mv "$OUT/overrides.sha256.part" "$OUT/overrides.sha256"
# one mount per copied folder, then one per file outside those folders
LC_ALL=C sort "$DIRS" | while read -r d; do printf -- '-v %s/%s:/src/%s:ro ' "$OVR" "$d" "$d"; done
find "$OVR" -type f | LC_ALL=C sort | while read -r f; do
  r=${f#"$OVR"/}
  while read -r d; do case $r in "$d"/*) continue 2 ;; esac; done < "$DIRS"
  printf -- '-v %s:/src/%s:ro ' "$f" "$r"
done
