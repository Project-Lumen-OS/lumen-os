#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Gets a fresh runner of GitHub ready for image.yml: room on its disk, the container with the pinned programs, and the places that a computer of one's own
# gives in its settings. It is for these machines alone, because it deletes programs that nobody here needs. With the word `small` only the places: a job that
# makes nothing needs neither the room nor the programs. With the word `ndk` also the NDK of android-sdk.lock for the sign-in helper of the images: `common`
# compiles it, and the other jobs take it out of the build cache.
set -euo pipefail
[[ ${RUNNER_ENVIRONMENT:?} == github-hosted ]] || { echo "BLOCKED: only for a runner of GitHub" >&2; exit 2; }
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
mkdir -p "$RUNNER_TEMP/state" "$RUNNER_TEMP/kept" "$RUNNER_TEMP/inputs"
cat >> "$GITHUB_ENV" <<END
JAVA_HOME=${JAVA_HOME_21_X64:?}
ANDROID_HOME=${ANDROID_HOME:?}
LUMEN_IMAGE_STATE=$RUNNER_TEMP/state
LUMEN_IMAGE_RUNNER=r_1
LUMEN_IMAGE_SLOTS=4
LUMEN_CACHE=$RUNNER_TEMP/inputs
LUMEN_BUILD_CACHE=$RUNNER_TEMP/kept
LUMEN_SEED=$RUNNER_TEMP/kept/seed
LUMEN_GRADLE_USER_HOME=$RUNNER_TEMP/image-gradle
LUMEN_WORKERS=4
END
[[ ${1:-} != small ]] || exit 0

free() { df --output=avail -m / | tail -n 1 | tr -d ' '; }
before=$(free)
# The NDKs, the .NET SDKs, Swift, Haskell, CodeQL and the browsers. The Android SDK stays: its licence was accepted by GitHub, and the build compares its files.
sudo rm -rf /usr/local/lib/android/sdk/ndk /usr/local/lib/android/sdk/cmake /usr/share/dotnet /usr/share/swift /usr/local/.ghcup /opt/ghc /opt/hostedtoolcache/CodeQL /opt/google /opt/microsoft /usr/local/share/powershell /usr/local/share/chromium
if [[ ${1:-} == ndk ]]; then
  # GitHub has accepted the licence of the SDK on its runners, and this program of Google takes the package from the same place as android-sdk.lock.
  version=$(awk -F '\t' '/^android-ndk-r27c-/ { print $2 }' android-sdk.lock)
  "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install "ndk;${version:?}" < /dev/null > /dev/null
  [[ -f $ANDROID_HOME/ndk/$version/source.properties ]] || { echo "BLOCKED: no NDK $version on this runner" >&2; exit 2; }
fi
echo "free disk: $before MiB before, $(free) MiB now, 14336 MiB needed for one image"
# The archive of Ubuntu with the packages of one day is slow, and this takes a quarter of an hour. So `common` does it once, and only when the definition has
# changed (the step with actions/cache). The other jobs of the run get the finished container in the artifact `kept`.
container=$RUNNER_TEMP/kept/container/lumen-build.tar.zst
if [[ -f $container ]]; then
  zstd --decompress --stdout "$container" | docker load --quiet
else
  docker build --quiet --tag lumen-build tools/container
  mkdir -p "${container%/*}"
  docker save lumen-build | zstd -T0 --quiet -o "$container"
fi
echo "LUMEN_CONTAINER=lumen-build" >> "$GITHUB_ENV"
