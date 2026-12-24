#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Brings the Android base of one image into the store of this runner: the files of inputs.lock without an address. They are in the release build-inputs-1 of the
# private repository that has started this run, and TOKEN, the token of the run, may read it. It goes to curl through a pipe. The build compares every file with
# inputs.lock before it stores it. What the store has already is not asked for, so most runs end here at once.
# usage: bases.sh PAIR, such as g0111-v1.3.38
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
: "${TOKEN:?}" "${GITHUB_API_URL:?}" "${GITHUB_REPOSITORY:?}" "${RUNNER_TEMP:?}"
model=${1%%-*}
[[ $model =~ ^[a-z0-9]+$ ]]
# A model takes from the one that it is like what it does not say itself, see image-plan/layer/FORMAT.md.
of() { awk -F '\t' -v model="$1" -v key="$2" '$1 == model && $2 == key { print $3 }' image-plan/layer/models.tsv; }
like=$model base=$(of "$model" base)
for _ in 1 2 3 4 5; do if [[ -z $base ]]; then like=$(of "$like" like); base=$(of "$like" base); fi; done
[[ $base =~ ^[a-z0-9]+$ ]] || { echo "::error::image-plan/layer/models.tsv has no base of $model"; exit 1; }
wanted=" base-$base base-$base-files "
# An image with code that is compiled for the boot classes of its base takes the compiler too, see imageInputs in image-plan/gradle/images.gradle.kts.
if grep -qE "[[:space:],]made/$base/" "image-plan/layer/plans/$model.tsv"; then wanted+="compiler-$base "; fi
store=${LUMEN_CACHE:?BLOCKED: the runner names no LUMEN_CACHE, see docs/CI.md}/inputs
names=() files=()
while IFS=$'\t' read -r name file size sha256 inside content _ address _; do
  [[ $address == - && $wanted == *" $name "* ]] || continue
  if [[ $content == - ]]; then content=$sha256 inside=$size; fi
  # The build reads the whole file again and takes a wrong one away. One of a wrong size is fetched at once.
  [[ $(stat --dereference --format=%s -- "$store/$content" 2> /dev/null) == "$inside" ]] || { names+=("$name"); files+=("$file"); }
done < <(grep -v '^#' inputs.lock)
[[ ${#names[@]} -gt 0 ]] || { echo "the base $base is in the store of this runner"; exit 0; }
ask() { curl --fail --silent --show-error --location --retry 3 --header @- "$@" <<< "Authorization: Bearer $TOKEN"; }
release=$(ask --max-time 60 "$GITHUB_API_URL/repos/$GITHUB_REPOSITORY/releases/tags/build-inputs-1") ||
  { echo "::error::${names[*]} are not in the store of this runner, and this repository has no release build-inputs-1 that brings them, see docs/CI.md"; exit 1; }
place=$(mktemp -d "$RUNNER_TEMP/bases-XXXXXX")
trap 'rm -rf "$place"' EXIT
for file in "${files[@]}"; do
  id=$(jq --raw-output --arg name "$file" '[.assets[] | select(.name == $name)][0].id // empty' <<< "$release")
  [[ $id =~ ^[0-9]+$ ]] || { echo "::error::the release build-inputs-1 has no $file"; exit 1; }
  echo "getting $file"
  # A connection that breaks goes on where it stopped.
  for try in 1 2 3 4 5; do
    if ask --max-time 1200 --continue-at - --header "Accept: application/octet-stream" --output "$place/$file" "$GITHUB_API_URL/repos/$GITHUB_REPOSITORY/releases/assets/$id"; then break; fi
    [[ $try -lt 5 ]] || { echo "::error::$file did not come whole after $try attempts"; exit 1; }
    sleep "${LUMEN_POLL:-5}"
  done
done
unset TOKEN
./image-plan/ci/step.sh :fetchInputs "-Pinputs=$(IFS=,; echo "${names[*]}")" "-PlumenInputs=$place"
