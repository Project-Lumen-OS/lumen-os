#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Whether the stages that this one goes on from were done, for the same images. Everything comes from GitHub, so no file that lies somewhere can stand for a stage: the
# title out of the form, that it was stage.yml of this repository on main, and that it called stage.yml of the public one at COMMIT, which is the commit whose
# rules hold here too. After a change of that commit the stages begin with take again.
# Then it asks the same about what lies in the folder of the stages, see seed.sh. Every program of this account could have written there: one of an older commit, or of another branch. So the stage that keeps
# something hangs out its word as the name of an artifact, right behind its gate and before anything else runs there. Without a run of COMMIT that has done so this stage begins with nothing.
set -euo pipefail
umask 077
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
: "${TOKEN:?}" "${GITHUB_API_URL:?}" "${GITHUB_REPOSITORY:?}" "${IMAGES:?}" "${LUMEN_STAGE:?}"
[[ ${COMMIT:?} =~ ^[0-9a-f]{40}$ ]]
ask() { curl --fail --silent --show-error --retry 3 --max-time 60 --header @- "$GITHUB_API_URL/repos/$GITHUB_REPOSITORY/actions/$1" <<< "Authorization: Bearer $TOKEN"; }
# usage: runs FILTER [OPTION...], where `ours` lets only a run of stage.yml through that was made on main of this repository and by the rules of COMMIT.
runs() {
  jq --raw-output --arg here "$GITHUB_REPOSITORY" --arg commit "$COMMIT" "${@:2}" '
    def ours:
      select(.path == ".github/workflows/stage.yml" and .event == "workflow_dispatch" and .head_branch == "main")
      | select(.repository.full_name == $here and .head_repository.full_name == $here)
      | select([.referenced_workflows[]? | select(.path == "Project-Lumen-OS/lumen-os/.github/workflows/stage.yml@" + $commit and .sha == $commit)] | length == 1);
    '"$1"
}
case $LUMEN_STAGE in take) stages= ;; release) stages=take ;; ota | live-catalogue) stages="take release" ;; *) echo "::error::no such stage"; exit 1 ;; esac
for stage in $stages; do
  run=$(ask "workflows/stage.yml/runs?branch=main&status=success&per_page=100" |
    runs '[.workflow_runs[] | select(.display_title == $title and .status == "completed" and .conclusion == "success" and .run_attempt == 1) | ours][0].id // empty' --arg title "$stage $IMAGES")
  [[ $run =~ ^[0-9]+$ ]] || { echo "::error::the stage $stage was not done for these images by the rules of $COMMIT"; exit 1; }
  echo "$stage was done in run $run"
done
# No answer is no fault here: the stage does for itself what the first one of its commit has done.
folder=$(./image-plan/ci/seed.sh own) && word=$(LUMEN_SEED=$folder ./image-plan/ci/seed.sh word) || exit 0
named=$(ask "artifacts?name=programs-$word&per_page=100" | jq --raw-output '.artifacts[].workflow_run.id') || named=
for run in $named; do
  if [[ $run =~ ^[0-9]+$ && $(ask "runs/$run" | runs "ours | .id") == "$run" ]]; then
    echo "LUMEN_KEPT=$word" >> "${GITHUB_ENV:?}"
    echo "this stage goes on from what run $run has downloaded and compiled"; exit 0
  fi
done
echo "no run of $COMMIT has hung out the word of what lies in $folder, so this stage downloads and compiles for itself"
