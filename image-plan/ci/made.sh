#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Which run made the images that a release is about: image.yml of this private repository, started by hand on main, calling image.yml of the public main, and
# ended well. Its artifacts count only then. That the images are from a commit of the public main is asked behind this, about the commit in their plan.
# Of a press for Lumen Store it also gives the digest of the table of its Lumen Cores, the output `cores`. The job `core` has made that table. GitHub has written the digest into the name of the job `store`
# before that one began, which runs the build of another repository: it could hand on another table, and cannot change its name.
set -euo pipefail
: "${TOKEN:?}" "${GITHUB_API_URL:?}" "${GITHUB_REPOSITORY:?}" "${IMAGES:?}"
run=${IMAGES%%.*}
[[ $run =~ ^[0-9]{1,19}$ ]]
ask() { curl --fail --silent --show-error --retry 3 --max-time 60 --header @- "$GITHUB_API_URL/repos/$GITHUB_REPOSITORY/actions/runs/$run$1" <<< "Authorization: Bearer $TOKEN"; }
answer=$(ask '')
wrong=$(jq --raw-output --arg run "$run" --arg here "$GITHUB_REPOSITORY" --arg call "Project-Lumen-OS/lumen-os/.github/workflows/image.yml@" '
  [ (select((.id | tostring) != $run) | "another run"),
    (select(.repository.full_name != $here or .head_repository.full_name != $here) | "a run of another repository"),
    (select(.path != ".github/workflows/image.yml") | "a run of another workflow than image.yml"),
    (select(.event != "workflow_dispatch") | "no start by hand"),
    (select(.head_branch != "main") | "not from main"),
    (select(.status != "completed" or .conclusion != "success") | "a run that did not end well"),
    (select([.referenced_workflows[]? | select((.path | startswith($call)) and .ref == "refs/heads/main")] | length != 1) | "a run that did not call image.yml of the public main")
  ] | join(", ")' <<< "$answer")
[[ -z $wrong ]] || { echo "::error::the images of run $run are not released: $wrong"; exit 1; }
cores=$(ask '/jobs?filter=latest&per_page=100' | jq --raw-output '[.jobs[].name | capture("(^| / )store (?<digest>[0-9a-f]{64})$").digest] | if length > 1 then error("two jobs store") else .[0] // "" end')
echo "cores=$cores" >> "${GITHUB_OUTPUT:?}"
