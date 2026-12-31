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
#   LUMEN_WORKERS           how many tasks at a time, 2 without it
#   LUMEN_OFFLINE=yes       no network and no shared cache
# A stage of a release gets none of the kept things. It has some of its own, see below.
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
if [[ -n ${LUMEN_STAGE:-} || ${call[0]} == :image-plan:imageStage* ]]; then
  # What other jobs have written would run here with the rights of this stage: an unpacked Gradle, which the wrapper does not compare again, or a compiled class.
  # So Gradle comes from its address and is compared with distributionSha256Sum, the libraries are compared one by one, and everything is compiled anew.
  unset LUMEN_SEED LUMEN_SHARED_CACHE LUMEN_SHARED_CACHE_PUSH LUMEN_BUILD_CACHE LUMEN_GRADLE_USER_HOME
  if [[ -n ${GITHUB_ACTIONS:-} ]]; then unset LUMEN_GRADLE_HOME; fi
  # The steps of one stage share it: only the programs of its one commit write there, and the runner takes it away with the job. The results of its tasks lie there too.
  GRADLE_USER_HOME=$RUNNER_TEMP/stage-gradle-${GITHUB_RUN_ID:-0}
  export LUMEN_BUILD_CACHE=$GRADLE_USER_HOME/results
  # Only the first stage of a commit does all of that. What it has downloaded, compared and compiled lies in a folder of this account, see seed.sh, and the next stages of the same commit begin with it: with
  # the same parts of a home that every other job gets, and the results of the tasks. But only if GitHub has the word of these very files (LUMEN_KEPT, see before.sh). Else a stage is a first one.
  if own=$(./image-plan/ci/seed.sh own); then export LUMEN_SEED=$own LUMEN_KEPT=${LUMEN_KEPT:-none}; fi
fi
mkdir -p -- "$HOME" "$GRADLE_USER_HOME"
./image-plan/ci/seed.sh give
[[ ${call[0]} =~ ^:(image-plan:[A-Za-z]+|release:(releaseKnown|releaseStage|signedFiles|releaseOffersCheck|releaseReport|releaseAfter|modelsTable|store(Ask|Plan|Core|Build|After))|fetchInputs|doctor)$ ]] || { printf 'BLOCKED: not a task of the workflows\n' >&2; exit 2; }
options=(--no-daemon --no-configuration-cache --console=plain "--max-workers=${LUMEN_WORKERS:-2}")
if [[ -n ${LUMEN_BUILD_CACHE:-}${LUMEN_SHARED_CACHE:-} ]]; then options+=(--build-cache); else options+=(--no-build-cache); fi
if [[ ${LUMEN_OFFLINE:-} == yes ]]; then options+=(--offline); fi
options+=(--init-script image-plan/ci/shared.init.gradle.kts)
gradle="${LUMEN_GRADLE_HOME:+$LUMEN_GRADLE_HOME/bin/gradle}"
start=("${gradle:-./gradlew}" "${options[@]}" "${call[@]}")
if [[ -z ${own:-} || ${call[0]} != :image-plan:imageStage ]]; then exec "${start[@]}"; fi
# Behind the gate all programs of a stage are there, everything before has ended well, and nothing of a release has begun. So this is what the next stages begin with. Until here all of it was in the home of
# this stage alone, and stage.yml hangs its word out before the next step.
"${start[@]}"
# The process that has built lives a moment longer than the call, and writes its last files then.
ended() { for _ in {1..100}; do pgrep --euid "$EUID" --full "$GRADLE_USER_HOME/.*GradleDaemon" > /dev/null || return 0; sleep 0.1; done; return 1; }
{ ended && ./image-plan/ci/seed.sh keep; } || echo "nothing was kept, so the next stage downloads and compiles for itself"
