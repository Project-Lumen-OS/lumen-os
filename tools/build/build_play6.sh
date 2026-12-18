#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# build_play6.sh: build the APKs of the Play 6 port with the Play 6 platform key (the design notes
# 2.1 rule S1, section 5 check B). Mac only, no device, no network.
#
#   tools/build/build_play6.sh
#
# 1. assembles the projector app from its recipe devices/g0058/app/LumenProjector.layers
#    (tools/devices/assemble_app.py: apps/LumenProjector/core by its FILES and HidlCaller, then
#    apps/LumenProjector on top) into OUT_DIR/tree/LumenProjector; a recipe error stops the build
# 2. checks H (check_play6_hal.py) and K (check_handshake.py) on that assembled tree, and F (check_forks.py);
#    any red stops the build
# 3. apps/build_apk.sh for the assembled LumenProjector, LumenFrameworkOverlay, the updater (apps/updater) and
#    LumenTvSettingsOverlay (their recipes), signed with the Play 6 platform key -> build/play6/<App>.apk
# 4. the shared screen mirroring receiver apps/miracast (Java only, the version of its 1.0.11 line: its manifest
#    names none) and its Wi-Fi Direct device type overlay apps/overlays/wifip2p, the same sources as the Z9X image,
#    on the Play 6 platform key -> build/play6/LumenMiracast.apk, build/play6/LumenWifiP2pOverlay.apk
#
# Key (S1: never a certificate a Z9X image trusts):
#   KEY_PK8  default ~/.lumen-keys/play6/platform.pk8 (made by tools/devices/gen_device_keys.sh; the private key
#            stays on the Mac and outside this tree)
#   KEY_PEM  default tools/play6/certs/platform.x509.pem (the public cert, the only part in the tree)
# Refused: a key file inside the project tree, the public AOSP test certs (apps/sdk/platform.x509.pem,
# tools/sign/testcerts) and every Lumen release cert of tools/sign/release_certs/FINGERPRINTS.txt.
# build_apk.sh verifies after signing that the APK's signer is exactly KEY_PEM.
# OUT_DIR (default build/play6) takes the APKs; each app builds in OUT_DIR/apk/<App> (wiped by build_apk.sh),
# so apps/Play6*/build is not used. OUT_DIR/tree/LumenProjector is the assembled projector tree (rewritten each run).
# HOME_SRC=1 also builds Lumen Home from its source (apps/home) with the Play 6 key -> OUT_DIR/LumenHome.apk,
# for a test image that carries a Home newer than the Z9X pin (build_test.sh --home-src); TVINPUT_SRC=1 the same
# for the TV input app (apps/tvinput -> OUT_DIR/LumenTvInput.apk, build_test.sh --tvinput-src), SETUP_SRC=1 for
# Lumen Setup (apps/setup -> OUT_DIR/LumenSetup.apk, build_test.sh --setup-src). Such a source
# build keeps the version of its pin: a manifest without versionCode / versionName (LumenTvInput) gets the pin's
# (aapt2 dump badging of devices/g0082/pins/<App>.apk, as z9x_gate.sh rebuilds it); a manifest that has them keeps
# them. The Z9X pins in devices/g0082/pins and the Z9X image are not touched.
set -euo pipefail
die() { echo "build_play6: $*" >&2; exit 1; }
G=$(cd "$(dirname "$0")/../.." && pwd)
OUT=${OUT_DIR:-$G/build/play6}
KEY_PK8=${KEY_PK8:-$HOME/.lumen-keys/play6/platform.pk8}
KEY_PEM=${KEY_PEM:-$G/tools/play6/certs/platform.x509.pem}

# the projector app is built from its recipe: the shared files are never copied into apps/LumenProjector
TREE=$OUT/tree/LumenProjector
python3 -B "$G/tools/devices/assemble_app.py" --device g0058 --app LumenProjector --out "$TREE" \
  || die "devices/g0058/app/LumenProjector.layers does not assemble"
python3 -B "$G/vendors/xgimi/hal/play6-hidl/test/check_play6_hal.py" "$TREE" || die "check H failed"
python3 -B "$G/vendors/xgimi/hal/play6-hidl/test/check_handshake.py" "$TREE" || die "check K failed"
python3 -B "$G/tools/devices/check_forks.py" --device g0058 || die "check F failed"

[ -f "$KEY_PK8" ] || die "no Play 6 private key $KEY_PK8 (decision O1: tools/devices/gen_device_keys.sh)"
[ -f "$KEY_PEM" ] || die "no Play 6 certificate $KEY_PEM"
KD=$(cd "$(dirname "$KEY_PK8")" && pwd -P)
case $KD in   # the same rule as tools/sign/gen_keys.sh
  *"XGIMI PLAY 6"*|*/gsi/*|*/gsi) die "the private key $KEY_PK8 lies inside the project tree" ;;
esac
FP=$(openssl x509 -in "$KEY_PEM" -outform DER | shasum -a 256 | cut -d' ' -f1)
for c in "$G/apps/sdk/platform.x509.pem" "$G"/tools/sign/testcerts/*.x509.pem; do
  [ -f "$c" ] || continue
  [ "$(openssl x509 -in "$c" -outform DER | shasum -a 256 | cut -d' ' -f1)" != "$FP" ] \
    || die "$KEY_PEM is the public AOSP test cert $(basename "$c") (rule S1)"
done
if grep -qi "$FP" "$G/tools/sign/release_certs/FINGERPRINTS.txt"; then
  die "$KEY_PEM is a Lumen release cert (rule S1)"
fi
echo "build_play6: Play 6 platform cert SHA-256 $FP"

mkdir -p "$OUT"
for app in LumenProjector LumenFrameworkOverlay LumenTvSettingsOverlay LumenUpdater; do
  d=$(python3 -B "$G/tools/devices/assemble_app.py" --root "$G" --app-dir "$app") || die "$app: cannot read apps/app_dirs.tsv"
  src=$G/$d
  # the projector app has no source folder of its own since the one-projector refactor: its tree is the assembled recipe
  [ "$app" = LumenProjector ] && src=$TREE
  [ -d "$src" ] || continue
  # an app with a Play 6 recipe is assembled from it: the updater (devices/g0058/app/LumenUpdater.layers, the shared
  # module apps/core/lumen-updater plus the Play 6 Target and manifest), the framework RRO
  # (devices/g0058/app/LumenFrameworkOverlay.layers: apps/overlays/framework plus devices/g0058/overlays/framework)
  # and the TvSettings RRO (devices/g0058/app/LumenTvSettingsOverlay.layers: apps/overlays/tvsettings plus
  # devices/g0058/overlays/tvsettings)
  if [ "$app" != LumenProjector ] && [ -f "$G/devices/g0058/app/$app.layers" ]; then
    src=$OUT/tree/$app
    python3 -B "$G/tools/devices/assemble_app.py" --device g0058 --app "$app" --out "$src" --quiet \
      || die "the $app recipe does not assemble"
  fi
  BUILD_DIR="$OUT/apk/$app" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" \
    sh "$G/apps/build_apk.sh" "$src" "$OUT/$app.apk"
done
# the receivers of every Lumen projector, no per-model copy: AirPlay with the casting screen from its recipe
# (apps/airplay/app.layers, its native library from the released pin, checked against jni/LIBS.sha256, screen
# casting on every model 2026-11-21); the receiver's version line is apps/miracast/BUILD_VERSION, as
# tools/devices/build_apps.sh reads it
python3 -B "$G/tools/devices/assemble_app.py" --root "$G" "$G/apps/airplay/app.layers" --out "$OUT/tree/LumenAirPlay" --quiet \
  || die "the LumenAirPlay recipe does not assemble"
[ -d "$OUT/tree/LumenAirPlay/lib" ] || sh "$G/apps/airplay/tools/libs_from_pin.sh" "$G/devices/g0082/pins/LumenAirPlay.apk" "$OUT/tree/LumenAirPlay" \
  || die "no AirPlay native library: devices/g0082/pins/LumenAirPlay.apk does not match apps/airplay/jni/LIBS.sha256"
read -r AP_VC AP_VN < "$G/apps/airplay/BUILD_VERSION" || die "no apps/airplay/BUILD_VERSION"
BUILD_DIR="$OUT/apk/LumenAirPlay" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" VERSION_CODE=$AP_VC VERSION_NAME=$AP_VN \
  sh "$G/apps/build_apk.sh" "$OUT/tree/LumenAirPlay" "$OUT/LumenAirPlay.apk"
python3 -B "$G/devices/_image/checks/airplay_libs.py" "$OUT/LumenAirPlay.apk" || die "LumenAirPlay: armeabi-v7a library not stored and aligned"
# the mirroring receiver from its recipe (apps/miracast/app.layers: the theme and the Inter font)
python3 -B "$G/tools/devices/assemble_app.py" --device g0058 --app LumenMiracast --out "$OUT/tree/LumenMiracast" --quiet \
  || die "the LumenMiracast recipe does not assemble"
read -r MC_VC MC_VN < "$G/apps/miracast/BUILD_VERSION" || die "no apps/miracast/BUILD_VERSION"
BUILD_DIR="$OUT/apk/LumenMiracast" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" VERSION_CODE=$MC_VC VERSION_NAME=$MC_VN \
  sh "$G/apps/build_apk.sh" "$OUT/tree/LumenMiracast" "$OUT/LumenMiracast.apk"
BUILD_DIR="$OUT/apk/LumenWifiP2pOverlay" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" \
  sh "$G/apps/build_apk.sh" "$G/apps/overlays/wifip2p" "$OUT/LumenWifiP2pOverlay.apk"
# SystemUI with a right-to-left language: the volume panel stays on the right (apps/overlays/systemui, no dex)
BUILD_DIR="$OUT/apk/LumenSystemUIOverlay" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" \
  sh "$G/apps/build_apk.sh" "$G/apps/overlays/systemui" "$OUT/LumenSystemUIOverlay.apk"
# the package installer in the Lumen look (apps/overlays/packageinstaller/app.layers adds the shared Inter font)
python3 -B "$G/tools/devices/assemble_app.py" --device g0058 --app LumenPackageInstallerOverlay --out "$OUT/tree/LumenPackageInstallerOverlay" --quiet \
  || die "the LumenPackageInstallerOverlay recipe does not assemble"
BUILD_DIR="$OUT/apk/LumenPackageInstallerOverlay" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" \
  sh "$G/apps/build_apk.sh" "$OUT/tree/LumenPackageInstallerOverlay" "$OUT/LumenPackageInstallerOverlay.apk"
# Files, the file manager of every model (apps/files/app.layers: the shared icons and look)
python3 -B "$G/tools/devices/assemble_app.py" --device g0058 --app LumenFiles --out "$OUT/tree/LumenFiles" --quiet \
  || die "the LumenFiles recipe does not assemble"
BUILD_DIR="$OUT/apk/LumenFiles" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" \
  sh "$G/apps/build_apk.sh" "$OUT/tree/LumenFiles" "$OUT/LumenFiles.apk"
# Lumen Store, the store of Lumen-signed modules (apps/store/app.layers: the shared look, the module API)
python3 -B "$G/tools/devices/assemble_app.py" --device g0058 --app LumenStore --out "$OUT/tree/LumenStore" --quiet \
  || die "the LumenStore recipe does not assemble"
BUILD_DIR="$OUT/apk/LumenStore" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" \
  sh "$G/apps/build_apk.sh" "$OUT/tree/LumenStore" "$OUT/LumenStore.apk"
# Network control, the network control API's app (apps/modules/netapi/app.layers: the API, its module side of
# Lumen Core)
python3 -B "$G/tools/devices/assemble_app.py" --device g0058 --app LumenModuleNetApi --out "$OUT/tree/LumenModuleNetApi" --quiet \
  || die "the LumenModuleNetApi recipe does not assemble"
BUILD_DIR="$OUT/apk/LumenModuleNetApi" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" \
  sh "$G/apps/build_apk.sh" "$OUT/tree/LumenModuleNetApi" "$OUT/LumenModuleNetApi.apk"
# the on-screen keyboard of every model (apps/keyboard: keyboard languages, the language key), in LeanbackIME's place,
# from its recipe (apps/keyboard/app.layers: the theme and the Inter font)
python3 -B "$G/tools/devices/assemble_app.py" --device g0058 --app LumenKeyboard --out "$OUT/tree/LumenKeyboard" --quiet \
  || die "the LumenKeyboard recipe does not assemble"
BUILD_DIR="$OUT/apk/LumenKeyboard" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" \
  sh "$G/apps/build_apk.sh" "$OUT/tree/LumenKeyboard" "$OUT/LumenKeyboard.apk"
SRC=
[ "${HOME_SRC:-0}" = 1 ] && SRC="$SRC LumenHome"
[ "${TVINPUT_SRC:-0}" = 1 ] && SRC="$SRC LumenTvInput"
[ "${SETUP_SRC:-0}" = 1 ] && SRC="$SRC LumenSetup"
AAPT2=${BUILD_TOOLS:-${ANDROID_SDK:-$HOME/Library/Android/sdk}/build-tools/36.0.0}/aapt2
for app in $SRC; do
  pin=$G/devices/g0082/pins/$app.apk
  badge=$("$AAPT2" dump badging "$pin" 2>/dev/null | head -1) || true
  vc=$(printf '%s' "$badge" | sed -n "s/.* versionCode='\([^']*\)'.*/\1/p")
  vn=$(printf '%s' "$badge" | sed -n "s/.* versionName='\([^']*\)'.*/\1/p")
  [ -n "$vc" ] && [ -n "$vn" ] || die "cannot read the version of $pin"
  key=   # Lumen Home: the TMDB key file when the pin carries one (z9x_gate.sh does the same)
  if [ "$app" = LumenHome ] && unzip -l "$pin" assets/tmdb_key >/dev/null 2>&1; then key=${TMDB_KEY_FILE:-$HOME/.lumen-keys/tmdb.txt}; fi
  # an app with a recipe (Lumen Home: apps/home/app.layers, the shared icon set) is assembled first
  src=$G/$(python3 -B "$G/tools/devices/assemble_app.py" --app-dir "$app")   # apps/app_dirs.tsv: a renamed folder
  if [ -f "$src/app.layers" ]; then
    src=$OUT/tree/$app
    python3 -B "$G/tools/devices/assemble_app.py" --device g0058 --app "$app" --out "$src" --quiet \
      || die "the $app recipe does not assemble"
  fi
  BUILD_DIR="$OUT/apk/$app" KEY_PK8="$KEY_PK8" KEY_PEM="$KEY_PEM" VERSION_CODE="$vc" VERSION_NAME="$vn" TMDB_KEY_FILE="$key" \
    sh "$G/apps/build_apk.sh" "$src" "$OUT/$app.apk"
done
echo "build_play6: OK ($OUT)"
