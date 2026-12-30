#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# One stage of a release, after imageStage has let it in: the task releaseStage, whose steps a person can start by hand in the same order. The token that may write releases lies in
# LUMEN_PUBLISH_TOKEN_FILE on this one computer. The step reads it there itself, so it is in no environment, and no workflow and no other job has it. imageStage refuses a stage that
# publishes where nobody has put one. The programs are those of this checkout, and what they read about the models lies in LUMEN_TABLES. A rehearsal has neutral images, and says only what would be
# started. Whatever stops a stage, its programs go on from there the next time. If only signatures are missing, the output `waits` says so, and imageStageAsk lays the questions down. For those that an earlier
# run of this press has asked the task waits in its place, see Patience.kt: six minutes at most for all of them together, because this runner has no other one beside it.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
: "${LUMEN_STAGE:?}" "${LUMEN_APPROVAL:?}" "${LUMEN_RELEASES:?}" "${LUMEN_HANDOVER:?}" "${LUMEN_TABLES:?}" "${IMAGES:?}" "${LUMEN_REVISION:?}" "${GITHUB_OUTPUT:?}"
work=$PWD/image-plan/build/image-run code=0
unset GH_TOKEN
rm -f "$work/stage.waits"
call=(:release:releaseStage "-Ptree=$LUMEN_TABLES" "-Pstage=$LUMEN_STAGE" "-Preleases=$LUMEN_RELEASES" "-Pimages=$IMAGES" "-Phandover=$LUMEN_HANDOVER" "-Pcommit=$LUMEN_REVISION" "-Preport=$work/stage.md" "-Pwaits=$work/stage.waits"
  "-Papproval=$LUMEN_APPROVAL" "-Ppatience=${LUMEN_PATIENCE:-360}")
if [[ -n ${LUMEN_IMAGE_INPUTS:-} ]]; then call=(:image-plan:imageStandIn -PimageStage=yes); fi
./image-plan/ci/step.sh "${call[@]}" || code=$?
if [[ -f $work/stage.md ]]; then for page in summary public; do cat "$work/stage.md" >> "$work/$page.md"; done; fi
# What lies there takes room from the next release, and only this account sees it. The plan of that one asks for its room before anything is made, see ReleaseRoom.kt.
held=$(du -sm "$LUMEN_RELEASES" | cut -f 1) && echo "$held" > "$LUMEN_HANDOVER/releases-mib" && chmod 644 "$LUMEN_HANDOVER/releases-mib" || true
if [[ -f $work/stage.waits ]]; then echo "waits=yes" >> "$GITHUB_OUTPUT"; echo "::error::this stage waits for a signature. It goes on by itself when the computer with the keys has answered"; fi
exit "$code"
