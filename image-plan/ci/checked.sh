#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Whether main has asked this commit everything, before a beta or a stable is made of it: the run of check.yml on main, and with the word thorough also one of thorough.yml, which takes no kept answer
# and has the mutants, see docs/CI.md. Of several commits that were merged together only the last one has these runs. Everybody may ask, and the token of the job is that of another repository.
# With the word wait it waits for a run that is still at work, and stops as soon as the last one has ended without a good end.
# GitHub says `main` of a run on a tag with that name too, and such a run has the workflow of whoever has pushed the tag. So the commit of each run has to be on the branch itself.
# usage: checked.sh [wait] [thorough]
set -euo pipefail
: "${GITHUB_API_URL:?}" "${REPOSITORY:?}"
[[ ${COMMIT:?} =~ ^[0-9a-f]{40}$ ]]
wait=no; if [[ ${1:-} == wait ]]; then wait=yes; shift; fi
ask() {
  local call=(curl --fail --silent --show-error --retry 3 --max-time 60 "$GITHUB_API_URL/repos/$REPOSITORY/$1")
  "${call[@]}" --header @- <<< "Authorization: Bearer ${TOKEN:-}" || "${call[@]}"
}
on_main() { ask "compare/$1...refs/heads/main?per_page=1" | jq --exit-status --arg commit "$1" '(.status == "ahead" or .status == "identical") and .merge_base_commit.sha == $commit' > /dev/null; }
# The runs of the workflow $1 on main for which the condition $3 holds, by the question $2: number, state, end and commit of each, the newest first.
runs() {
  local answer
  answer=$(ask "actions/workflows/$1.yml/runs?$2&branch=main&per_page=100") || return 1
  jq --raw-output --arg commit "$COMMIT" --arg repository "$REPOSITORY" --arg path ".github/workflows/$1.yml" '
    .workflow_runs[]
    | select(.head_branch == "main" and .path == $path and .head_repository.full_name == $repository and '"$3"')
    | "\(.id) \(.status) \(.conclusion) \(.head_sha)"' <<< "$answer"
}
# Sets `run` to the newest one that ended well. Nothing else is a yes.
good() {
  local seen looks=${LUMEN_LOOKS:-120} none=0 id state end head
  while :; do
    # Without an answer nobody knows anything, and whoever waits asks again.
    seen=$(runs "$@") || seen="- unknown -"
    while read -r id state end head; do
      if [[ $state == completed && $end == success ]] && on_main "$head"; then run=$id; return 0; fi
    done <<< "$seen"
    [[ $wait == yes ]] || return 1
    # GitHub makes the run of a merge within seconds. One that is not there after some minutes does not come any more.
    if [[ -z $seen ]]; then none=$((none + 1)); [[ $none -lt 5 ]] || return 1
    elif awk '$2 != "completed" { exit 1 }' <<< "$seen"; then return 1; fi
    looks=$((looks - 1)); [[ $looks -gt 0 ]] || return 1
    echo "$1 of $COMMIT has not ended yet, this waits for it"
    sleep "${LUMEN_POLL:-60}"
  done
}
good check "head_sha=$COMMIT&event=push" '.head_sha == $commit and .event == "push"' ||
  { echo "::error::check has not ended well for $COMMIT on main, and a release is only made of a commit that was asked everything. Repair main, or take the last commit of its merge"; exit 1; }
echo "check of $COMMIT on main ended well in run $run"
[[ ${1:-} == thorough ]] || exit 0
# Its title has the commit, because it can be started by hand for an older one than that of the run.
good thorough "" '.display_title == "thorough " + $commit and (.event == "push" or .event == "schedule" or .event == "workflow_dispatch")' ||
  { echo "::error::thorough has not ended well for $COMMIT. It runs for each merge into main. If it is red, repair main. For an older commit: Actions, thorough, Run workflow, with $COMMIT in the field revision, and start this again when it is green"; exit 1; }
echo "thorough of $COMMIT ended well in run $run"
