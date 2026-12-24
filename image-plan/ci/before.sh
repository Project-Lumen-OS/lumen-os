#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The runs of the stages that this one goes on from, for the same images. Everything comes from GitHub, so no file that lies somewhere can stand for a stage: the
# title out of the form, that it was stage.yml of this repository on main, and that it called stage.yml of the public one at COMMIT, which is the commit whose
# rules hold here too. After a change of that commit the stages begin with sign again.
set -euo pipefail
: "${TOKEN:?}" "${GITHUB_API_URL:?}" "${GITHUB_REPOSITORY:?}" "${GITHUB_OUTPUT:?}" "${IMAGES:?}" "${LUMEN_STAGE:?}"
[[ ${COMMIT:?} =~ ^[0-9a-f]{40}$ ]]
case $LUMEN_STAGE in sign) stages= ;; release) stages=sign ;; ota | live-catalogue) stages="sign release" ;; *) echo "::error::no such stage"; exit 1 ;; esac
for stage in $stages; do
  run=$(curl --fail --silent --show-error --retry 3 --max-time 60 --header @- "$GITHUB_API_URL/repos/$GITHUB_REPOSITORY/actions/workflows/stage.yml/runs?branch=main&status=success&per_page=100" \
    <<< "Authorization: Bearer $TOKEN" | jq --raw-output --arg title "$stage $IMAGES" --arg here "$GITHUB_REPOSITORY" --arg commit "$COMMIT" '
      [ .workflow_runs[]
        | select(.display_title == $title and .status == "completed" and .conclusion == "success" and .run_attempt == 1)
        | select(.path == ".github/workflows/stage.yml" and .event == "workflow_dispatch" and .head_branch == "main")
        | select(.repository.full_name == $here and .head_repository.full_name == $here)
        | select([.referenced_workflows[]? | select(.path == "Project-Lumen-OS/lumen-os/.github/workflows/stage.yml@" + $commit and .sha == $commit)] | length == 1)
      ][0].id // empty')
  [[ $run =~ ^[0-9]+$ ]] || { echo "::error::the stage $stage was not done for these images by the rules of $COMMIT"; exit 1; }
  case $stage in sign) echo "signed=$run" ;; release) echo "released=$run" ;; esac >> "$GITHUB_OUTPUT"
done
