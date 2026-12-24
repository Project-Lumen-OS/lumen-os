#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# test_package.sh TREE OUT.apk: the package of a directory with sources, signed with the public test key of Android, for a test that starts an app of its own on
# an emulator. No projector takes it as one of Lumen. The packages of the apps: ./gradlew app -Papp=<name>.
set -eu
G=$(cd "$(dirname "$0")/../.." && pwd)
TREE=$(cd "${1:?a directory with sources}" && pwd)
case ${2:?a file for the package} in /*) OUT=$2;; *) OUT=$PWD/$2;; esac
. "$G/tools/gradle/env.sh"
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-${LUMEN_CACHE:-$HOME/.cache/lumen}/android-sdk}}
(cd "$G" && ./gradlew -q --console=plain --no-daemon $OFF :image-plan:packageTree "-Ptree=$TREE" "-Pout=$OUT.unsigned" "-PandroidSdk=$SDK")
"$SDK/build-tools/36.0.0/apksigner" sign --key "$G/apps/sdk/testkeys/platform.pk8" --cert "$G/apps/sdk/testkeys/platform.x509.pem" --out "$OUT" "$OUT.unsigned"
rm -f "$OUT.unsigned"
