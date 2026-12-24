#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Brings the files of inputs.lock without an address, the Android bases, into the store of this runner. They are in the release build-inputs-1 of the private
# repository that has started this run, and TOKEN, the token of the run, may read it. It goes to curl through a pipe. The build compares every file with
# inputs.lock before it stores it. What the store has already is not asked for, so most runs end here at once.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
: "${TOKEN:?}" "${GITHUB_API_URL:?}" "${GITHUB_REPOSITORY:?}" "${RUNNER_TEMP:?}"
store=${LUMEN_CACHE:?BLOCKED: the runner names no LUMEN_CACHE, see docs/CI.md}/inputs
names=() files=()
while IFS=$'\t' read -r name file _ sha256 _ content _ address _; do
  [[ $address == - ]] || continue
  if [[ $content == - ]]; then content=$sha256; fi
  [[ -f $store/$content ]] || { names+=("$name"); files+=("$file"); }
done < <(grep -v '^#' inputs.lock)
[[ ${#names[@]} -gt 0 ]] || { echo "every base is in the store of this runner"; exit 0; }
ask() { curl --fail --silent --show-error --location --retry 3 --header @- "$@" <<< "Authorization: Bearer $TOKEN"; }
release=$(ask --max-time 60 "$GITHUB_API_URL/repos/$GITHUB_REPOSITORY/releases/tags/build-inputs-1") ||
  { echo "::error::${names[*]} are not in the store of this runner, and this repository has no release build-inputs-1 that brings them, see docs/CI.md"; exit 1; }
place=$(mktemp -d "$RUNNER_TEMP/bases-XXXXXX")
trap 'rm -rf "$place"' EXIT
for file in "${files[@]}"; do
  id=$(jq --raw-output --arg name "$file" '[.assets[] | select(.name == $name)][0].id // empty' <<< "$release")
  [[ $id =~ ^[0-9]+$ ]] || { echo "::error::the release build-inputs-1 has no $file"; exit 1; }
  echo "getting $file"
  ask --max-time 1800 --header "Accept: application/octet-stream" --output "$place/$file" "$GITHUB_API_URL/repos/$GITHUB_REPOSITORY/releases/assets/$id"
done
unset TOKEN
./image-plan/ci/step.sh :fetchInputs "-Pinputs=$(IFS=,; echo "${names[*]}")" "-PlumenInputs=$place"
