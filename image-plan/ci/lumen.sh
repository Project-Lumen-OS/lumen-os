#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Does what the owner has pressed a button for on the computers of the project, one step after the other: starts a form of the private repository, waits for its end and shows its report. It does by itself
# what a person would do there: it starts a job again that has failed, and one that has waited for a signature. For the jobs of image.yml and release.yml behind an environment, on a runner of GitHub.
# usage: lumen.sh ENVIRONMENT STEP...      in their order: images, take, release, ota, live-catalogue
# It ends when all steps are done, and then RUNNER_TEMP/lumen/made has the word of the images and their models. Or it ends with the output `asked`, the name under which this run has to say what it asks
# the computer with the keys, because only an action can hang that out. The same call goes on from there. A new attempt of this job finds what the one before has started, and first says what that asks.
# LUMEN_START has the fields of the form for the step images, IMAGES the word of images that are there already.
# LUMEN_INFRA_TOKEN is a secret of that environment alone: a fine-grained token with nothing but Actions, read and write, on the private repository. It goes to
# curl through a pipe and is in no command line and no file. The report comes back without a log and without the name of a computer.
set -euo pipefail
environment=$1; shift
infra=Project-Lumen-OS/lumen-infra
api=${GITHUB_API_URL:?}/repos/$infra/actions page=${GITHUB_SERVER_URL:?}/$infra/actions
kept=${RUNNER_TEMP:?}/lumen; mkdir -p "$kept"
[[ -f $kept/began ]] || date +%s > "$kept/began"
say() { echo "$1" >> "${GITHUB_STEP_SUMMARY:?}"; echo "$1"; }
stop() { echo "::error::$1"; exit 1; }
again="Re-run failed jobs of this run goes on where it stopped"

[[ -n ${LUMEN_INFRA_TOKEN:-} ]] || stop "nothing was started: the environment $environment has no secret LUMEN_INFRA_TOKEN, see docs/CI.md. The forms of the private repository work without it"
ask() { curl --silent --show-error --max-time 60 --header @- --header "Accept: application/vnd.github+json" --header "X-GitHub-Api-Version: 2026-03-10" "$@" <<< "Authorization: Bearer $LUMEN_INFRA_TOKEN"; }
# The press is the approval, so it has to be that of the owner, whom GitHub knows by this number (APPROVERS in PublicRun.kt), and nobody else may have started the run again: `Re-run failed jobs` goes
# past the first job, so it is asked here. The stages and the computer with the keys ask the same themselves and believe nothing of this.
owner=33734321
pressed=$(ask --fail --retry 3 "$GITHUB_API_URL/repos/${GITHUB_REPOSITORY:?}/actions/runs/${GITHUB_RUN_ID:?}")
jq --exit-status --argjson owner "$owner" '.actor.id == $owner and .triggering_actor.id == $owner' <<< "$pressed" > /dev/null ||
  stop "nothing was started: only the owner presses this button, or starts its run again, see docs/CI.md"

run='' word=${IMAGES:-}
if [[ -f $kept/word ]]; then word=$(< "$kept/word"); fi
# Whoever cancels here cancels there. GitHub waits some seconds for that.
trap '[[ -z $run ]] || ask --request POST "$api/runs/$run/cancel" > /dev/null || true; exit 130' INT TERM
# GitHub ends a job after six hours. This one ends before that by itself, and leaves the run over there at work.
nap() {
  [[ $(($(date +%s) - $(< "$kept/began"))) -lt ${LUMEN_LIMIT:-20400} ]] || stop "this job is at the end of its time, and what it has started goes on. $again"
  sleep "${LUMEN_POLL:-$1}" & wait $!
}

# Posts to ADDRESS, with DATA if there is any, and leaves what came back in `answer`. GitHub breaks down now and then, and behind a 5xx or no answer at all nobody knows whether it has done it. A blind repeat
# would be a second build. So the function LOOK is asked a minute later, and it prints what is there by then: that is left in `there`. Only when it finds nothing this is posted again. A 4xx is an answer.
post() {
  local code tries=0 data=()
  [[ -z $2 ]] || data=(--data "$2")
  there=
  until answer=$(ask --fail-with-body --write-out '\n%{http_code}' --request POST "${data[@]}" "$1"); do
    code=${answer##*$'\n'} answer=${answer%$'\n'*}
    [[ $code != 4?? ]] || return 1
    echo "GitHub has broken down at this ($code), so this looks in a minute whether $step has begun"
    while :; do
      tries=$((tries + 1)); [[ $tries -le 10 ]] || return 1
      nap 60
      if there=$("$3"); then break; fi
    done
    [[ -z $there ]] || return 0
  done
  answer=${answer%$'\n'*}
}
# Starts WORKFLOW with these FIELDS, once: CONDITION is that of its run, which is newer than the last one that is known here.
start() {
  local workflow=$1 condition=$3 last=${run:-0}
  post "$api/workflows/$1/dispatches" "$(jq --compact-output '{ref: "main", inputs: .}' <<< "$2")" begun ||
    stop "the start was refused: $(jq --raw-output '.message // "no answer"' <<< "${answer:-null}" 2> /dev/null | head -c 200). Is the token over, or was it made for another repository? If GitHub is broken: $again"
  run=${there%% *}
  [[ -n $run ]] || run=$(jq --raw-output '.workflow_run_id // empty' <<< "$answer")
  [[ $run =~ ^[0-9]+$ ]] || stop "it was started, and GitHub did not say which run it is: $page. $again"
}
begun() { found "$workflow" "($condition) and .id > $last"; }
rerun() { ask --fail --retry 3 "$api/runs/$run" | jq --raw-output --argjson least "$least" 'select(.run_attempt > $least) | .run_attempt'; }
# The newest run of WORKFLOW for which CONDITION holds: its number, attempt, state and end.
found() {
  ask --fail --retry 3 "$api/workflows/$1/runs?event=workflow_dispatch&branch=main&per_page=50" |
    jq --raw-output --arg id "$GITHUB_RUN_ID" --arg title "$step $word" "[.workflow_runs[] | select($2)][0] // empty | \"\(.id) \(.run_attempt) \(.status) \(.conclusion)\""
}

# Sets `run`, and `least`, the attempt whose end counts. `old` says that this one has ended already, after a job that was gone by then.
begin() {
  local seen state=
  local ours='(.display_title | endswith(" for " + $id))' same='.display_title == $title'
  least=1 old=
  if [[ $step == images ]]; then
    # Its title ends with the number of this run, see run-name in ci/forms/image.yml.
    seen=$(found image.yml "$ours")
  else
    # A stage has a new run for each try. One that is still at work is the one of an attempt before.
    seen=$(found stage.yml "$same and .status != \"completed\"")
    [[ -n $seen || -e $kept/$step.read ]] || seen=$(found stage.yml "$same")
  fi
  if [[ -n $seen ]]; then read -r run least state end <<< "$seen"; fi
  if [[ $state == completed && $end != success && ! -e $kept/$step.read ]]; then
    # What it asks may hang nowhere. Then nobody answers that, and the next start would wait for it in vain, so its report is read before anything starts. A stage may also be one of another press for these
    # images. What that one asks opens nothing here, and then this only costs a look.
    old=yes
  elif [[ $step == images ]]; then
    if [[ -z $seen ]]; then start image.yml "$(jq --compact-output --arg id "$GITHUB_RUN_ID" '. + {approval: $id}' <<< "${LUMEN_START:?}")" "$ours"
    elif [[ $state == completed && $end != success ]]; then
      post "$api/runs/$run/rerun-failed-jobs" '' rerun || stop "run $run cannot be started again: $page/runs/$run"
      least=$((least + 1))
    fi
  elif [[ -z $seen || $state == completed ]]; then
    least=1
    start stage.yml "$(jq --null-input --compact-output --arg images "$word" --arg stage "$step" --arg id "$GITHUB_RUN_ID" '{images: $images, stage: $stage, approval: $id}')" "$same"
  fi
  echo "$step is run $page/runs/$run"
}
# Waits for the end of `run`, sets `end`, and leaves its report in public.md.
follow() {
  local missed=0 queued=0 attempt state called answer place
  while :; do
    nap 30
    answer=$(ask --fail "$api/runs/$run" 2> /dev/null | jq --raw-output --arg call "$GITHUB_REPOSITORY/.github/workflows/image.yml@" '"\(.run_attempt) \(.status) \(.conclusion) \([.referenced_workflows[]? | select(.path | startswith($call)) | .ref] | join(","))"') || answer=
    if [[ -z $answer ]]; then
      missed=$((missed + 1)); [[ $missed -lt 20 ]] || stop "GitHub does not answer about run $run any more. It goes on there. $again"
      continue
    fi
    missed=0
    read -r attempt state end called <<< "$answer"
    [[ $state != completed || $attempt -lt $least ]] || break
    if [[ $state == queued ]]; then
      queued=$((queued + 1))
      [[ $queued -ne 30 ]] || say "* $step has waited for a computer for a quarter of an hour. All of them are busy, or the first one is off: only that one has the common part, the store of the images and the publication. It goes on by itself when there is one"
    fi
  done
  # The form over there calls image.yml of `main` here, and a tag of that name would come before the branch. Then somebody else has written what has run, so nothing that it says is hung out, and nothing
  # gets a signature. A stage names a commit, and is held to it by before.sh.
  [[ $step != images || $called == refs/heads/main ]] || stop "run $run has not called image.yml of the branch main but of ${called:-nothing}: $page/runs/$run. Look at the tags of this repository, none may have the name main"
  rm -f "$kept/public.md" "$kept/public.zip"
  place=$(ask --fail "$api/runs/$run/artifacts?name=public" | jq --raw-output '.artifacts[0].id // empty') || place=
  if [[ $place =~ ^[0-9]+$ ]] && ask --fail --location --output "$kept/public.zip" "$api/artifacts/$place/zip"; then unzip -p "$kept/public.zip" public.md | head -c 65536 > "$kept/public.md"
  else echo "The run has left no report" > "$kept/public.md"; fi
  touch "$kept/$step.read"
}
show() { { echo; echo "Run [$run]($page/runs/$run) of the private repository, $step"; echo; cat "$kept/public.md"; } >> "$GITHUB_STEP_SUMMARY"; }

for step in "$@"; do
  # Images that somebody names by their word are there already.
  if [[ -e $kept/$step.done || ($step == images && -n $word) ]]; then continue; fi
  [[ $step == images || $word =~ ^[0-9]{1,19}\.[0-9a-f]{40}$ ]] || stop "there are no images for the stage $step"
  failed=0 waited=0
  while :; do
    # Behind a new question the next start comes at once, some seconds after everybody can see what this run has hung out. The programs over there need minutes before they look for the answer, and then they
    # wait some more for it in their place, see Patience.kt. If there is none even then, the computer with the keys is off or has much to do. Each look costs a start, and they come less and less often.
    if [[ -e $kept/waits ]]; then
      case $waited in 0) nap 15 ;; 1 | 2) nap 180 ;; 3 | 4) nap 300 ;; *) nap 600 ;; esac
      waited=$((waited + 1))
      [[ $waited -ne 5 ]] || say "* The computer with the keys has not answered for more than a quarter of an hour. Is it on, and is its watch? This job goes on asking"
    fi
    begin; follow
    [[ $end != success ]] || break
    asked=$(grep -oE 'asked-[0-9a-f]{64}' "$kept/public.md" | tail -n 1) || asked=
    # For Lumen Store the step images builds another repository, whose code could write such a line into the report and lay a question of its own down. There only the stage take asks.
    if [[ $step == images && $(jq --raw-output '.kind // empty' <<< "${LUMEN_START:-null}") == store ]]; then asked=; fi
    if [[ -n $asked ]]; then
      touch "$kept/waits"
      [[ $asked != "$(cat "$kept/asked" 2> /dev/null)" ]] || continue
      echo "$asked" > "$kept/asked"; cp "$kept/public.md" "$kept/asked.md"
      say "* $step asks the computer with the keys, and goes on by itself"
      echo "asked=$asked" >> "${GITHUB_OUTPUT:?}"; exit 0
    fi
    rm -f "$kept/waits"
    # Whatever has stopped it then, this attempt is there to try it again.
    [[ -z $old ]] || continue
    failed=$((failed + 1))
    # A refusal is an answer, and the same question gets it again. Everything else may be a computer that has gone or a line that broke, and another one takes it.
    if [[ $failed -ge 3 ]] || grep -qE '^### Lumen images: (not started|[a-z-]+ refused)' "$kept/public.md"; then show; stop "run $run ended with $end. The reasons are above and in $page/runs/$run. $again"; fi
    echo "run $run ended with $end, and $step is started again"; nap 60
  done
  show
  rm -f "$kept/waits"; touch "$kept/$step.done"
  if [[ $step == images ]]; then
    word=$(grep -oE "\`$run\.[0-9a-f]{40}\`" "$kept/public.md" | tail -n 1 | tr -d '`') || word=
    echo "$word" > "$kept/word"
  fi
  # The report of a stage has a line for each model that is done.
  if [[ $step == take ]]; then sed -nE 's/^\* ([a-z0-9]+) [0-9][^ ]*: done$/\1/p' "$kept/public.md" | paste -sd, - > "$kept/models"; fi
done
{ echo "word=$word"; echo "models=$(cat "$kept/models" 2> /dev/null || true)"; } > "$kept/made"
