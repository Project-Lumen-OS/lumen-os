#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The signed files of the image of a beta or a stable, which are packed into it. Makes the order for them, and lays it into LUMEN_HANDOVER, a folder that all computers
# here share. The computer with the keys is no runner and nobody here can call it: a person starts sign_job.py there, and it takes the orders and brings the answers. If
# the answer is there, the image is made with it, and the build holds each file to the public certificates. If not, the job ends: `Re-run failed jobs` finds the answer to the same
# order later. So nobody waits on a runner. A check has no order and nothing to do here.
# usage: signed.sh PAIR, such as g0111-v1.3.38
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
pair=$1 work=image-plan/build/image-run
[[ -f $work/order.args ]] || exit 0
[[ $pair =~ ^[a-z0-9]{3,12}-v?[0-9]+(\.[0-9]+){1,4}$ ]]
version=$(< "$work/order.version")
[[ -d ${LUMEN_HANDOVER:-} ]] || { echo "::error::this runner names no LUMEN_HANDOVER, where the computer with the keys finds what it has to sign, see docs/CI.md"; exit 1; }
./image-plan/ci/step.sh "@$work/order.args"
signed=${RUNNER_TEMP:?}/signed-files code=0
rm -rf "$signed"
python3 -B tools/release/signature.py files "${pair%%-*}" "$version" image-plan/build/sign-order "$LUMEN_HANDOVER" --to "$signed" || code=$?
case $code in
  0) echo "-PsignedFiles=$signed" >> "$work/image.args" ;;
  3)
    # The report tells this one from an image that failed.
    mkdir -p "$work/waits"; echo "$version" > "$work/waits/$pair"
    echo "::error::$pair waits for its signature. Start sign_job.py on the computer with the keys, and then the failed jobs of this run again"; exit 1 ;;
  *) echo "::error::the signed files of $pair are refused, the reason is above"; exit 1 ;;
esac
