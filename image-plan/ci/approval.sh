#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# What the public repository says about the run LUMEN_APPROVAL of its button: the run, its reviews, its jobs, and whether its commit is on main. Everybody may read that, and imageStage
# judges the answers, see PublicRun.kt. TOKEN is that of the job: with it GitHub answers more questions in an hour than to somebody unknown. The tables of a stage come from that commit of main.
set -euo pipefail
api=https://api.github.com/repos/Project-Lumen-OS/lumen-os
place=${RUNNER_TEMP:?}/approval
mkdir -p "$place"
[[ ${LUMEN_APPROVAL:?} =~ ^[0-9]{1,18}$ ]]
get() {
  local file=$place/$1 address=$api/$2
  ask() { curl --fail --silent --show-error --retry 3 --max-time 60 --header "Accept: application/vnd.github+json" --output "$file" "$@" "$address"; }
  ask --header @- <<< "Authorization: Bearer ${TOKEN:-}" 2> /dev/null || ask
}
get run.json "actions/runs/$LUMEN_APPROVAL"
get reviews.json "actions/runs/$LUMEN_APPROVAL/approvals?per_page=100"
get jobs.json "actions/runs/$LUMEN_APPROVAL/jobs?filter=latest&per_page=100"
commit=$(jq --raw-output .head_sha "$place/run.json")
[[ $commit =~ ^[0-9a-f]{40}$ ]]
get main.json "compare/$commit...main?per_page=1"
{ echo "LUMEN_APPROVAL_PLACE=$place"; echo "LUMEN_TABLES_COMMIT=$commit"; } >> "${GITHUB_ENV:?}"
