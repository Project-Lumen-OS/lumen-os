#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# build_native.sh: build libz9xairplay.so for arm64-v8a and armeabi-v7a with the Android NDK, without the network.
# ./gradlew app -Papp=LumenAirPlay brings the sources and the NDK and runs it (image-plan/gradle/apps.gradle.kts). By hand:
#
#   ANDROID_NDK=<the NDK r29> THIRD_PARTY=<the sources of others> OUT=<a new directory> sh apps/airplay/jni/build_native.sh
#
# Inputs, only read:
#   THIRD_PARTY/{UxPlay,libplist,boringssl,alac}   the content of the four archives airplay-* of inputs.lock, which NOTICE names too
#   jni/patches/uxplay/*.patch       applied to a copy of UxPlay/lib  (patch -p1, no fuzz)
#   jni/patches/alac/*.patch         applied to a copy of alac/codec  (patch -p1, no fuzz)
#   jni/glue/                        our JNI glue (GPL-3.0)
#
# Result: OUT/<abi>/libz9xairplay.so, only if every check of the libraries holds:
#   NEEDED  subset of libandroid liblog libmediandk libaaudio libm libdl libc (.so)
#   no TEXTREL, every PT_LOAD aligned to 0x4000 (16 KB pages), SONAME libz9xairplay.so,
#   the only exported dynamic symbol is JNI_OnLoad, armeabi-v7a is EABI5, RegisterNatives
#   table present (string check of the Java method names and signatures),
#   no directory of this computer in it, also not in the debug information that is cut off.
#
# JOBS is the number of compilers (all processors), WORK a directory for what lies in between (a temporary one).
set -eu

die() { echo "build_native: $*" >&2; exit 1; }
log() { echo "build_native: $*"; }

JNI=$(cd "$(dirname "$0")" && pwd)
TP=$(cd "${THIRD_PARTY:?names the directory with UxPlay, libplist, boringssl and alac}" && pwd)
NDK=${ANDROID_NDK:?names the Android NDK}
: "${OUT:?names the directory for the libraries}"
JOBS=${JOBS:-$(nproc 2>/dev/null || sysctl -n hw.ncpu 2>/dev/null || echo 4)}
ABIS="arm64-v8a armeabi-v7a"

# The compilers see every file below LINK, so no place of this computer gets into the libraries. GNU make cannot take a
# path with a space, and a link in the temporary directory has none.
LINK=$(mktemp -d "${TMPDIR:-/tmp}/airplay.XXXXXX")
trap 'rm -rf "$LINK" ${OWN:+"$OWN"}' EXIT
trap 'exit 130' INT TERM
[ -n "${WORK:-}" ] || { OWN=$(mktemp -d "${TMPDIR:-/tmp}/airplay-work.XXXXXX"); WORK=$OWN; }

# ---- 1. inputs ------------------------------------------------------------------------
[ -x "$NDK/ndk-build" ] || die "no NDK at $NDK"
NDK=$(cd "$NDK" && pwd)
TC=$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin 2>/dev/null | head -1)
READELF=$TC/llvm-readelf
NM=$TC/llvm-nm
[ -x "$READELF" ] && [ -x "$NM" ] || die "no llvm-readelf and llvm-nm in $NDK"
command -v patch > /dev/null || die "the program patch is missing"
for d in UxPlay/lib libplist/src libplist/libcnary boringssl/gen/sources.mk alac/codec; do
  [ -e "$TP/$d" ] || die "no $TP/$d, see the archives airplay-* in inputs.lock"
done

# ---- 2. patched source copies -----------------------------------------------------------
B=$WORK/build
rm -rf "$B"
mkdir -p "$B"
apply_patches() { # $1 = dir to patch, $2 = patch dir
  for p in "$2"/*.patch; do
    [ -f "$p" ] || continue
    log "patch $(basename "$p")"
    (cd "$1" && patch -p1 --forward --fuzz=0 --no-backup-if-mismatch -s < "$p") || die "patch failed: $p"
  done
  if find "$1" -name '*.rej' | grep -q .; then die "rejects in $1"; fi
}
cp -R "$TP/UxPlay/lib" "$B/uxplay-lib"
rm -rf "$B/uxplay-lib/dns_sd" "$B/uxplay-lib/mdnsd"   # never built (NsdManager is used)
apply_patches "$B/uxplay-lib" "$JNI/patches/uxplay"
mkdir -p "$B/alac-codec"
cp "$TP"/alac/codec/*.c "$TP"/alac/codec/*.cpp "$TP"/alac/codec/*.h "$B/alac-codec/"
apply_patches "$B/alac-codec" "$JNI/patches/alac"

# ---- 3. ndk-build ------------------------------------------------------------------------
ln -s "$JNI" "$LINK/jni"
ln -s "$TP" "$LINK/third_party"
ln -s "$(cd "$B" && pwd)" "$LINK/build"
log "ndk-build -j$JOBS ($ABIS)"
# It starts in LINK, for the compilers write down the directory that they are started in. Nobody sees it in the finished
# library, but the build ID is made before the debug information goes, so another directory would give another one.
(cd "$LINK" && "$NDK/ndk-build" -j"$JOBS" \
  NDK_PROJECT_PATH="$LINK" \
  APP_BUILD_SCRIPT="$LINK/jni/Android.mk" \
  NDK_APPLICATION_MK="$LINK/jni/Application.mk" \
  NDK_OUT="$LINK/build/obj" NDK_LIBS_OUT="$LINK/build/libs" \
  Z9X_ROOT="$LINK" Z9X_BUILD="$LINK/build" \
  ${V:+V=1}) >"$B/ndk-build.log" 2>&1 || { tail -60 "$B/ndk-build.log" >&2; die "ndk-build failed"; }

# ---- 4. ELF checks ----------------------------------------------------------------------
ALLOWED_NEEDED="libandroid.so liblog.so libmediandk.so libaaudio.so libm.so libdl.so libc.so"
# Java side (org.lumen.airplay.NativeBridge) that the RegisterNatives table must match.
JNI_METHODS="create start txt raopServiceName setSurface disconnectAll setOutputMuted updatePlaybackInfo isRunning stop destroy"
JNI_SIGS="(Lorg/lumen/airplay/NativeBridge\$Callback;[BLjava/lang/String;Ljava/lang/String;IIZZZIIII)J
(JI)I
(JI)[Ljava/lang/String;
(J)Ljava/lang/String;
(JLandroid/view/Surface;)V
(J)V
(JZ)V
(JFFFZ)V
(J)Z"

check_so() { # $1 abi, $2 so
  abi=$1; so=$2
  [ -f "$so" ] || die "$abi: $so not built"
  needed=$("$READELF" -d "$so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')
  for n in $needed; do
    case " $ALLOWED_NEEDED " in *" $n "*) ;; *) die "$abi: NEEDED $n is not an NDK stable lib" ;; esac
  done
  soname=$("$READELF" -d "$so" | sed -n 's/.*(SONAME).*\[\(.*\)\]/\1/p')
  [ "$soname" = libz9xairplay.so ] || die "$abi: SONAME is '$soname'"
  if "$READELF" -d "$so" | grep -q TEXTREL; then die "$abi: has TEXTREL"; fi
  for place in "$LINK" "$NDK"; do
    if grep -qF -- "$place" "$B/obj/local/$abi/libz9xairplay.so"; then die "$abi: the library knows the place $place, so it is another one elsewhere"; fi
  done
  bad=$("$READELF" -lW "$so" | awk '$1=="LOAD" && $NF!="0x4000"{print $NF}')
  [ -z "$bad" ] || die "$abi: PT_LOAD alignment $bad (need 0x4000)"
  exports=$("$NM" -D --defined-only "$so" | awk '{print $NF}' | sort -u | tr '\n' ' ')
  [ "$exports" = "JNI_OnLoad " ] || die "$abi: exported symbols are: $exports"
  # c++_static: no libc++ symbols may be imported (libc's __cxa_atexit/__cxa_finalize are fine)
  undef_cxx=$("$NM" -D --undefined-only "$so" | awk '{print $NF}' | grep -E '^_Z' || true)
  [ -z "$undef_cxx" ] || die "$abi: undefined C++ runtime symbols: $undef_cxx"
  if [ "$abi" = armeabi-v7a ]; then
    flags=$("$READELF" -h "$so" | sed -n 's/^ *Flags: *\(0x[0-9a-fA-F]*\).*/\1/p')
    case $flags in 0x5000*) ;; *) die "$abi: e_flags $flags is not EABI5" ;; esac
  fi
  for m in $JNI_METHODS; do
    "$READELF" -p .rodata "$so" | grep -q "] *$m\$" || die "$abi: JNI method name '$m' missing"
  done
  echo "$JNI_SIGS" | while IFS= read -r s; do
    "$READELF" -p .rodata "$so" | grep -qF "] $s" || "$READELF" -p .rodata "$so" | grep -qF "$s" \
      || die "$abi: JNI signature '$s' missing"
  done
  log "$abi: OK  NEEDED=[$(echo $needed)]  size=$(wc -c < "$so" | tr -d ' ') bytes"
}

for abi in $ABIS; do
  check_so "$abi" "$B/libs/$abi/libz9xairplay.so"
done

# ---- 5. result ---------------------------------------------------------------------------
for abi in $ABIS; do
  mkdir -p "$OUT/$abi"
  cp "$B/libs/$abi/libz9xairplay.so" "$OUT/$abi/libz9xairplay.so"
done
