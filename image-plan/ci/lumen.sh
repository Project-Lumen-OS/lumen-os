#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Starts one form of the private repository that has the computers of the project, waits for its end and shows its report. For the jobs of image.yml and
# release.yml behind an environment, on a runner of GitHub.
# usage: lumen.sh WORKFLOW ENVIRONMENT [NAME=VALUE ...], or the fields of the form as one JSON object in LUMEN_START
# LUMEN_INFRA_TOKEN is a secret of that environment alone: a fine-grained token with nothing but Actions, read and write, on the private repository. It goes to
# curl through a pipe and is in no command line and no file. The report comes back without a log and without the name of a computer.
set -euo pipefail
workflow=$1 environment=$2; shift 2
infra=Project-Lumen-OS/lumen-infra
api=${GITHUB_API_URL:?} page=${GITHUB_SERVER_URL:?}/$infra/actions
say() { echo "$1" >> "${GITHUB_STEP_SUMMARY:?}"; echo "$1"; }
stop() { echo "::error::$1"; exit 1; }

[[ -n ${LUMEN_INFRA_TOKEN:-} ]] || stop "nothing was started: the environment $environment has no secret LUMEN_INFRA_TOKEN, see docs/CI.md. where = github and the forms of the private repository work without it"
ask() { curl --silent --show-error --max-time 60 --header @- --header "Accept: application/vnd.github+json" --header "X-GitHub-Api-Version: 2026-03-10" "$@" <<< "Authorization: Bearer $LUMEN_INFRA_TOKEN"; }
# GitHub makes an environment without any rule when nobody has made one. Then nobody was asked, and nothing starts.
reviews=$(ask --fail --retry 3 "$api/repos/${GITHUB_REPOSITORY:?}/actions/runs/${GITHUB_RUN_ID:?}/approvals")
jq --exit-status --arg name "$environment" 'any(.[]; .state == "approved" and any(.environments[]; .name == $name))' <<< "$reviews" > /dev/null ||
  stop "nothing was started: nobody has approved the environment $environment. Give it a required reviewer, see docs/CI.md"

if [[ $# -gt 0 ]]; then
  fields=$(for field in "$@"; do jq --null-input --arg name "${field%%=*}" --arg value "${field#*=}" '{($name): $value}'; done | jq --slurp --compact-output add)
else fields=${LUMEN_START:?}; fi
# Once and without a repeat: a second start would be a second build.
answer=$(ask --fail-with-body --data "$(jq --compact-output '{ref: "main", inputs: .}' <<< "$fields")" "$api/repos/$infra/actions/workflows/$workflow/dispatches") ||
  stop "the start was refused: $(jq --raw-output '.message // "no answer"' <<< "${answer:-null}" 2> /dev/null | head -c 200). Is the token over, or was it made for another repository?"
run=$(jq --raw-output '.workflow_run_id // empty' <<< "$answer")
[[ $run =~ ^[0-9]+$ ]] || stop "it was started, and GitHub did not say which run it is: $page"
say "Started as run [$run]($page/runs/$run) of the private repository"
trap 'ask --request POST "$api/repos/$infra/actions/runs/$run/cancel" > /dev/null || true; exit 130' INT TERM

missed=0
while :; do
  sleep "${LUMEN_POLL:-30}" & wait $!
  if state=$(ask --fail "$api/repos/$infra/actions/runs/$run" 2> /dev/null | jq --raw-output '"\(.status) \(.conclusion)"') && [[ -n $state ]]; then missed=0; else
    missed=$((missed + 1)); [[ $missed -lt 20 ]] || stop "GitHub does not answer about run $run any more. It goes on there"
    continue
  fi
  [[ $state != completed* ]] || break
done

file=$RUNNER_TEMP/public.zip
place=$(ask --fail "$api/repos/$infra/actions/runs/$run/artifacts?name=public" | jq --raw-output '.artifacts[0].id // empty') || place=
if [[ $place =~ ^[0-9]+$ ]] && ask --fail --location --output "$file" "$api/repos/$infra/actions/artifacts/$place/zip"; then
  unzip -p "$file" public.md | head -c 65536 >> "$GITHUB_STEP_SUMMARY"
else say "The run has left no report"; fi
[[ $state == "completed success" ]] || stop "run $run ended with ${state#completed }"
