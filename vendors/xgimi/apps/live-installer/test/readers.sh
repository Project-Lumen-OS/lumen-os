#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# readers.sh: what the programs of an image and erofs-utils say about what the installer writes. The installer checks its own work
# with its own readers, so a fault in both would stay unseen. No projector, only made-up files:
#   - release/ota/image/lumen_blobs.sh takes the partition with the files of the stock, for the list of every reader, and after a whole install
#   - fsck.erofs, dump.erofs and lumen_gapps_addon.sh take the image of Google services (gapps_image_tests.sh)
#   - lumen_ota.sh goes back to the stock that an install has recorded, when the new system never starts
#   sh vendors/xgimi/apps/live-installer/test/readers.sh
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
GSI=$(cd "$HERE/../../../../.." && pwd)
JH=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null)}
[ -x "$JH/bin/javac" ] || { echo "no JDK 21"; exit 1; }
W=$(mktemp -d "${TMPDIR:-/tmp}/readers.XXXXXX") || exit 1
trap 'rm -rf "$W"' EXIT
trap 'exit 1' HUP INT TERM
RC=0
C=$W/c; BIN=$W/bin

# the installer and the made-up projectors of its tests, without the tests themselves
P=org/lumen/dsuinstall; M=$GSI/apps/core
"$JH/bin/javac" -nowarn -implicit:class -d "$C" \
  -sourcepath "$HERE/../src:$HERE/java:$M/lumen-snapshot/src:$M/lumen-download/src:$M/lumen-icons/src:$M/lumen-privacy/src:$M/lumen-system/src:$GSI/vendors/xgimi/modules/lumen-fwcopy/src" \
  "$HERE/java/$P/Cli.java" 2> "$W/javac" || { cat "$W/javac"; exit 1; }
cli() { "$JH/bin/java" -Djava.io.tmpdir="$W" -Davbtool="$GSI/tools/sign/third_party/avbtool.py" -cp "$C" org.lumen.dsuinstall.Cli "$@"; }

mkdir -p "$BIN"
for f in getprop setprop log timeout mount chcon chown; do cp "$GSI/release/ota/test/stubs/$f" "$BIN/$f"; chmod 755 "$BIN/$f"; done
lines() { awk '$1 !~ /^#/ && $1 !~ /^set=/ && NF >= 3' "$1"; }

# reads NAME ALLOW ITS_NAME_IN_THE_IMAGE CONF PARTITION: the reader of the image binds every file of the list
reads() {
  T=$W/$1.t; R=$W/$1.root
  mkdir -p "$T" "$R/system/etc/lumen" "$R/dev/block/mapper" "$R/mnt"
  cp "$2" "$R/system/etc/lumen/$3"; cp "$4" "$R/system/etc/lumen/blobs.conf"; cp "$5" "$R/dev/block/mapper/lumen_blobs_b"
  lines "$2" | awk '{ t = "/system/" $2; for (i = 4; i <= NF; i++) if ($i ~ /^bind=/) t = substr($i, 6); print t }' |
    while read -r t; do mkdir -p "$(dirname "$R$t")"; case "$t" in /system/*) : > "$R$t" ;; *) echo "own $t" > "$R$t" ;; esac; done
  echo ro.boot.slot_suffix=_b > "$T/props"
  for f in setprop.log logcat binds mount.log; do : > "$T/$f"; done
  out=$(env Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" sh "$GSI/release/ota/image/lumen_blobs.sh" 2>&1)
  st=$(Z9X_T=$T "$BIN/getprop" sys.lumen.blobs); eye=$(Z9X_T=$T "$BIN/getprop" sys.lumen.nui)
  n=$(grep -c . "$T/binds"); want=$(lines "$2" | grep -c .)
  if [ "$st" = ok ] && [ "$n" = "$want" ] && [ -z "$out" ] && { [ "$1" != x50 ] || [ "$eye" = ok ]; }; then echo "ok   $1: $n of $want files"
  else echo "FAIL $1: state '$st', $n of $want files, eye protection '$eye', output '$out'"; tail -3 "$T/logcat"; RC=1; fi
}

echo "== the files of the stock, by the list and the settings of each reader"
B=release/ota/image
for m in "z9x $B/blobs_allow.txt $B/blobs.conf blobs_allow.txt 4194304" \
         "hb vendors/xgimi/lines/hb/image/blobs_allow.txt vendors/xgimi/lines/hb/image/blobs.conf blobs_allow.txt 4194304" \
         "x50 vendors/xgimi/lines/x50/image/x50_blobs_allow.txt vendors/xgimi/platforms/mt9681/image/blobs.conf x50_blobs_allow.txt 16777216"; do
  set -- $m
  mkdir -p "$W/$1.files"
  python3 "$GSI/release/ota/test/blobs_fixture.py" allow "$GSI/$2" "$W/$1.allow" "$W/$1.files" && cli blobs "$W/$1.allow" "$W/$1.files" "$W/$1.img" "$5" ||
    { echo "FAIL $1: not made"; RC=1; continue; }
  reads "$1" "$W/$1.allow" "$4" "$GSI/$3" "$W/$1.img"
done

echo "== after a whole install"
for m in z9x hb; do mkdir -p "$W/$m.installed"; cli install $m "$W/$m.installed" || { echo "FAIL install $m"; RC=1; }; done
reads z9x.after "$W/z9x.installed/allow.txt" blobs_allow.txt "$GSI/$B/blobs.conf" "$W/z9x.installed/lumen_blobs_b.img"

echo "== the way back to the recorded stock when the new system never starts"
if LF_ENGINE_FIXTURE="$W/hb.installed" SH=sh sh "$GSI/tools/devices/test/lumen_ota_test.sh" hb:first_engine > "$W/ota.log" 2>&1 \
   && grep -q '^ok   hb:first_engine$' "$W/ota.log" && grep -q '^ok   hb:first_engine_table$' "$W/ota.log"; then echo "ok   lumen_ota.sh"
else echo "FAIL lumen_ota.sh:"; tail -8 "$W/ota.log"; RC=1; fi

echo "== the image of Google services"
bash "$HERE/gapps_image_tests.sh" "$C" || RC=1
exit $RC
