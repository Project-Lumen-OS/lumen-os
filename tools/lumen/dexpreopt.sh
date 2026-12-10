#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# dexpreopt.sh: build-time AOT ("speed") of one /system APK of an image, against the SAME boot image that the base
# build put into the base system (plan C10, speed spec 4; Play 6: the design notes,
# the design notes and step 14). One tool for every base: the 64-bit Z9X base on the
# build laptop (the self-build, tools/lumen/dexpreopt_plan.sh) and the 32-bit Play 6 base inside the lineage-builder container (the Play 6
# recipe, devices/g0058/image/steps.tsv).
#
#   bash dexpreopt.sh ISA APK DEVICE_PATH OUTDIR REF_ODEX
#     ISA          arm64 or arm: the instruction set of the base (its soong dexpreopt_<ISA> boot image)
#     APK          the exact APK that goes into the image (signed or not: re-signing keeps classes*.dex
#                  byte-identical, so the vdex dex checksums stay valid)
#     DEVICE_PATH  its final location, e.g. /system/priv-app/LumenHome/LumenHome.apk
#     OUTDIR       gets oat/<ISA>/<Name>.odex and oat/<ISA>/<Name>.vdex
#     REF_ODEX     an odex the base build made (webview.odex of the base): the GC mode (uffd / CMC vs. concurrent
#                  copying) is taken from it, and the new odex must carry the same bootclasspath-checksums, else
#                  the run fails
#
# Flags = the base build's own out/target/product/<PRODUCT>/obj/APPS/webview_intermediates/dexpreopt.sh with
# --compiler-filter=speed: the boot class path, the instruction set variant and features, --android-root and the
# dex2oat binary are read from it (not hard-coded), and --avoid-storing-invocation as soong: without it the odex
# header key 'dex2oat-cmdline' stores this command line, i.e. the build host's paths, in a public image
# (lumen_checks.py oatcheck refuses an odex with that key). Class loader context PCL[] (lumen_checks.py apks refuses
# APKs with <uses-library> for dexpreopt). classes*.dex must be stored and 4-aligned (--copy-dex-files=false).
# lumen_checks.py (oatkey, oatcheck) and apkinfo.py are used read only, next to this script (a staged /work/in) or
# in tools/lumen (the tree). Runs under nice (and ionice when the host has it): the build host is shared.
# Safe failure on the device: a stale or mismatching odex is rejected by ART and the app runs JIT.
# Env: LINEAGE (the Lineage tree on the build laptop: SRC=$LINEAGE, OUT=$LINEAGE/out); without it the container
# layout SRC=/src, OUT=/out; SRC and OUT may be given themselves. PRODUCT (generic_arm64 for arm64, generic for
# arm), FILTER (speed), DEX2OAT (default: the dex2oat that the webview dexpreopt.sh names, else
# $OUT/host/linux-x86/bin/dex2oatd64).
set -euo pipefail
die() { echo "dexpreopt: $*" >&2; exit 1; }
[ $# -eq 5 ] || die "usage: dexpreopt.sh ISA APK DEVICE_PATH OUTDIR REF_ODEX"
ISA=$1; shift
case $ISA in arm64) P0=generic_arm64 ;; arm) P0=generic ;; *) die "ISA must be arm64 or arm, not $ISA" ;; esac
APK=$(cd "$(dirname "$1")" && pwd)/$(basename "$1"); LOC=$2; OUT_DIR=$3; REF=$(cd "$(dirname "$4")" && pwd)/$(basename "$4")
H=$(cd "$(dirname "$0")" && pwd)
LT=$H; [ -f "$LT/lumen_checks.py" ] || LT=$H/../lumen
[ -f "$LT/lumen_checks.py" ] && [ -f "$LT/apkinfo.py" ] || die "no lumen_checks.py / apkinfo.py next to $0 or in tools/lumen"
if [ -n "${LINEAGE:-}" ]; then T=${SRC:-$LINEAGE}; O=${OUT:-$LINEAGE/out}; else T=${SRC:-/src}; O=${OUT:-/out}; fi
PRODUCT=${PRODUCT:-$P0}
FILTER=${FILTER:-speed}
D=$O/soong/dexpreopt_$ISA
WV=$O/target/product/$PRODUCT/obj/APPS/webview_intermediates/dexpreopt.sh
NAME=$(basename "$LOC" .apk)
case $LOC in /system/app/*/*.apk|/system/priv-app/*/*.apk) ;; *) die "unexpected device path $LOC" ;; esac
[ "$(basename "$(dirname "$LOC")")" = "$NAME" ] || die "$LOC: directory and APK name differ"
# --boot-image names locations; the files live in the ISA subdirectory
for f in "$APK" "$REF" "$WV" "$D/dex_bootjars/android/system/framework/$ISA/boot.art" \
         "$D/dex_mainlinejars/android/system/framework/$ISA/boot-framework-adservices.art"; do
  [ -e "$f" ] || die "missing $f"
done
# the boot class path, the ISA details and the dex2oat binary exactly as the base build used them
wv() { tr ' ' '\n' < "$WV" | sed -n "s/^$1\\(.*\\)\$/\\1/p" | head -n 1; }
BCP_HOST=$(wv -Xbootclasspath:)
BCP_DEV=$(wv -Xbootclasspath-locations:)
[ -n "$BCP_HOST" ] && [ -n "$BCP_DEV" ] || die "cannot read the boot class path from $WV"
grep -q -- '--compilation-reason=prebuilt' "$WV" || die "$WV is not the expected dexpreopt script"
[ "$(wv --instruction-set=)" = "$ISA" ] || die "$WV does not compile for --instruction-set=$ISA (not the base of this ISA?)"
VARIANT=$(wv --instruction-set-variant=); FEATURES=$(wv --instruction-set-features=); AROOT=$(wv --android-root=)
[ -n "$VARIANT" ] && [ -n "$FEATURES" ] && [ -n "$AROOT" ] \
  || die "cannot read --instruction-set-variant / --instruction-set-features / --android-root from $WV"
if [ -z "${DEX2OAT:-}" ]; then
  DEX2OAT=$(tr ' ' '\n' < "$WV" | grep -E '/dex2oat[a-z0-9]*$' | head -n 1 || true)
  case $DEX2OAT in /*) ;; ?*) DEX2OAT=$T/$DEX2OAT ;; esac
  [ -n "$DEX2OAT" ] && [ -x "$DEX2OAT" ] || DEX2OAT=$O/host/linux-x86/bin/dex2oatd64
fi
[ -x "$DEX2OAT" ] || die "no dex2oat binary $DEX2OAT"
# --copy-dex-files=false maps classes*.dex from the APK: each must be stored (method 0) and 4-aligned
python3 -B "$LT/apkinfo.py" dex "$APK" | awk -v a="$APK" '
  { n++; if ($4 != 0 || $5 % 4 != 0) { print "dexpreopt: " a ": " $1 " is not stored and 4-aligned (method " $4 ", offset " $5 ")" > "/dev/stderr"; bad = 1 } }
  END { if (n == 0) { print "dexpreopt: " a ": no classes*.dex" > "/dev/stderr"; bad = 1 } exit bad }' \
  || die "$APK cannot be compiled with --copy-dex-files=false"
# GC mode: the same information as the build's uffd_gc_flag.txt (root-only on the laptop) is the
# 'concurrent-copying' key of every odex the build made (false = uffd / CMC)
CC=$(python3 -B "$LT/lumen_checks.py" oatkey "$REF" concurrent-copying)
case $CC in
  false) GC=(--runtime-arg -Xgc:CMC) ;;
  true) GC=() ;;
  *) die "reference odex $REF has no concurrent-copying key" ;;
esac
NICE=(nice -n 19); command -v ionice >/dev/null 2>&1 && NICE+=(ionice -c3)
mkdir -p "$OUT_DIR/oat/$ISA"
OUT_DIR=$(cd "$OUT_DIR" && pwd)
rm -f "$OUT_DIR/oat/$ISA/$NAME.odex" "$OUT_DIR/oat/$ISA/$NAME.vdex"
cd "$T"
ANDROID_LOG_TAGS='*:e' "${NICE[@]}" "$DEX2OAT" \
  --runtime-arg -Xms64m --runtime-arg -Xmx512m \
  --runtime-arg -Xbootclasspath:"$BCP_HOST" \
  --runtime-arg -Xbootclasspath-locations:"$BCP_DEV" \
  --class-loader-context='PCL[]' --stored-class-loader-context='PCL[]' \
  --boot-image="$D/dex_bootjars/android/system/framework/boot.art:$D/dex_mainlinejars/android/system/framework/boot-framework-adservices.art" \
  --dex-file="$APK" --dex-location="$LOC" \
  --oat-file="$OUT_DIR/oat/$ISA/$NAME.odex" \
  --android-root="$AROOT" \
  --instruction-set="$ISA" --instruction-set-variant="$VARIANT" --instruction-set-features="$FEATURES" \
  --no-generate-debug-info --generate-build-id --abort-on-hard-verifier-error --force-determinism \
  --no-inline-from=core-oj.jar ${GC[@]+"${GC[@]}"} \
  --copy-dex-files=false --compiler-filter="$FILTER" --generate-mini-debug-info \
  --avoid-storing-invocation \
  --compilation-reason=prebuilt -j2
[ -s "$OUT_DIR/oat/$ISA/$NAME.odex" ] && [ -s "$OUT_DIR/oat/$ISA/$NAME.vdex" ] || die "dex2oat produced no odex/vdex for $NAME"
python3 -B "$LT/lumen_checks.py" oatcheck "$OUT_DIR/oat/$ISA/$NAME.odex" "$REF" "$FILTER"
ls -la "$OUT_DIR/oat/$ISA/$NAME.odex" "$OUT_DIR/oat/$ISA/$NAME.vdex"
