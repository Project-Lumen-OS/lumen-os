#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Whether main has asked this commit everything, before a beta or a stable is made of it. A pull request may take kept answers, the run of check.yml on main takes none, see
# docs/CI.md. Of several commits that were merged together only the last one has such a run. Everybody may ask, and the token of the job is that of another repository.
set -euo pipefail
: "${GITHUB_API_URL:?}" "${REPOSITORY:?}"
[[ ${COMMIT:?} =~ ^[0-9a-f]{40}$ ]]
place="$GITHUB_API_URL/repos/$REPOSITORY/actions/workflows/check.yml/runs?head_sha=$COMMIT&event=push&branch=main&per_page=100"
ask() { curl --fail --silent --show-error --retry 3 --max-time 60 "$@" "$place"; }
answer=$(ask --header @- <<< "Authorization: Bearer ${TOKEN:-}") || answer=$(ask)
run=$(jq --raw-output --arg commit "$COMMIT" --arg repository "$REPOSITORY" '
  [ .workflow_runs[]
    | select(.head_sha == $commit and .event == "push" and .head_branch == "main" and .path == ".github/workflows/check.yml")
    | select(.status == "completed" and .conclusion == "success" and .head_repository.full_name == $repository)
  ][0].id // empty' <<< "$answer")
[[ $run =~ ^[0-9]+$ ]] || { echo "::error::check has not ended well for $COMMIT on main, and a beta or a stable is only made of a commit that was asked everything. Wait for its run, or take the last commit of its merge"; exit 1; }
echo "check of $COMMIT on main ended well in run $run"
