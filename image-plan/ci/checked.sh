#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Whether main has asked this commit everything, before a beta or a stable is made of it: the run of check.yml on main, and with the word thorough also one of thorough.yml, which takes no kept answer
# and has the mutants, see docs/CI.md. Of several commits that were merged together only the last one has a run of check. Everybody may ask, and the token of the job is that of another repository.
# usage: checked.sh [thorough]
set -euo pipefail
: "${GITHUB_API_URL:?}" "${REPOSITORY:?}"
[[ ${COMMIT:?} =~ ^[0-9a-f]{40}$ ]]
# The newest run of the workflow $1 that ended well on main and holds for the condition $3, by the question $2.
good() {
  local place="$GITHUB_API_URL/repos/$REPOSITORY/actions/workflows/$1.yml/runs?$2&branch=main&per_page=100" answer
  ask() { curl --fail --silent --show-error --retry 3 --max-time 60 "$@" "$place"; }
  answer=$(ask --header @- <<< "Authorization: Bearer ${TOKEN:-}") || answer=$(ask)
  jq --raw-output --arg commit "$COMMIT" --arg repository "$REPOSITORY" --arg path ".github/workflows/$1.yml" '
    [ .workflow_runs[]
      | select(.head_branch == "main" and .path == $path and '"$3"')
      | select(.status == "completed" and .conclusion == "success" and .head_repository.full_name == $repository)
    ][0].id // empty' <<< "$answer"
}
run=$(good check "head_sha=$COMMIT&event=push" '.head_sha == $commit and .event == "push"')
[[ $run =~ ^[0-9]+$ ]] || { echo "::error::check has not ended well for $COMMIT on main, and a beta or a stable is only made of a commit that was asked everything. Wait for its run, or take the last commit of its merge"; exit 1; }
echo "check of $COMMIT on main ended well in run $run"
[[ ${1:-} == thorough ]] || exit 0
# Its title has the commit, because the button can ask an older one than that of the run.
run=$(good thorough "status=success" '.display_title == "thorough " + $commit and (.event == "schedule" or .event == "workflow_dispatch")')
[[ $run =~ ^[0-9]+$ ]] || { echo "::error::thorough has not ended well for $COMMIT. It runs every night for the newest commit of main. For this one: Actions, thorough, Run workflow, with $COMMIT in the field revision, and start this again when it is green"; exit 1; }
echo "thorough of $COMMIT ended well in run $run"
