#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# release_files.sh: the files of a self-built release (the last step of devices/g0082/image/selfbuild.tsv) in RELDIR:
# lumen-os-VER-nogms-system.img (a copy of IMG), checked FIRST by the release gate's file-by-file scan
# (release/ota/check_release_assets.py: MediaTek and vendor files, Google members and packages, personal data), only then
# SHA256SUMS and SHA256SUMS.sig (signed with the OTA key of KEYS, checked with the OTA certificate of CERTS), which the
# gate checks too, and RELDIR/installer: a copy of installer/ whose certs/ota.x509.pem is that certificate. On any
# failure the three files are deleted again: no SHA256SUMS ever vouches for an image the gate refused or never
# scanned. Another image in RELDIR stops it (a release folder holds one image). Nothing is published.
#   release_files.sh REPO IMG VER KEYS CERTS RELDIR
set -euo pipefail
die() { echo "ERROR: $*" >&2; exit 1; }
[ $# -eq 6 ] || die "usage: release_files.sh REPO IMG VER KEYS CERTS RELDIR"
REPO=$1 IMG=$2 VER=$3 KEYS=$4 CERTS=$5 REL=$6
NAME=lumen-os-$VER-nogms-system.img
sha() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1"; else shasum -a 256 "$1"; fi | awk '{print $1}'; }
cert=$CERTS/ota.x509.pem
[ -s "$KEYS/ota.pk8" ] || die "no $KEYS/ota.pk8 (SHA256SUMS.sig)"
[ -s "$cert" ] || die "no $cert"
[ -f "$IMG" ] || die "no $IMG"
if ! command -v dump.erofs >/dev/null 2>&1 && [ -n "${DUMP:-}" ]; then PATH=$(dirname "$DUMP"):$PATH; export PATH; fi
command -v dump.erofs >/dev/null 2>&1 || die "no dump.erofs: the release gate cannot scan the image"
mkdir -p "$REL"
for f in "$REL"/*.img; do
  [ -e "$f" ] || continue
  [ "${f##*/}" = "$NAME" ] || die "$REL holds another image (${f##*/}): a release folder carries only $NAME (use another RELDIR)"
done
PARTS=("$REL/$NAME" "$REL/SHA256SUMS" "$REL/SHA256SUMS.sig")
rm -f "${PARTS[@]}"
trap 'rc=$?; [ $rc = 0 ] || rm -f "${PARTS[@]}"; rm -f "$REL/.ota_pub.pem"' EXIT
want=$(sha "$IMG")
cp -c "$IMG" "$REL/$NAME" 2>/dev/null || cp "$IMG" "$REL/$NAME"
[ "$(sha "$REL/$NAME")" = "$want" ] || die "$REL/$NAME: copy differs from $IMG"
python3 "$REPO/release/ota/check_release_assets.py" "$REL/$NAME" || die "release/ota/check_release_assets.py refused $NAME (nothing signed)"
printf '%s  %s\n' "$want" "$NAME" > "$REL/SHA256SUMS"
openssl dgst -sha256 -keyform DER -sign "$KEYS/ota.pk8" -out "$REL/SHA256SUMS.sig" "$REL/SHA256SUMS" || die "signing SHA256SUMS failed"
openssl x509 -in "$cert" -pubkey -noout > "$REL/.ota_pub.pem"
openssl dgst -sha256 -verify "$REL/.ota_pub.pem" -signature "$REL/SHA256SUMS.sig" "$REL/SHA256SUMS" >/dev/null \
  || die "SHA256SUMS.sig does not verify with $cert"
python3 "$REPO/release/ota/check_release_assets.py" "$REL/SHA256SUMS" "$REL/SHA256SUMS.sig" \
  || die "release/ota/check_release_assets.py refused SHA256SUMS / SHA256SUMS.sig"
# the installer checks SHA256SUMS.sig with installer/certs/ota.x509.pem: a copy that trusts this OTA key
rm -rf "$REL/installer"; cp -R "$REPO/installer" "$REL/installer"
cp "$cert" "$REL/installer/certs/ota.x509.pem"
ls -la "$REL"
echo "release files: $REL ($NAME, SHA256SUMS, SHA256SUMS.sig; installer: $REL/installer, --image $REL/$NAME)"
