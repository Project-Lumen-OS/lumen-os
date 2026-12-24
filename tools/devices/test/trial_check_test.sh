#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# tools/devices/trial_check.py on small erofs images made here: the shared reader (blobs.conf), the X50 family's
# older reader, no stock-slot reader, an unreadable file, a folder that spans several blocks, compressed and plain
# images, and a catalog whose trial builds are checked (a computer-only build is not). Needs mkfs.erofs: MKFS_EROFS,
# PATH, or installer/tools/erofs-utils/<os>/mkfs.erofs of the tree; without it the test is red.
#   sh tools/devices/test/trial_check_test.sh            (TRIAL_CHECK=FILE tests another copy of the script)
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../.." && pwd)
TC=${TRIAL_CHECK:-$G/tools/devices/trial_check.py}
MK=${MKFS_EROFS:-$(command -v mkfs.erofs 2>/dev/null)}
for d in linux-x86_64 darwin-arm64 darwin-x86_64; do
  [ -n "$MK" ] || { [ -x "$G/installer/tools/erofs-utils/$d/mkfs.erofs" ] && MK=$G/installer/tools/erofs-utils/$d/mkfs.erofs; }
done
[ -n "$MK" ] || { echo "trial_check_test: FAIL no mkfs.erofs (set MKFS_EROFS)"; exit 2; }
W=$(mktemp -d "${TMPDIR:-/tmp}/trial_check_test.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
PASS=0; FAIL=0

# img NAME OPTS FILE...: an erofs image W/rel/NAME of a system root holding these files (OPTS: z = lz4hc)
img() {
  n=$1; z=$2; shift 2
  r=$W/root_$n; rm -rf "$r"; mkdir -p "$r/system/etc/init" "$r/system/bin"
  echo "ro.build.type=user" > "$r/system/build.prop"
  for f in "$@"; do mkdir -p "$(dirname "$r/$f")"; echo "$f" > "$r/$f"; done
  set -- -T0
  [ "$z" = z ] && set -- "$@" -zlz4hc
  mkdir -p "$(dirname "$W/rel/$n")"
  "$MK" "$@" "$W/rel/$n" "$r" >/dev/null 2>&1 || { echo "mkfs.erofs failed for $n"; exit 2; }
}
# check NAME WANT_RC WANT_LINE... (each a fixed string of the output); NOT:STRING must not be there
check() {
  name=$1; want=$2; shift 2
  rc=0; python3 -B "$TC" $ARGS > "$W/out" 2>&1 || rc=$?
  bad=
  [ "$rc" = "$want" ] || bad="rc $rc, want $want"
  for s in "$@"; do
    case "$s" in
      NOT:*) grep -qF -- "${s#NOT:}" "$W/out" && bad="${bad:+$bad; }has '${s#NOT:}'" ;;
      *) grep -qxF -- "$s" "$W/out" || bad="${bad:+$bad; }no line '$s'" ;;
    esac
  done
  if [ -z "$bad" ]; then PASS=$((PASS + 1)); echo "ok   $name"
  else FAIL=$((FAIL + 1)); echo "FAIL $name: $bad"; sed 's/^/     | /' "$W/out"; fi
}

SHARED="system/etc/lumen/lumen_blobs.sh system/etc/lumen/blobs.conf system/etc/init/lumen_blobs.rc"
img z9x-1.0.11-beta9/new.img z $SHARED system/etc/init/lumen_gapps_addon.rc
img z9x-1.0.10/old.img z system/etc/lumen/lumen_blobs.sh system/etc/init/lumen_blobs.rc system/etc/init/lumen_gapps_addon.rc
img x50-1.0.10-beta7/x50.img z system/etc/lumen/x50_blobs.sh system/etc/lumen/blobs_stock_dsu.sh
img rs30-1.0.10-beta6/rs30.img - $SHARED
many=; i=0; while [ $i -lt 400 ]; do many="$many system/etc/lumen/a$i.txt"; i=$((i + 1)); done
img big/big.img z $many system/etc/lumen/zz_last system/etc/lumen/blobs.conf
mkdir -p "$W/rel/bad"; head -c 70000 /dev/urandom > "$W/rel/bad/bad.img"

R=$W/rel
ARGS="image $R/z9x-1.0.11-beta9/new.img"; check image_shared 0 "TRIAL - - new.img vendor=stock google=install shared reader" "TRIAL_CHECK ok: 1 builds"
ARGS="image $R/z9x-1.0.10/old.img"; check image_none 1 "TRIAL - - old.img vendor=none google=install no stock-slot reader" \
  "TRIAL_CHECK 1 of 1 builds give a trial without the vendor files"
ARGS="image $R/x50-1.0.10-beta7/x50.img"; check image_x50_reader 0 "TRIAL - - x50.img vendor=stock google=none x50 reader"
ARGS="image $R/rs30-1.0.10-beta6/rs30.img"; check image_plain 0 "TRIAL - - rs30.img vendor=stock google=none shared reader"
ARGS="image $R/big/big.img"; check image_big_folder 0 "TRIAL - - big.img vendor=stock google=none shared reader"
ARGS="image $R/bad/bad.img"; check image_unreadable 1 "TRIAL - - bad.img vendor=unknown google=none unreadable: not erofs"
ARGS="image $R/none/none.img"; check image_missing 1 "TRIAL_CHECK 1 of 1 builds give a trial without the vendor files"
ARGS="image"; check usage 2
ARGS="catalog $W/cat.json --to $R"; check usage_flag 2

U=https://github.com/Project-Lumen-OS/lumen-os/releases/download
cat > "$W/cat.json" <<EOF
{"kind": "lumen-installer-catalog", "serial": 1, "models": [
 {"model": "G0058", "builds": [{"version": "1.0.10", "channel": "stable", "way": "computer", "image": "$U/play6-1.0.10/p6.img"}]},
 {"model": "G0082", "builds": [
   {"version": "1.0.10", "channel": "stable", "way": "trial", "image": "$U/z9x-1.0.10/old.img"},
   {"version": "1.0.11-beta9", "channel": "beta", "way": "trial", "image": "$U/z9x-1.0.11-beta9/new.img"}]},
 {"model": "G0111", "builds": [{"version": "1.0.10-beta7", "channel": "beta", "way": "trial", "image": "$U/x50-1.0.10-beta7/x50.img"}]}]}
EOF
ARGS="catalog $W/cat.json --from $R"
check catalog_mixed 1 "TRIAL G0082 stable 1.0.10 vendor=none google=install no stock-slot reader" \
  "TRIAL G0082 beta 1.0.11-beta9 vendor=stock google=install shared reader" \
  "TRIAL G0111 beta 1.0.10-beta7 vendor=stock google=none x50 reader" \
  "TRIAL_CHECK 1 of 3 builds give a trial without the vendor files" NOT:G0058
sed '/"1.0.10", "channel": "stable", "way": "trial"/d' "$W/cat.json" > "$W/cat_good.json"
ARGS="catalog $W/cat_good.json --from $R"; check catalog_good 0 "TRIAL_CHECK ok: 2 builds" NOT:"vendor=none"
sed 's|x50-1.0.10-beta7/x50.img|x50-1.0.10-beta7/gone.img|' "$W/cat_good.json" > "$W/cat_gone.json"
ARGS="catalog $W/cat_gone.json --from $R"; check catalog_gone_image 1 "TRIAL_CHECK 1 of 2 builds give a trial without the vendor files"
grep -q 'vendor=unknown' "$W/out" || { FAIL=$((FAIL + 1)); echo "FAIL catalog_gone_image: no vendor=unknown line"; }

# the 64 KiB block cache: reads inside, across and past the blocks (a published image is read over HTTP ranges)
python3 -B - "$TC" > "$W/out" 2>&1 <<'EOF'
import importlib.util, sys
spec = importlib.util.spec_from_file_location("tc", sys.argv[1])
tc = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tc)
data = bytes(range(256)) * 800
calls = []
g = tc.cached(lambda off, n: calls.append(off) or data[off:off + n])
ok = g(70000, 10) == data[70000:70010] and g(65530, 20) == data[65530:65550] and g(140000, 5) == data[140000:140005]
ok = ok and g(70010, 4) == data[70010:70014] and sorted(set(calls)) == [0, 65536, 131072] and len(calls) == 3
print("cache " + ("right" if ok else "WRONG %s" % calls))
try:
    g(len(data) - 2, 10)
    print("read past the end accepted")
except OSError:
    print("read past the end refused")
EOF
if grep -qx "cache right" "$W/out" && grep -qx "read past the end refused" "$W/out"; then PASS=$((PASS + 1)); echo "ok   cached_blocks"
else FAIL=$((FAIL + 1)); echo "FAIL cached_blocks"; sed 's/^/     | /' "$W/out"; fi
# a cut image: the lookup must say it cannot read it, never \"no reader\"
head -c 1200 "$R/z9x-1.0.11-beta9/new.img" > "$R/bad/cut.img"
ARGS="image $R/bad/cut.img"; check image_cut 1 NOT:"vendor=none" NOT:"vendor=stock"
grep -q '^TRIAL - - cut.img vendor=unknown google=none unreadable: ' "$W/out" || { FAIL=$((FAIL + 1)); echo "FAIL image_cut: no vendor=unknown line"; }

echo "trial_check_test: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
