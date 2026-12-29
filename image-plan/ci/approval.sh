#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# What the public repository says about the run LUMEN_APPROVAL of its button: the run with whoever has pressed it, its jobs, and whether its commit is on main. Everybody may read that, and imageStage
# judges the answers, see PublicRun.kt. TOKEN is that of the job: with it GitHub answers more questions in an hour than to somebody unknown. The tables of a stage come from that commit of main.
# It also asks which of the presses whose work still lies in LUMEN_RELEASES have ended, because what they have left makes room for this one, see ReleaseRoom.kt.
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
get jobs.json "actions/runs/$LUMEN_APPROVAL/jobs?filter=latest&per_page=100"
commit=$(jq --raw-output .head_sha "$place/run.json")
[[ $commit =~ ^[0-9a-f]{40}$ ]]
# The whole name of the branch: a tag of the name main would come before it.
get main.json "compare/$commit...refs/heads/main?per_page=1"
: > "$place/ended"
for press in $(cat "${LUMEN_RELEASES:-/nowhere}"/*/press 2> /dev/null | sort -u); do
  if [[ $press =~ ^[0-9]{1,18}$ && $press != "$LUMEN_APPROVAL" ]] && get older.json "actions/runs/$press" && jq --exit-status '.conclusion != null' "$place/older.json" > /dev/null; then echo "$press" >> "$place/ended"; fi
done
{ echo "LUMEN_APPROVAL_PLACE=$place"; echo "LUMEN_TABLES_COMMIT=$commit"; } >> "${GITHUB_ENV:?}"
