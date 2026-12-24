#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The places that a computer of one's own gives in its settings, for the job `ask` of image.yml on a fresh runner of GitHub. It reads the
# form and makes nothing: no image is built there.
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
