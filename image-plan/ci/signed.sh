#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The signed files of the image of a trial, a beta or a stable, which are packed into it. Makes the order for them, and lays it into LUMEN_HANDOVER, a folder that all computers
# here share. The computer with the keys is no runner and nobody here can call it: a person starts signer.jar there, and it takes the orders and brings the answers. If
# the answer is there, the image is made with it, and the build holds each file to the public certificates. If not, the job ends: `Re-run failed jobs` finds the answer to the same
# order later. So nobody waits on a runner. A check has no order and nothing to do here.
# usage: signed.sh MODEL, such as g0111
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
model=$1 work=image-plan/build/image-run
[[ -f $work/order.args ]] || exit 0
[[ $model =~ ^[a-z0-9]{3,17}$ ]]
version=$(< "$work/order.version")
[[ -d ${LUMEN_HANDOVER:-} ]] || { echo "::error::this runner names no LUMEN_HANDOVER, where the computer with the keys finds what it has to sign, see docs/CI.md"; exit 1; }
./image-plan/ci/step.sh "@$work/order.args"
signed=${RUNNER_TEMP:?}/signed-files
rm -rf "$signed" "$signed.waits"
if ./image-plan/ci/step.sh :release:signedFiles "-Pmodel=$model" "-PimageVersion=$version" -Porder=image-plan/build/sign-order "-Phandover=$LUMEN_HANDOVER" "-Pto=$signed" "-Pwaits=$signed.waits"; then
  echo "-PsignedFiles=$signed" >> "$work/image.args"
elif [[ -f $signed.waits ]]; then
  # The report tells this one from an image that failed.
  mkdir -p "$work/waits"; echo "$version" > "$work/waits/$model"
  echo "::error::$model waits for its signature. Start signer.jar on the computer with the keys, and then the failed jobs of this run again"; exit 1
else echo "::error::the signed files of $model are refused, the reason is above"; exit 1; fi
