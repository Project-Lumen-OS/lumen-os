#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The downloads of Gradle for a job that begins with an empty home: its distribution and the libraries, as one file in LUMEN_SEED. No job uses the home of
# another one, because a file in it could change every build after it. So `common` keeps this file, and the others only read it. Every library is compared with
# gradle/verification-metadata.xml again by each build, the distribution is not. So a stage of a release never gets this file, see step.sh.
# usage: seed.sh give|keep, with GRADLE_USER_HOME, or LUMEN_GRADLE_USER_HOME and RUNNER_TEMP as step.sh has them
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
[[ -n ${LUMEN_SEED:-} ]] || exit 0
home=${GRADLE_USER_HOME:-${LUMEN_GRADLE_USER_HOME:-${RUNNER_TEMP:?}/image-gradle}}
key=$(sha256sum gradle/wrapper/gradle-wrapper.properties gradle/libs.versions.toml gradle/verification-metadata.xml build-logic/build.gradle.kts | sha256sum | cut -c 1-32)
file=$LUMEN_SEED/$key.tar
case ${1:?} in
  give) if [[ -f $file && ! -e $home/caches ]]; then mkdir -p "$home"; tar --extract --file "$file" --directory "$home" || rm -rf "$home"; fi ;;
  keep)
    [[ ! -e $file && -d $home/caches/modules-2 && -d $home/wrapper/dists ]] || exit 0
    mkdir -p "$LUMEN_SEED"
    draft=$(mktemp "$LUMEN_SEED/.draft-XXXXXX")
    trap 'rm -f "$draft"' EXIT
    tar --create --file "$draft" --exclude='*.lock' --exclude=gc.properties --directory "$home" caches/modules-2 wrapper/dists
    chmod 644 "$draft"; mv "$draft" "$file"
    find "$LUMEN_SEED" -name '*.tar' -mtime +30 ! -name "$key.tar" -delete ;;
  *) exit 2 ;;
esac
