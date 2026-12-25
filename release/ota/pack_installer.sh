#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# pack_installer.sh: make the installer zip of a release or pre-release FOR ONE IMAGE, so the image and the
# installer of a download always belong together (tools/release/README.md).
#
#   release/ota/pack_installer.sh IMAGE OUTDIR [--installer DIR]
#   release/ota/pack_installer.sh --check ZIP IMAGE
#
#   IMAGE     the image exactly as it is published, next to its SHA256SUMS and SHA256SUMS.sig:
#             lumen-os-<token>-<version>-nogms-system.img, the token of the one projector that needs a computer
#             (IMAGE_TOKEN of installer/lib/projector.conf). <version> is x.y.z or, for a pre-release, x.y.z-<mark>
#             (lower case letters and digits, e.g. 1.0.7-kst1). It is the version the installer checks: the name,
#             release.conf VERSION and the image's own version property (VERSION_PROP) must be the same string.
#   OUTDIR    where lumen-os-<token>-<version>-installer.zip is written
#   --installer DIR    the installer folder to pack (default: $LUMEN_REPO/installer, LUMEN_REPO defaulting to
#                      ~/lumen-os: a fresh clone, not the folder you work in). Its installer/tools is never packed:
#                      Google's Platform-Tools that an installer downloaded for itself must not be passed on
#   --check ZIP IMAGE  only the pair check below, on an existing zip (before uploading one, or a zip on GitHub)
#
# The zip's installer/release.conf is the folder's with its VERSION line replaced.
# Pair check (run on every zip this script writes; a failure deletes the zip and nothing is left):
#   - the zip's name is the one for IMAGE's version, and its release.conf says VERSION=<version of the image name>
#   - the image's own version property (read with debugfs) is that version, and the image is a release build of that
#     projector (LUMEN_PROP, ro.adb.secure=1)
#   - SHA256SUMS lists the image with its sha256, and SHA256SUMS.sig verifies with the certificate in the zip
#     (CERT of projector.conf): the installer would accept this image
#   - the zip has the installer for macOS / Linux / Windows and nothing under installer/tools
# A -PRIVATE- image or a name that is not a release name is refused. Exit status 0 only when everything holds.
set -euo pipefail
die() { echo "pack_installer: ERROR: $*" >&2; exit 1; }
say() { echo "pack_installer: $*"; }
usage() { sed -n '4,6p' "$0" | sed 's/^# *//' >&2; exit 2; }

E2=${E2FS:-/opt/homebrew/opt/e2fsprogs/sbin}
debugfs_bin() { if [ -x "$E2/debugfs" ]; then echo "$E2/debugfs"; else command -v debugfs || true; fi; }
sha256() { if command -v shasum >/dev/null 2>&1; then shasum -a 256 "$1"; else sha256sum "$1"; fi | awk '{print $1}'; }

# kv FILE KEY: the last KEY=value line of a release.conf or projector.conf (comments ignored, CR of a Windows edit dropped)
kv() { tr -d '\r' < "$1" | sed -n "s/^$2=//p" | tail -1; }

# parse_image NAME PROJECTOR_CONF -> sets TOK, VER
parse_image() {
  local name=$1
  TOK=$(kv "$2" IMAGE_TOKEN)
  [ -n "$TOK" ] || die "$2 has no IMAGE_TOKEN"
  case "$name" in *PRIVATE*) die "$name is a private image: never a release asset" ;; esac
  case "$name" in "lumen-os-$TOK-"*-nogms-system.img) ;; *)
    die "$name is not named like a release image (lumen-os-$TOK-<version>-nogms-system.img)" ;; esac
  VER=${name#"lumen-os-$TOK-"}; VER=${VER%-nogms-system.img}
  echo "$VER" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+(-[a-z0-9]+)?$' \
    || die "$name: '$VER' is not a version (x.y.z, or x.y.z-<mark> for a pre-release)"
}

zip_name() { echo "lumen-os-$TOK-$VER-installer.zip"; }

# image_prop IMAGE PROP: the value init would see (system, then system_ext, then product build.prop)
image_prop() {
  local d f out=""
  d=$(debugfs_bin); [ -n "$d" ] || die "needs debugfs to read the image (brew install e2fsprogs; or set E2FS)"
  for f in /system/build.prop /system/system_ext/etc/build.prop /system/product/etc/build.prop; do
    out="$out
$("$d" -R "cat $f" "$1" 2>/dev/null || true)"
  done
  printf '%s\n' "$out" | tr -d '\r' | sed -n "s/^$2=//p" | tail -1
}

# check_pair ZIP IMAGE: every rule of the header; dies on the first broken one
check_pair() {
  local zip=$1 img=$2 t pc rc name dir want got vp lp lv cert v sec m
  [ -s "$zip" ] || die "no $zip"
  [ -s "$img" ] || die "no $img"
  t=$(mktemp -d "${TMPDIR:-/tmp}/packchk.XXXXXX")
  CHK_T=$t
  trap 'rm -rf "$CHK_T"' EXIT   # check_pair runs alone (--check) or in a subshell of its own
  unzip -qq "$zip" -d "$t" || die "$zip is not a readable zip"
  [ -d "$t/installer" ] || die "$zip has no installer/ folder"
  for m in lumen-install.sh lumen-install.ps1 lumen-install.cmd release.conf lib/projector.conf; do
    [ -s "$t/installer/$m" ] || die "$zip lacks installer/$m"
  done
  [ ! -e "$t/installer/tools" ] || die "$zip carries installer/tools: nothing of it may be packed"
  pc=$t/installer/lib/projector.conf; rc=$t/installer/release.conf
  name=$(basename "$img"); dir=$(cd "$(dirname "$img")" && pwd)
  parse_image "$name" "$pc"
  want=$(zip_name)
  [ "$(basename "$zip")" = "$want" ] || die "$(basename "$zip") is not the installer of $name: it must be named $want"
  got=$(kv "$rc" VERSION)
  [ "$got" = "$VER" ] || die "$(basename "$zip") says VERSION=$got in release.conf, the image $name is $VER: the installer would refuse it"
  vp=$(kv "$pc" VERSION_PROP); [ -n "$vp" ] || die "projector.conf has no VERSION_PROP"
  v=$(image_prop "$img" "$vp")
  [ -n "$v" ] || die "cannot read $vp from $name (not an ext4 system image?)"
  [ "$v" = "$VER" ] || die "$name holds $vp=$v but is named $VER: the installer refuses such an image"
  read -r lp lv <<< "$(kv "$pc" LUMEN_PROP)"
  got=$(image_prop "$img" "$lp")
  [ "$got" = "$lv" ] || die "$name is not Lumen OS for $lv ($lp='$got')"
  sec=$(image_prop "$img" ro.adb.secure)
  [ "$sec" = 1 ] || die "$name is a test build (ro.adb.secure='$sec'): the installer refuses it"
  [ -f "$dir/SHA256SUMS" ] || die "no SHA256SUMS next to $name"
  [ -f "$dir/SHA256SUMS.sig" ] || die "no SHA256SUMS.sig next to $name"
  want=$(awk -v f="$name" '$2==f || $2=="*"f {print $1}' "$dir/SHA256SUMS")
  [ -n "$want" ] || die "SHA256SUMS does not list $name"
  [ "$(sha256 "$img")" = "$want" ] || die "$name does not match its SHA256SUMS line"
  cert=$t/installer/$(kv "$pc" CERT)
  [ -s "$cert" ] || die "$zip has no certificate $(kv "$pc" CERT)"
  command -v openssl >/dev/null 2>&1 || die "needs openssl"
  openssl x509 -in "$cert" -pubkey -noout > "$t/pub" 2>/dev/null || die "bad certificate $cert"
  openssl dgst -sha256 -verify "$t/pub" -signature "$dir/SHA256SUMS.sig" "$dir/SHA256SUMS" >/dev/null 2>&1 \
    || die "SHA256SUMS.sig does not verify with the certificate in the zip: the installer would refuse it"
  say "OK $(basename "$zip") + $name: version $VER, signature and checksum good"
}

# ---------------------------------------------------------------- main
if [ "${1:-}" = --check ]; then
  [ $# = 3 ] || usage
  check_pair "$2" "$3"; exit 0
fi
[ $# -ge 2 ] || usage
IMG=$1; OUTDIR=$2; shift 2
SRC=${LUMEN_REPO:-$HOME/lumen-os}/installer
while [ $# -gt 0 ]; do
  case "$1" in
    --installer) SRC=${2:?--installer DIR}; shift 2 ;;
    *) usage ;;
  esac
done
[ -s "$IMG" ] || die "no $IMG"
[ -s "$SRC/lumen-install.sh" ] && [ -s "$SRC/release.conf" ] && [ -s "$SRC/lib/projector.conf" ] \
  || die "$SRC is not an installer folder"
parse_image "$(basename "$IMG")" "$SRC/lib/projector.conf"
mkdir -p "$OUTDIR"; OUTDIR=$(cd "$OUTDIR" && pwd)
OUT=$OUTDIR/$(zip_name)
[ -e "$OUT" ] && die "$OUT exists already: remove it first"

W=$(mktemp -d "${TMPDIR:-/tmp}/pack.XXXXXX")
trap 'rm -rf "$W"; rm -f "$OUT.part"' EXIT
mkdir "$W/installer"
# the folder as published: no installer/tools, no dot files, no logs or install state
(cd "$SRC" && find . -type f ! -path './tools/*' ! -name '.*' ! -name '*.log' -print) | while IFS= read -r f; do
  mkdir -p "$W/installer/$(dirname "$f")"; cp -p "$SRC/$f" "$W/installer/$f"
done
RC=$W/installer/release.conf
tr -d '\r' < "$SRC/release.conf" | grep -v '^VERSION=' > "$RC.new"
printf 'VERSION=%s\n' "$VER" >> "$RC.new"
mv "$RC.new" "$RC"
(cd "$W" && zip -qrX "$OUT.part" installer) || die "zip failed"
mv "$OUT.part" "$OUT"
if ! (check_pair "$OUT" "$IMG"); then rm -f "$OUT"; die "self-check failed, $OUT removed"; fi
say "wrote $OUT"
