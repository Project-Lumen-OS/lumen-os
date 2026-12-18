#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# gapps_image_tests.sh: the Google services add-on image the in-trial installer builds (Erofs.java, Google.java),
# checked with the real erofs-utils and the image's own lumen_gapps_addon.sh, on the Mac or Linux, no projector:
#   bash apps/live-installer/test/gapps_image_tests.sh CLASSES_DIR
# For the fake zip of release/ota/test/gapps_fixture.py (always) and the real MindTheGapps arm ATV zip of the HB at
# lineage/gapps/ (a local input only, never copied; skipped when absent, also LF_GAPPS_ZIP=PATH):
#   1. Cli gappsimg builds the image (every file checked against the allow-list);
#   2. fsck.erofs checks it and unpacks it; every unpacked file equals the zip member, nothing else is in it;
#   3. dump.erofs: root, every directory, every file, MANIFEST: uid 0, gid 0, mode 0755 / 0644, an xattr (the label);
#      tools/erofs_kcheck.py (the Z9X kernel's inline rule) finds nothing;
#   4. the image's lumen_gapps_addon.sh 'check' on the unpacked image says "ok: N files of NAME (erofs)" and a boot run sets
#      sys.lumen.gapps_addon=ok, sys.lumen.gapps_addon.fs=erofs and the shared signal sys.lumen.gapps=mounted:6, mounted with
#      context=system_file.
# erofs-utils: installer/tools/erofs-utils/<os> of this tree or of the main checkout (LF_EROFS_UTILS=DIR), else PATH.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
GSI=$(cd "$HERE/../../.." && pwd)
CLS=${1:?usage: gapps_image_tests.sh CLASSES_DIR}
JH=${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || /usr/libexec/java_home -v 21 2>/dev/null || true)}
IMGDIR=$GSI/release/ota/image
W=$(mktemp -d "${TMPDIR:-/tmp}/dsu_gapps.XXXXXX") && W=$(cd "$W" && pwd) || exit 1
trap 'chmod -R u+w "$W" 2>/dev/null; rm -rf "$W"' EXIT
PASS=0; FAIL=0; CFAIL=0; CASE=
case "$(uname -s)" in Darwin) EP=darwin ;; *) case "$(uname -m)" in x86_64|amd64) EP=linux-x86_64 ;; *) EP=linux-aarch64 ;; esac ;; esac
EU=${LF_EROFS_UTILS:-}
if [ -z "$EU" ]; then
  for c in "$GSI/installer/tools/erofs-utils/$EP" "$GSI/../gsi/installer/tools/erofs-utils/$EP"; do [ -x "$c/fsck.erofs" ] && { EU=$c; break; }; done
fi
if [ -z "$EU" ] && command -v fsck.erofs >/dev/null 2>&1; then EU=$(dirname "$(command -v fsck.erofs)"); fi
[ -n "$EU" ] && [ -x "$EU/fsck.erofs" ] && [ -x "$EU/dump.erofs" ] || { echo "skip (no erofs-utils: set LF_EROFS_UTILS)"; exit 0; }
mkdir -p "$W/stubs"
for f in getprop setprop log timeout mount umount blockdev; do cp "$GSI/release/ota/test/stubs/$f" "$W/stubs/$f"; done
chmod 755 "$W/stubs/"*

fail() { echo "  FAIL [$CASE] $*"; CFAIL=1; }
begin() { CASE=$1; CFAIL=0; }
end() { if [ "$CFAIL" = 0 ]; then PASS=$((PASS + 1)); echo "ok   $CASE"; else FAIL=$((FAIL + 1)); echo "FAIL $CASE"; fi; }
sha() { shasum -a 256 "$1" | cut -d' ' -f1; }

root() {
  R=$W/root.$CASE; T=$W/t.$CASE
  rm -rf "$R" "$T"; mkdir -p "$R/system/etc/lumen/gapps/sysconfig" "$R/dev/block/mapper" "$R/mnt" "$R/metadata" "$R/proc" "$T" \
    "$R/system/etc/sysconfig" "$R/system/product" "$R/system/system_ext/priv-app" "$R/system/system_ext/etc/permissions" \
    "$R/system/app" "$R/system/etc/permissions"
  echo "9.95 3.20" > "$R/proc/uptime"
  cp "$1" "$R/system/etc/lumen/gapps_allow.txt"
  cp "$IMGDIR/lumen_gapps_addon.sh" "$R/system/etc/lumen/lumen_gapps_addon.sh"
  cp "$IMGDIR/lumen-gapps-addon-sysconfig.xml" "$R/system/etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml"
  "$EU/fsck.erofs" --extract="$R/dev/block/mapper/lumen_gapps_addon_b" "$2" >/dev/null 2>&1 || fail "fsck.erofs --extract"
  echo erofs > "$R/dev/block/mapper/lumen_gapps_addon_b.fs"
  printf '%s\n' ro.boot.slot_suffix=_b ro.lumen.gms=0 ro.lumen.build_id=lumen-dsu-test > "$T/props"
  : > "$T/setprop.log"; : > "$T/logcat"; : > "$T/mounts"; : > "$T/mount.log"; : > "$T/umount.log"; : > "$T/blockdev.log"
}
zg() { env Z9X_ROOT="$R" Z9X_T="$T" PATH="$W/stubs:$PATH" sh "$R/system/etc/lumen/lumen_gapps_addon.sh" "$@"; }
gprop() { Z9X_T=$T "$W/stubs/getprop" "$1"; }

# image ZIP ALLOW NAME
image() {
  local zip=$1 allow=$2 img=$W/$3.img n p info mode want lines
  begin "$3"
  "$JH/bin/java" -cp "$CLS" org.lumen.dsuinstall.Cli gappsimg "$allow" "$zip" "$img" > "$W/cli.out" 2>&1 \
    || { fail "Cli gappsimg: $(tail -n 3 "$W/cli.out")"; end; return; }
  [ "$(sha "$img")" = "$(cut -d' ' -f1 "$W/cli.out")" ] || fail "image sha256 differs from the one the engine reported"
  "$EU/fsck.erofs" "$img" > "$W/fsck.out" 2>&1 || fail "fsck.erofs: $(tail -n 3 "$W/fsck.out")"
  # fsck.erofs accepts feature bits the stock kernels refuse (the 17-byte volume name over feature_incompat passed
  # it): the superblock must name no feature and no newer kernel (AddonImageTest reads the bytes themselves)
  info=$("$EU/dump.erofs" -s "$img" 2>&1)
  printf '%s\n' "$info" | grep -qE '^Filesystem (compatible|incompatible) features: *[a-z]' && fail "superblock features: $(printf '%s\n' "$info" | grep features)"
  printf '%s\n' "$info" | grep -q 'Required upstream Linux kernel' && fail "$(printf '%s\n' "$info" | grep 'Required upstream')"
  lines=$(awk -v z="zip=$(sha "$zip")" '$1 ~ /^zip=/ { on = ($1 == z); next } on && NF == 3 && $1 !~ /^#/ { print $1, $2, $3 }' "$allow")
  n=$(printf '%s\n' "$lines" | grep -c .)
  # 2. unpacked = the zip members, nothing else
  rm -rf "$W/x"; "$EU/fsck.erofs" --extract="$W/x" "$img" > /dev/null 2>&1 || fail "extract"
  mkdir -p "$W/z"; rm -rf "$W/z"/*
  printf '%s\n' "$lines" | while read -r h s p; do
    [ "$(sha "$W/x/$p")" = "$h" ] || echo "content of $p" >> "$W/bad"
  done
  [ ! -s "$W/bad" ] || { fail "$(head -n 3 "$W/bad")"; rm -f "$W/bad"; }
  [ "$(find "$W/x" -type f | wc -l | tr -d ' ')" = $((n + 1)) ] || fail "files: $(find "$W/x" -type f | wc -l), want $((n + 1))"
  [ -z "$(find "$W/x" ! -type d ! -type f)" ] || fail "an entry that is no file or directory"
  # 3. owner, mode, label of every entry; the kernel's inline rule
  for p in / /MANIFEST $(printf '%s\n' "$lines" | awk '{ p = $3; print "/" p; while (sub(/\/[^\/]*$/, "", p)) print "/" p "/" }' | sort -u); do
    info=$("$EU/dump.erofs" --path="${p%/}" "$img" 2>&1)
    case "$p" in */) want=0755 ;; *) want=0644 ;; esac
    printf '%s\n' "$info" | grep -q "Uid: 0 *Gid: 0" || fail "$p: owner: $(printf '%s\n' "$info" | grep -i uid)"
    mode=$(printf '%s\n' "$info" | sed -n 's/.*Access: \([0-7]*\).*/\1/p' | head -n 1)
    [ "${mode#0}" = "${want#0}" ] || fail "$p: mode '$mode', want $want"
    printf '%s\n' "$info" | grep -qE "Xattr size: [1-9]" || fail "$p: no xattr (SELinux label)"
  done
  python3 "$GSI/tools/erofs_kcheck.py" "$img" > "$W/kcheck.out" 2>&1 || fail "erofs_kcheck: $(tail -n 3 "$W/kcheck.out")"
  # 4. the image's own script on the unpacked image
  root "$allow" "$img"
  out=$(zg check 2>&1)
  [ "$out" = "ok: $n files of $(basename "$zip") (erofs)" ] || fail "lumen_gapps_addon.sh check said: $out"
  root "$allow" "$img"
  zg > "$T/boot.out" 2>&1
  [ ! -s "$T/boot.out" ] || fail "boot run output: $(cat "$T/boot.out")"
  [ "$(gprop sys.lumen.gapps_addon)" = ok ] && [ "$(gprop sys.lumen.gapps_addon.fs)" = erofs ] \
    || fail "boot run: sys.lumen.gapps_addon=$(gprop sys.lumen.gapps_addon) fs=$(gprop sys.lumen.gapps_addon.fs): $(tail -n 3 "$T/logcat")"
  # the one Google services signal of every model, which the Google sign-in helper starts on
  [ "$(gprop sys.lumen.gapps)" = "mounted:6" ] || fail "boot run: sys.lumen.gapps=$(gprop sys.lumen.gapps), want mounted:6"
  grep -q "^$R/mnt/lumen_gapps_addon erofs .*context=u:object_r:system_file:s0\$" "$T/mounts" || fail "mount: $(cat "$T/mounts")"
  echo "     $(cat "$W/cli.out") ($n files)"
  end
}

python3 "$GSI/release/ota/test/gapps_fixture.py" make "$IMGDIR/gapps_allow.txt" "$W/fx" > /dev/null || { echo "FAIL gapps_fixture.py"; exit 1; }
image "$(ls "$W/fx/zip/"*.zip)" "$W/fx/allow.txt" fixture_zip

REAL=${LF_GAPPS_ZIP:-}
if [ -z "$REAL" ]; then
  for c in "$GSI/lineage/gapps" "$GSI/../gsi/lineage/gapps"; do
    [ -f "$c/MindTheGapps-14.0.0-arm-ATV-full-20240523_191930.zip" ] && { REAL=$c/MindTheGapps-14.0.0-arm-ATV-full-20240523_191930.zip; break; }
  done
fi
if [ -n "$REAL" ] && [ -f "$REAL" ]; then image "$REAL" "$GSI/devices/g0130/image/gapps_allow.txt" real_hb_zip
else echo "skip real_hb_zip (no MindTheGapps arm ATV zip at lineage/gapps)"; fi

# the Z9X: the real MindTheGapps arm64 ATV zip of release/ota/image/gapps_allow.txt (a local input only, never copied;
# LF_GAPPS_ZIP64=PATH, else lineage/gapps of this tree or the main checkout, else ~/Lumen-*/; skipped when absent)
REAL64=${LF_GAPPS_ZIP64:-}
Z64=MindTheGapps-14.0.0-arm64-ATV-full-20240523_192016.zip
if [ -z "$REAL64" ]; then
  for c in "$GSI/lineage/gapps/$Z64" "$GSI/../gsi/lineage/gapps/$Z64" "$HOME"/Lumen-*/"$Z64"; do [ -f "$c" ] && { REAL64=$c; break; }; done
fi
if [ -n "$REAL64" ] && [ -f "$REAL64" ]; then image "$REAL64" "$IMGDIR/gapps_allow.txt" real_z9x_zip
else echo "skip real_z9x_zip (no $Z64)"; fi

# a zip the allow-list does not know: refused, no image
begin refused_other_zip
"$JH/bin/java" -cp "$CLS" org.lumen.dsuinstall.Cli gappsimg "$W/fx/allow.txt" "$(ls "$W/fx/other/"*.zip)" "$W/other.img" > "$W/cli.out" 2>&1 \
  && fail "a zip the allow-list does not know was accepted"
[ ! -e "$W/other.img" ] || fail "an image was left behind"
end

echo "gapps image: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
