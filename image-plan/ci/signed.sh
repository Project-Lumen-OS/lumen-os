#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The signed files of the images of a trial, a beta or a stable, which are packed into them. Makes the orders for them, and lays each one into LUMEN_HANDOVER, a folder that all computers
# here share. The computer with the keys is no runner and nobody here can call it: signer.jar runs there, takes the orders and brings the answers. A model whose answer
# is there gets its call, image.args, and the build holds each file to the public certificates. Another one is noted in waits: `Re-run failed jobs` finds the answer to the same order
# later. A new order ends there at once. For one that an attempt before has asked for the same press the task waits in its place, see Patience.kt: six minutes at most for all calls together, because a
# runner that waits is busy. LUMEN_PATIENCE are other seconds, for a rehearsal. A check has no order and nothing to do here.
# usage: signed.sh
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
work=image-plan/build/image-run refused='' patience=${LUMEN_PATIENCE:-360}
# The run of the button that has started this one, - without any.
press=$(awk -F '\t' '$1 == "approval" { print $2 }' "${RUNNER_TEMP:?}/handover/plan/plan.tsv")
for call in "$work"/calls/*/; do
  [[ -f ${call}order.args ]] || continue
  [[ -d ${LUMEN_HANDOVER:-} ]] || { echo "::error::this runner names no LUMEN_HANDOVER, where the computer with the keys finds what it has to sign, see docs/CI.md"; exit 1; }
  models=$(< "${call}models") version=$(< "${call}version")
  ./image-plan/ci/step.sh "@${call}order.args"
  signed=$RUNNER_TEMP/signed-files-$(basename "$call")
  rm -rf "$signed" "$signed.waiting" "${call}image.args"
  began=$(date +%s) code=0
  ./image-plan/ci/step.sh :release:signedFiles "-Pmodels=$models" "-PimageVersion=$version" -Porder=image-plan/build/sign-order "-Phandover=$LUMEN_HANDOVER" "-Pto=$signed" "-Pwaiting=$signed.waiting" \
    "-Papproval=$press" "-Ppatience=$patience" || code=$?
  patience=$((patience - ($(date +%s) - began))); if [[ $patience -lt 0 ]]; then patience=0; fi
  # A refusal is said once, and then the question is open again. So all of them are read here, or each start of this job would hear only the next one.
  if [[ $code -ne 0 && ! -d $signed.waiting ]]; then echo "::error::the signed files of $models are refused, the reason is above"; refused=yes; continue; fi
  ready=''
  for model in ${models//,/ }; do
    # The question of a model that waits goes to the report.
    if [[ -f $signed.waiting/$model ]]; then mkdir -p "$work/waits"; cp "$signed.waiting/$model" "$work/waits/$model"; else rm -f "$work/waits/$model"; ready+="${ready:+,}$model"; fi
  done
  if [[ -n $ready ]]; then
    while IFS= read -r word; do if [[ $word == *"=$models" ]]; then word=${word%%=*}=$ready; fi; echo "$word"; done < "${call}wanted.args" > "${call}image.args"
    echo "-PsignedFiles=$signed" >> "${call}image.args"
  fi
done
[[ -z $refused ]]
