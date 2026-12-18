#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Builds the Google sign-in helper for the images with the Android NDK on a builder (NDK at $NDK, default
# ~/lumen-tools/ndk-r27c/android-ndk-r27c). API 29: every Lumen base is Android 14, both files need only bionic +
# liblog. Reproducible (no timestamps, --build-id=sha1): the image recipes pin the sha256 of these outputs.
#   sh lineage/gmsprops/build.sh OUTDIR          (the images: OUTDIR = build/gmsprops, tools/build/gmsprops.py)
#     OUTDIR/arm/liblumen_gmsprops.so, OUTDIR/arm/lumen_gmsprops       32-bit userspace (HB, Play 6, RS30, MIRA) and
#                                                                     the 32-bit zygote of a 64-bit one
#     OUTDIR/arm64/liblumen_gmsprops.so, OUTDIR/arm64/lumen_gmsprops   64-bit userspace (Z9X, RS 20, X50 family, Titan)
#     OUTDIR/proof/liblumen_gmsprops.so                               arm64 runtime proof variant (debug switch)
#     OUTDIR/SHA256SUMS
#   sh lineage/gmsprops/build.sh OUTDIR emu      the same sources and flags for the x86_64 emulator smoke
#     OUTDIR/x86/..., OUTDIR/x86_64/...                               (test/emu_smoke.sh), never in an image
# Then checks: the library exports exactly the three property functions, NEEDED only libc, libdl, liblog, and has
# its constructor; the helper is a PIE that needs only libc and liblog.
set -eu
D=$(cd "$(dirname "$0")" && pwd)
OUT=${1:?usage: build.sh OUTDIR [emu]}
NDK=${NDK:-$HOME/lumen-tools/ndk-r27c/android-ndk-r27c}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
[ -x "$TC/clang" ] || { echo "no NDK clang at $TC" >&2; exit 2; }
case ${2:-} in
    "") ARCHS="arm:armv7a-linux-androideabi29 arm64:aarch64-linux-android29"; PROOF=proof ;;
    emu) ARCHS="x86:i686-linux-android29 x86_64:x86_64-linux-android29"; PROOF= ;;
    *) echo "usage: build.sh OUTDIR [emu]" >&2; exit 2 ;;
esac
C="-O2 -std=c11 -Wall -Wextra -Werror -Wno-unused-parameter -ffile-prefix-map=$D=. -Wl,--build-id=sha1"
L="-shared -fPIC -fvisibility=hidden -Wl,--exclude-libs,ALL -Wl,-z,relro,-z,now -Wl,--version-script=$D/src/exports.map -llog -ldl"
B="-fPIE -pie -Wl,-z,relro,-z,now -llog"
LIB="$D/src/gmsprops_conf.c $D/src/gmsprops_hook.c"
BIN="$D/src/gmsprops_conf.c $D/src/gmsprops_checkin.c $D/src/gmsprops_init.c"
DIRS=
for a in $ARCHS; do
    dir=${a%%:*}; tgt=${a#*:}; DIRS="$DIRS $dir"
    mkdir -p "$OUT/$dir"
    "$TC/clang" --target=$tgt $C $L -o "$OUT/$dir/liblumen_gmsprops.so" $LIB
    "$TC/clang" --target=$tgt $C $B -o "$OUT/$dir/lumen_gmsprops" $BIN
    "$TC/llvm-strip" --strip-unneeded "$OUT/$dir/lumen_gmsprops"
done
if [ -n "$PROOF" ]; then
    # the runtime proof variant (the GMS props design notes, section 5): debug switch, data in /data/local/tmp
    mkdir -p "$OUT/proof"
    "$TC/clang" --target=aarch64-linux-android29 $C $L -DSWITCH='"debug.lumen.gms_compat"' \
        -DSYS_FILE='"/data/local/tmp/gmsp/gms_props.conf"' -DDATA_FILE='"/data/local/tmp/gmsp/none"' \
        -o "$OUT/proof/liblumen_gmsprops.so" $LIB
    DIRS="$DIRS proof"
fi
for dir in $DIRS; do
    so=$OUT/$dir/liblumen_gmsprops.so
    exp=$("$TC/llvm-nm" -D --defined-only "$so" | awk '$2 ~ /[TW]/ {print $3}' | sort | tr '\n' ' ')
    [ "$exp" = "__system_property_get __system_property_read __system_property_read_callback " ] ||
        { echo "unexpected exports in $so: $exp" >&2; exit 1; }
    need=$("$TC/llvm-readelf" -d "$so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p' | sort | tr '\n' ' ')
    [ "$need" = "libc.so libdl.so liblog.so " ] || { echo "unexpected NEEDED in $so: $need" >&2; exit 1; }
    "$TC/llvm-readelf" -S "$so" | grep -q init_array || { echo "no constructor in $so" >&2; exit 1; }
    b=$OUT/$dir/lumen_gmsprops
    [ "$dir" = proof ] && continue
    "$TC/llvm-readelf" -h "$b" | grep -q 'Type: *DYN' || { echo "$b is not a PIE" >&2; exit 1; }
    need=$("$TC/llvm-readelf" -d "$b" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p' | sort | tr '\n' ' ')
    case "$need" in "libc.so liblog.so "|"libc.so libdl.so liblog.so ") ;;
        *) echo "unexpected NEEDED in $b: $need" >&2; exit 1 ;; esac
done
(cd "$OUT" && for dir in $DIRS; do sha256sum "$dir"/*; done > SHA256SUMS && cat SHA256SUMS)
