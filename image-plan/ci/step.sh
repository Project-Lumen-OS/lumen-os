#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# One Gradle call of a workflow in the checkout of its job, without a daemon and with a home of its own.
# usage: step.sh TASK [-Pname=value ...]  or  step.sh @FILE, a file with one argument in each line
# The computer gives JAVA_HOME. What it may give beside that, see docs/CI.md:
#   LUMEN_GRADLE_HOME       an unpacked Gradle, else the wrapper gets the pinned one
#   LUMEN_GRADLE_USER_HOME  a Gradle home that stays between the jobs. Only where one person builds: a job could leave something in it for the next one
#   LUMEN_SEED              a directory with the downloads of Gradle for an empty home, see seed.sh
#   LUMEN_BUILD_CACHE       a directory where this computer keeps the results of tasks
#   LUMEN_SHARED_CACHE      the same for all computers. Only a step with LUMEN_SHARED_CACHE_PUSH=yes writes there
#   LUMEN_CONTAINER         a container image with the pinned programs, in which Gradle runs
#   LUMEN_WORKERS           how many tasks at a time, 2 without it
#   LUMEN_OFFLINE=yes       no network and no shared cache
# A stage of a release gets none of the kept things, see below.
set -euo pipefail
umask 077
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
: "${JAVA_HOME:?BLOCKED: the runner gives no JDK}" "${RUNNER_TEMP:?}"
export HOME="$RUNNER_TEMP/image-home" GRADLE_USER_HOME="${LUMEN_GRADLE_USER_HOME:-$RUNNER_TEMP/image-gradle}" LANG=C.UTF-8 LC_ALL=C.UTF-8 TZ=UTC
export LUMEN_IMAGE_HANDOVER="$RUNNER_TEMP/handover" # where the workflow puts what earlier jobs left
export LUMEN_TASK_COUNTS="$RUNNER_TEMP/task-counts.tsv"
# GITHUB_SHA is a commit of the repository with the form. These sources have a revision of their own, and a rehearsal without git gives it.
LUMEN_REVISION="${LUMEN_REVISION:-$(git rev-parse HEAD)}"; export LUMEN_REVISION
if [[ $1 == @* ]]; then mapfile -t call < "${1#@}"; else call=("$@"); fi
if [[ ${call[0]} == :image-plan:imageStage ]]; then
  # What other jobs have written would run here with the rights of this stage: an unpacked Gradle, which the wrapper does not compare again, or a compiled class.
  # So Gradle comes from its address and is compared with distributionSha256Sum, the libraries are compared one by one, and everything is compiled anew.
  unset LUMEN_SEED LUMEN_SHARED_CACHE LUMEN_SHARED_CACHE_PUSH LUMEN_BUILD_CACHE LUMEN_GRADLE_USER_HOME LUMEN_CONTAINER
  if [[ -n ${GITHUB_ACTIONS:-} ]]; then unset LUMEN_GRADLE_HOME; fi
  GRADLE_USER_HOME=$(mktemp -d "$RUNNER_TEMP/stage-gradle-XXXXXX")
fi
mkdir -p -- "$HOME" "$GRADLE_USER_HOME"
./image-plan/ci/seed.sh give
[[ ${call[0]} =~ ^:(image-plan:[A-Za-z]+|fetchInputs|apps|image|doctor)$ ]] || { printf 'BLOCKED: not a task of the workflows\n' >&2; exit 2; }
options=(--no-daemon --no-configuration-cache --console=plain "--max-workers=${LUMEN_WORKERS:-2}")
if [[ -n ${LUMEN_BUILD_CACHE:-}${LUMEN_SHARED_CACHE:-} ]]; then options+=(--build-cache); else options+=(--no-build-cache); fi
if [[ ${LUMEN_OFFLINE:-} == yes ]]; then options+=(--offline); fi
options+=(--init-script image-plan/ci/shared.init.gradle.kts)
gradle="${LUMEN_GRADLE_HOME:+$LUMEN_GRADLE_HOME/bin/gradle}"
start=("${gradle:-./gradlew}" "${options[@]}" "${call[@]}")
if [[ -n ${LUMEN_CONTAINER:-} ]]; then
  # The names alone: docker takes the values from here, so nothing of them stands in a list of processes.
  give=(-e HOME -e GRADLE_USER_HOME -e LANG -e LC_ALL -e TZ -e RUNNER_TEMP)
  while read -r name; do give+=(-e "$name"); done < <(compgen -e | grep -E '^(LUMEN_|GITHUB_)')
  [[ -z ${ANDROID_HOME:-} ]] || give+=(-e ANDROID_HOME --volume "$ANDROID_HOME:$ANDROID_HOME:ro")
  exec docker run --rm --init --user "$(id -u):$(id -g)" --volume "$PWD:$PWD" --volume "$RUNNER_TEMP:$RUNNER_TEMP" --workdir "$PWD" "${give[@]}" "$LUMEN_CONTAINER" "${start[@]}"
fi
exec "${start[@]}"
